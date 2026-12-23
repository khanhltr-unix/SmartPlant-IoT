#include <ESP8266WiFi.h> //tạo kết nối wifi
#include <WiFiClientSecure.h> //tạo kết nối mã hóa TLS/SSL
#include <WiFiManager.h> //tự phát Wi-Fi SmartPlant_Setup và trang web 192.168.4.1 để cài wifi mà không cần sửa code.
#include <PubSubClient.h> //gửi và nhận bản tin với HiveMQ
#include <DHT.h> //Đọc DHT11
#include "secrets.h" //Thông tin HiveMQ Cloud & WiFi AP (tạo từ secrets.h.example)

// MQTT Topics
const char TOPIC_LED_CONTROL[] = "iot/control/den";
const char TOPIC_PUMP_CONTROL[] = "iot/control/bom";
const char TOPIC_PUMP_STATUS[] = "iot/status/bom"; //trạng thái máy bơm
const char TOPIC_TEMP_SENSOR[] = "iot/sensor/nhietdo";
const char TOPIC_HUM_SENSOR[] = "iot/sensor/doam";

// Cấu hình phần cứng
constexpr uint8_t DHT_PIN = 4; //DHT11 nối GPIO 4 (D2)
constexpr uint8_t DHT_TYPE = DHT11;
constexpr uint8_t LED_PIN = 14; //LED nối GPIO 14 (D5)
constexpr uint8_t RELAY_PIN = 12; //Relay máy bơm nối GPIO 12 (D6)

// Relay đang kích mức cao
constexpr uint8_t RELAY_ON = HIGH;
constexpr uint8_t RELAY_OFF = LOW;

// Chu kỳ hoạt động
constexpr unsigned long SENSOR_INTERVAL_MS = 2500; //cứ 2.5 giây đọc cảm biến & gửi lên HiveMQ 1 lần.
constexpr unsigned long MQTT_RECONNECT_INTERVAL_MS = 5000; //nếu mất kết nối MQTT thì cứ 5 giây thử nối lại 1 lần.
constexpr uint16_t MQTT_KEEPALIVE_SEC = 60;
constexpr uint16_t MQTT_SOCKET_TIMEOUT_SEC = 10;
//giữ nhịp kết nối với server (ping mỗi 60s) và giới hạn chờ mạng tối đa 10s để tránh treo mạch.

DHT dht(DHT_PIN, DHT_TYPE); //đọc cảm biến DHT11 ở chân GPIO 4
WiFiManager wifiManager; //trang web 192.168.4.1 luôn sống trong suốt quá trình chạy loop()
WiFiClientSecure espClient;
PubSubClient client(espClient);

unsigned long lastSensorPublish = 0;
unsigned long lastReconnectAttempt = 0;
bool hasAttemptedReconnect = false;

void startPersistentPortal() {
  //chế độ AP + STA song song để SmartPlant_Setup luôn hiện kể cả khi đã có Wi-Fi
  WiFi.mode(WIFI_AP_STA);
  WiFi.softAP(WIFI_AP_NAME, WIFI_AP_PASS); //Phát mạng Wi-Fi SmartPlant_Setup với mật khẩu plant1234.
  wifiManager.setConfigPortalBlocking(false);
  wifiManager.startWebPortal();

  Serial.print(F("AP cau hinh luon bat: "));
  Serial.print(WIFI_AP_NAME);
  Serial.print(F(" (IP: "));
  Serial.print(WiFi.softAPIP());
  Serial.println(F(")"));
}

void ensurePersistentPortal() {
  // Nếu WiFiManager tự tắt AP hoặc đóng cổng 80 sau khi bấm Save/Exit thì bật lại ngay
  if ((WiFi.getMode() & WIFI_AP) == 0) {
    WiFi.mode(WIFI_AP_STA);
    WiFi.softAP(WIFI_AP_NAME, WIFI_AP_PASS);
  }
  wifiManager.setConfigPortalBlocking(false);
  wifiManager.startWebPortal();
}

