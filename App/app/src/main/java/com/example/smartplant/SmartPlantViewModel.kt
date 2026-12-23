package com.example.smartplant

import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import com.example.smartplant.mqtt.MqttManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class WateringMode(val label: String) {
    MANUAL("Thủ công"),
    AUTO("Tự động")
}

@Immutable
data class SmartPlantUiState(
    val temperature: String = "--",
    val humidity: String = "--",
    val connectionStatus: String = "Chưa kết nối",
    val pumpStatus: String = "Chưa rõ",
    val mode: WateringMode = WateringMode.MANUAL
)

class SmartPlantViewModel : ViewModel() {

    private val mqttManager = MqttManager(
        serverUri = MQTT_SERVER_URI,
        username = MQTT_USERNAME,
        password = MQTT_PASSWORD
    )

    private val ioScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val stateLock = Any()

    private val _uiState = MutableStateFlow(SmartPlantUiState())
    val uiState: StateFlow<SmartPlantUiState> = _uiState.asStateFlow()

    private var autoPumpOn: Boolean? = null
    private var connectJob: Job? = null

    init {
        mqttManager.onTemperatureReceived = { value ->
            synchronized(stateLock) {
                _uiState.update { it.copy(temperature = value) }
            }
            evaluateAutomaticPump()
        }

        mqttManager.onHumidityReceived = { value ->
            synchronized(stateLock) {
                _uiState.update { it.copy(humidity = value) }
            }
            evaluateAutomaticPump()
        }

        mqttManager.onPumpStatusReceived = { value ->
            _uiState.update { it.copy(pumpStatus = value) }
        }

        mqttManager.onConnectionChanged = { connected, message ->
            synchronized(stateLock) {
                _uiState.update { it.copy(connectionStatus = message) }
                if (!connected) {
                    autoPumpOn = null
                }
            }
            if (connected) {
                evaluateAutomaticPump()
            }
        }
    }

    fun connect() {
        if (connectJob?.isActive == true) return
        connectJob = ioScope.launch {
            mqttManager.connect()
        }
    }

    fun setMode(newMode: WateringMode) {
        var shouldTurnOffAutoPump = false

        synchronized(stateLock) {
            if (_uiState.value.mode == newMode) return
            _uiState.update { it.copy(mode = newMode) }

            if (newMode == WateringMode.MANUAL) {
                shouldTurnOffAutoPump = (autoPumpOn == true)
                autoPumpOn = null
            }
        }

        if (newMode == WateringMode.AUTO) {
            evaluateAutomaticPump()
        } else if (shouldTurnOffAutoPump) {
            turnOffPump()
        }
    }

    //Bật
    fun turnOnLed() = publishCommand { mqttManager.turnOnLed() }

    fun turnOffLed() = publishCommand { mqttManager.turnOffLed() }

    fun turnOnPump() = publishCommand { mqttManager.turnOnPump() }

    fun turnOffPump() = publishCommand { mqttManager.turnOffPump() }

    private fun evaluateAutomaticPump() {
        val shouldTurnPumpOn: Boolean = synchronized(stateLock) {
            val state = _uiState.value
            if (state.mode != WateringMode.AUTO || !mqttManager.isConnected) {
                return
            }

            val temp = state.temperature.toSensorFloatOrNull() ?: return
            val hum = state.humidity.toSensorFloatOrNull() ?: return

            val targetPumpOn = temp > AUTO_TEMP_THRESHOLD && hum < AUTO_HUMIDITY_THRESHOLD
            if (autoPumpOn == targetPumpOn) {
                return
            }

            autoPumpOn = targetPumpOn
            targetPumpOn
        }

        publishCommand {
            val published = if (shouldTurnPumpOn) {
                mqttManager.turnOnPump()
            } else {
                mqttManager.turnOffPump()
            }
            if (!published) {
                synchronized(stateLock) {
                    if (autoPumpOn == shouldTurnPumpOn) {
                        autoPumpOn = null
                    }
                }
            }
        }
    }

    private fun publishCommand(command: () -> Unit) {
        ioScope.launch {
            command()
        }
    }

    override fun onCleared() {
        super.onCleared()
        ioScope.cancel()
        // Ngắt kết nối MQTT trên luồng nền để tránh chặn Main Thread
        CoroutineScope(Dispatchers.IO).launch {
            mqttManager.disconnect()
        }
    }

    companion object {
        private val MQTT_SERVER_URI = BuildConfig.MQTT_SERVER_URI
        private val MQTT_USERNAME = BuildConfig.MQTT_USERNAME
        private val MQTT_PASSWORD = BuildConfig.MQTT_PASSWORD

        private const val AUTO_TEMP_THRESHOLD = 20f
        private const val AUTO_HUMIDITY_THRESHOLD = 60f

        private fun String.toSensorFloatOrNull(): Float? =
            replace(',', '.').toFloatOrNull()
    }
}
