package com.example.smartplant

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import com.example.smartplant.ui.theme.SmartPlantTheme

private val CardShape = RoundedCornerShape(16.dp)

class MainActivity : ComponentActivity() {

    private lateinit var viewModel: SmartPlantViewModel

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        viewModel = ViewModelProvider(this)[SmartPlantViewModel::class.java]

        setContent {
            SmartPlantTheme {
                val uiState by viewModel.uiState.collectAsState()

                SmartPlantScreen(
                    uiState = uiState,
                    //Bật
                    onModeChange = viewModel::setMode,
                    onLedOn = viewModel::turnOnLed,
                    onLedOff = viewModel::turnOffLed,
                    onPumpOn = viewModel::turnOnPump,
                    onPumpOff = viewModel::turnOffPump,
                    onConnect = viewModel::connect
                )
            }
        }
    }
}

@Composable
fun SmartPlantScreen(
    uiState: SmartPlantUiState,
    onModeChange: (WateringMode) -> Unit,
    onLedOn: () -> Unit,
    onLedOff: () -> Unit,
    onPumpOn: () -> Unit,
    onPumpOff: () -> Unit,
    onConnect: () -> Unit
) {
    Scaffold(
        modifier = Modifier.fillMaxSize()
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                text = "🌱 SMART PLANT",
                style = MaterialTheme.typography.headlineMedium
            )

            Text(
                text = "Hệ thống giám sát và tưới cây thông minh",
                style = MaterialTheme.typography.bodyMedium
            )

            MqttStatusCard(
                connectionStatus = uiState.connectionStatus,
                onConnect = onConnect
            )

            Text(
                text = "Thông số môi trường",
                style = MaterialTheme.typography.titleLarge
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SensorCard(
                    title = "🌡 Nhiệt độ",
                    value = "${uiState.temperature} °C",
                    modifier = Modifier.weight(1f)
                )

                SensorCard(
                    title = "💧 Độ ẩm",
                    value = "${uiState.humidity} %",
                    modifier = Modifier.weight(1f)
                )
            }

            Text(
                text = "Điều khiển thiết bị",
                style = MaterialTheme.typography.titleLarge
            )

            DeviceCard(
                title = "💡 Đèn LED",
                onOn = onLedOn,
                onOff = onLedOff
            )

            DeviceCard(
                title = "🚿 Máy bơm nước",
                onOn = onPumpOn,
                onOff = onPumpOff,
                enabled = uiState.mode == WateringMode.MANUAL
            )

            Text("Trạng thái máy bơm: ${uiState.pumpStatus}")

            Text(
                text = "Chế độ tưới cây",
                style = MaterialTheme.typography.titleLarge
            )

            WateringModeSelector(
                currentMode = uiState.mode,
                onModeChange = onModeChange
            )
        }
    }
}

@Composable
private fun MqttStatusCard(
    connectionStatus: String,
    onConnect: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Text("Trạng thái MQTT")

            Text(
                text = connectionStatus,
                style = MaterialTheme.typography.titleMedium
            )

            Button(
                onClick = onConnect,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Kết nối HiveMQ")
            }
        }
    }
}

@Composable
private fun WateringModeSelector(
    currentMode: WateringMode,
    onModeChange: (WateringMode) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Button(
            onClick = { onModeChange(WateringMode.AUTO) },
            modifier = Modifier.weight(1f),
            enabled = currentMode != WateringMode.AUTO
        ) {
            Text(WateringMode.AUTO.label)
        }

        Button(
            onClick = { onModeChange(WateringMode.MANUAL) },
            modifier = Modifier.weight(1f),
            enabled = currentMode != WateringMode.MANUAL
        ) {
            Text(WateringMode.MANUAL.label)
        }
    }
}

@Composable
fun SensorCard(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Card(
        modifier = modifier,
        shape = CardShape
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(title)

            Spacer(modifier = Modifier.height(8.dp))

            Text(
                text = value,
                style = MaterialTheme.typography.headlineSmall
            )
        }
    }
}

@Composable
fun DeviceCard(
    title: String,
    onOn: () -> Unit,
    onOff: () -> Unit,
    enabled: Boolean = true
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = CardShape
    ) {
        Column(
            modifier = Modifier.padding(16.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium
            )

            Spacer(modifier = Modifier.height(8.dp))

            Row(
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onOn,
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                ) {
                    Text("BẬT")
                }

                OutlinedButton(
                    onClick = onOff,
                    modifier = Modifier.weight(1f),
                    enabled = enabled
                ) {
                    Text("TẮT")
                }
            }
        }
    }
}
