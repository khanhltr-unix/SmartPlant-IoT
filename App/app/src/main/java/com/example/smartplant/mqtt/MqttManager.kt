package com.example.smartplant.mqtt

import org.eclipse.paho.client.mqttv3.IMqttDeliveryToken
import org.eclipse.paho.client.mqttv3.MqttCallback
import org.eclipse.paho.client.mqttv3.MqttClient
import org.eclipse.paho.client.mqttv3.MqttConnectOptions
import org.eclipse.paho.client.mqttv3.MqttMessage
import org.eclipse.paho.client.mqttv3.persist.MemoryPersistence
import javax.net.ssl.SSLSocketFactory

class MqttManager(
    private val serverUri: String,
    private val username: String,
    private val password: String
) {
    private val connectionLock = Any()

    @Volatile
    private var mqttClient: MqttClient? = null

    val isConnected: Boolean
        get() = mqttClient?.isConnected == true

    var onTemperatureReceived: ((String) -> Unit)? = null
    var onHumidityReceived: ((String) -> Unit)? = null
    var onPumpStatusReceived: ((String) -> Unit)? = null
    var onConnectionChanged: ((Boolean, String) -> Unit)? = null

    fun connect() {
        synchronized(connectionLock) {
            val existingClient = mqttClient
            if (existingClient?.isConnected == true) {
                onConnectionChanged?.invoke(true, "Đã kết nối HiveMQ")
                return
            }

            // Đóng client cũ trước khi tạo kết nối mới để tránh rò rỉ luồng Paho
            closeClientQuietly(existingClient)
            mqttClient = null

            var newClient: MqttClient? = null
            try {
                val clientId = "SmartPlant_${System.currentTimeMillis()}"
                val client = MqttClient(serverUri, clientId, MemoryPersistence())
                newClient = client

                val options = MqttConnectOptions().apply {
                    userName = username
                    password = this@MqttManager.password.toCharArray()
                    isCleanSession = true
                    connectionTimeout = CONNECTION_TIMEOUT_SEC
                    keepAliveInterval = KEEP_ALIVE_INTERVAL_SEC
                    socketFactory = SSLSocketFactory.getDefault()
                }

                client.setCallback(object : MqttCallback {
                    override fun connectionLost(cause: Throwable?) {
                        onConnectionChanged?.invoke(
                            false,
                            cause?.message ?: "Mất kết nối"
                        )
                    }

                    override fun messageArrived(topic: String?, message: MqttMessage?) {
                        val payload = message?.payload ?: return
                        val value = String(payload, Charsets.UTF_8).trim()

                        when (topic) { //gửi qua smartplantviewmodel để lên màn
                            TOPIC_TEMPERATURE -> onTemperatureReceived?.invoke(value)
                            TOPIC_HUMIDITY -> onHumidityReceived?.invoke(value)
                            TOPIC_PUMP_STATUS -> onPumpStatusReceived?.invoke(value)
                        }
                    }

                    override fun deliveryComplete(token: IMqttDeliveryToken?) = Unit
                })

                client.connect(options)
                // Gộp 3 topic vào 1 gói SUBSCRIBE thay vì 3 lượt gửi riêng lẻ
                client.subscribe(SUBSCRIBE_TOPICS, SUBSCRIBE_QOS)
                //Thực hiện đăng kí

                mqttClient = client
                onConnectionChanged?.invoke(true, "Đã kết nối HiveMQ")
            } catch (e: Exception) {
                closeClientQuietly(newClient)
                mqttClient = null
                onConnectionChanged?.invoke(
                    false,
                    e.message ?: "Không thể kết nối"
                )
            }
        }
    }

    fun publish(topic: String, message: String): Boolean {
        val client = mqttClient ?: return false
        if (!client.isConnected) return false

        return try {
            val mqttMessage = MqttMessage(message.toByteArray(Charsets.UTF_8)).apply {
                qos = QOS_AT_LEAST_ONCE
            }
            client.publish(topic, mqttMessage) //đẩy publish lên mqtt
            true
        } catch (e: Exception) {
            onConnectionChanged?.invoke(
                false,
                "Gửi dữ liệu thất bại: ${e.message}"
            )
            false
        }
    }

    //chuẩn bị thông tin lệnh ON OFF
    fun turnOnLed(): Boolean = publish(TOPIC_LED, PAYLOAD_ON)

    fun turnOffLed(): Boolean = publish(TOPIC_LED, PAYLOAD_OFF)

    fun turnOnPump(): Boolean = publish(TOPIC_PUMP, PAYLOAD_ON)

    fun turnOffPump(): Boolean = publish(TOPIC_PUMP, PAYLOAD_OFF)

    fun disconnect() {
        synchronized(connectionLock) {
            onTemperatureReceived = null
            onHumidityReceived = null
            onPumpStatusReceived = null
            onConnectionChanged = null

            closeClientQuietly(mqttClient)
            mqttClient = null
        }
    }

    private fun closeClientQuietly(client: MqttClient?) {
        if (client == null) return
        try {
            client.setCallback(null)
            if (client.isConnected) {
                client.disconnect(DISCONNECT_QUIESCE_TIMEOUT_MS)
            }
        } catch (_: Exception) {
            try {
                client.disconnectForcibly(
                    DISCONNECT_QUIESCE_TIMEOUT_MS,
                    DISCONNECT_QUIESCE_TIMEOUT_MS
                )
            } catch (_: Exception) {
                // Bỏ qua lỗi khi cưỡng bức đóng kết nối cũ
            }
        } finally {
            try {
                client.close()
            } catch (_: Exception) {
                // Bỏ qua lỗi khi giải phóng tài nguyên client
            }
        }
    }

    companion object {
        const val TOPIC_TEMPERATURE = "iot/sensor/nhietdo"
        const val TOPIC_HUMIDITY = "iot/sensor/doam"
        const val TOPIC_LED = "iot/control/den"
        const val TOPIC_PUMP = "iot/control/bom"
        const val TOPIC_PUMP_STATUS = "iot/status/bom"

        private const val PAYLOAD_ON = "ON"
        private const val PAYLOAD_OFF = "OFF"
        private const val QOS_AT_LEAST_ONCE = 1
        private const val CONNECTION_TIMEOUT_SEC = 15
        private const val KEEP_ALIVE_INTERVAL_SEC = 30
        private const val DISCONNECT_QUIESCE_TIMEOUT_MS = 500L

        //Đăng kí nghe 3 kênh này
        private val SUBSCRIBE_TOPICS = arrayOf(
            TOPIC_TEMPERATURE,
            TOPIC_HUMIDITY,
            TOPIC_PUMP_STATUS
        )
        private val SUBSCRIBE_QOS = IntArray(SUBSCRIBE_TOPICS.size) { QOS_AT_LEAST_ONCE }
    }
}