void setupWifi() {
  delay(10);
  Serial.println();
  Serial.println(F("Dang ket noi WiFi da luu..."));

  wifiManager.stopWebPortal();
  wifiManager.setConfigPortalBlocking(true);

  WiFi.mode(WIFI_STA);//chuyển sang chế độ kết nối wifi
  WiFi.setAutoReconnect(true);
  WiFi.persistent(true); //Lưu tên & mật khẩu wifi vào bộ nhớ Flash.

  // Thử Wi-Fi đã lưu; nếu chưa có thì phát mạng SmartPlant_Setup để cấu hình.
  if (!wifiManager.autoConnect(WIFI_AP_NAME, WIFI_AP_PASS)) {
    Serial.println(F("Khong ket noi duoc WiFi. Khoi dong lai..."));
    delay(1000);
    ESP.restart();
  }

  Serial.println();
  Serial.println(F("WiFi da ket noi!"));
  Serial.print(F("Ten WiFi: "));
  Serial.println(WiFi.SSID());
  Serial.print(F("Dia chi IP: "));
  Serial.println(WiFi.localIP());

  startPersistentPortal(); //Bật lại AP SmartPlant_Setup chạy song song để lúc nào cũng đổi wifi được.
}


//Xử lý lệnh đèn sau khi nhận
void handleLedCommand(const char* message) {
  if (strcmp(message, "ON") == 0) {
    digitalWrite(LED_PIN, HIGH); //Xuất mức cao (3.3V) ra chân LED để bật đèn
    Serial.println(F("DEN: DA BAT"));
  } else if (strcmp(message, "OFF") == 0) {
    digitalWrite(LED_PIN, LOW); //Xuất mức thấp (0V) để tắt đèn.
    Serial.println(F("DEN: DA TAT"));
  } else {
    Serial.println(F("Lenh den khong hop le!"));
  }
}


//Xử lý lệnh máy bơm sau khi nhận
void handlePumpCommand(const char* message) {
  if (strcmp(message, "ON") == 0) {
    digitalWrite(RELAY_PIN, RELAY_ON); //Kích relay bật máy bơm
    client.publish(TOPIC_PUMP_STATUS, "ON", true); //Gửi trạng thái ON lên topic iot/status/bom
    Serial.println(F("MAY BOM: DA BAT"));
  } else if (strcmp(message, "OFF") == 0) {
    digitalWrite(RELAY_PIN, RELAY_OFF);
    client.publish(TOPIC_PUMP_STATUS, "OFF", true); ////Gửi trạng thái OF lên topic iot/status/bom
    Serial.println(F("MAY BOM: DA TAT"));
  } else {
    Serial.println(F("Lenh may bom khong hop le!"));
  }
}



//Hàm này để xử lý thông tin được chuyển từ Mqtt về đến ide
void mqttCallback(char* topic, byte* payload, unsigned int length) {
  // Trim khoảng trắng bằng buffer tĩnh trên stack, tránh phân mảnh heap từ String
  unsigned int start = 0;
  while (start < length && isspace(payload[start])) {
    start++;
  }

  unsigned int end = length;
  while (end > start && isspace(payload[end - 1])) {
    end--;
  }

  char message[32];
  unsigned int trimmedLen = end - start;
  if (trimmedLen >= sizeof(message)) {
    trimmedLen = sizeof(message) - 1;
  }
  if (trimmedLen > 0) {
    memcpy(message, payload + start, trimmedLen);
  }
  message[trimmedLen] = '\0';

  Serial.println();
  Serial.println(F("===== NHAN DUOC LENH MQTT ====="));
  Serial.print(F("Topic: "));
  Serial.println(topic);
  Serial.print(F("Message: "));
  Serial.println(message);

  if (strcmp(topic, TOPIC_LED_CONTROL) == 0) {
    handleLedCommand(message);
  } else if (strcmp(topic, TOPIC_PUMP_CONTROL) == 0) {
    handlePumpCommand(message);
  }

  Serial.println(F("==============================="));
}




bool reconnectMqtt(unsigned long now) {
  if (hasAttemptedReconnect && (now - lastReconnectAttempt < MQTT_RECONNECT_INTERVAL_MS)) {
    return false;
  }

  hasAttemptedReconnect = true;
  lastReconnectAttempt = now;

  Serial.print(F("Dang ket noi HiveMQ..."));

  char clientId[36];
  snprintf(
    clientId,
    sizeof(clientId),
    "ESP8266Client-%06lX-%04X",
    static_cast<unsigned long>(ESP.getChipId()),
    static_cast<unsigned int>(random(0xFFFF))
  );

  if (client.connect(clientId, MQTT_USER, MQTT_PASSWORD)) {
    Serial.println(F("Thanh cong!"));
    client.subscribe(TOPIC_LED_CONTROL);
    client.subscribe(TOPIC_PUMP_CONTROL);
    Serial.println(F("Da Subscribe cac Topic dieu khien!"));
    hasAttemptedReconnect = false;
    return true;
  }

  Serial.print(F("Ket noi that bai, ma loi: "));
  Serial.println(client.state());
  return false;
}




//Đọc và gửi nhiệt độ và độ ẩm lên mqtt 
void publishSensorData() {
  const float humidity = dht.readHumidity();
  const float temperature = dht.readTemperature();

  if (isnan(humidity) || isnan(temperature)) {
    Serial.println(F("Loi doc DHT11!"));
    return;
  }

  char tempBuf[10];
  char humBuf[10];
  dtostrf(temperature, 1, 1, tempBuf);
  dtostrf(humidity, 1, 1, humBuf);

  const bool tempPublished = client.publish(TOPIC_TEMP_SENSOR, tempBuf);
  const bool humPublished = client.publish(TOPIC_HUM_SENSOR, humBuf);

  Serial.println();
  Serial.println(F("===== DU LIEU CAM BIEN ====="));
  Serial.print(F("Nhiet do: "));
  Serial.print(tempBuf);
  Serial.println(F(" *C"));
  Serial.print(F("Do am khong khi: "));
  Serial.print(humBuf);
  Serial.println(F(" %"));
  Serial.println(
    (tempPublished && humPublished)
      ? F("Da gui du lieu len HiveMQ!")
      : F("Gui du lieu len HiveMQ that bai!")
  );
  Serial.println(F("============================"));
}






void setup() {
  Serial.begin(9600); //mở cổng ở 9600 baud để xem màn hình
  randomSeed(micros());

  // Đặt mức tắt trước khi cấu hình OUTPUT để tránh kích nhầm khi khởi động
  digitalWrite(LED_PIN, LOW);
  pinMode(LED_PIN, OUTPUT);

  //Đặt chân relay ở mức TẮT rồi mới bật OUTPUT (tránh máy bơm giật chạy lúc mở nguồn).
  digitalWrite(RELAY_PIN, RELAY_OFF);
  pinMode(RELAY_PIN, OUTPUT);

  dht.begin();

  Serial.println();
  Serial.println(F("===== HE THONG TUOI CAY IoT ====="));

  // Kết nối Wifi (và bật AP SmartPlant_Setup chạy song song)
  setupWifi();

  espClient.setInsecure();
  client.setServer(MQTT_SERVER, MQTT_PORT);
  client.setCallback(mqttCallback);
  client.setKeepAlive(MQTT_KEEPALIVE_SEC);
  client.setSocketTimeout(MQTT_SOCKET_TIMEOUT_SEC);

  Serial.println(F("He thong da khoi dong!"));
  Serial.println(F("Dang cho ket noi MQTT..."));
}






void loop() {
  wifiManager.process();

  if (WiFi.status() != WL_CONNECTED) {
    setupWifi();
  }

  ensurePersistentPortal();

  if (!client.connected() && !reconnectMqtt(millis())) {
    return;
  }

  //giữ kết nối và đọc hộp thư
  client.loop(); //lệnh được mqtt gọi về

  const unsigned long now = millis();
  if (now - lastSensorPublish >= SENSOR_INTERVAL_MS) {
    lastSensorPublish = now;
    publishSensorData();
  }
}
