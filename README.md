# SmartPlant-IoT

Hệ thống giám sát nhiệt độ – độ ẩm và tưới cây thông minh ứng dụng công nghệ IoT (**Project 1 – IT3150**, Trường Công nghệ Thông tin và Truyền thông – Đại học Bách Khoa Hà Nội).

- **Sinh viên thực hiện:** Trần Long Khánh – MSSV: `202416528`
- **Giảng viên hướng dẫn:** GV. Trương Thị Diệu Linh
- **Mã học phần:** `IT3150` – **Mã lớp:** `767766`

---

## Kiến trúc hệ thống

Hệ thống gồm 3 thành phần chính kết nối qua giao thức **MQTT v3.1.1 mã hóa TLS (cổng 8883)** trên **HiveMQ Cloud**:

1. **Firmware phần cứng (`ESP8266/`)**:
   - Vi điều khiển **NodeMCU ESP8266 CH340 WiFi**.
   - Cảm biến nhiệt độ & độ ẩm **DHT11** đọc theo chu kỳ 2,5 giây (không chặn bằng `millis()`).
   - **Đèn LED 5mm** và **Module Relay 1 kênh 5V** (kích mức cao) điều khiển **Bơm chìm mini DC 5V 200mA 0,3W**.
   - Tích hợp **WiFiManager chế độ kép `AP + STA`** (`SmartPlant_Setup` / `192.168.4.1`) giúp cấu hình và đổi Wi-Fi không cần nạp lại firmware.
2. **Nền tảng đám mây**: **HiveMQ Cloud MQTT Broker** (TLS 8883, xác thực Username/Password, hỗ trợ cờ Retained cho trạng thái máy bơm).
3. **Ứng dụng Android (`App/`)**:
   - Xây dựng bằng **Kotlin**, **Jetpack Compose (Material 3)** theo kiến trúc **MVVM** (`StateFlow`, Coroutines `Dispatchers.IO`) và thư viện **Eclipse Paho MQTT Client v3** (`QoS 1`, TLS).
   - Giám sát nhiệt độ – độ ẩm thời gian thực, bật/tắt đèn LED, điều khiển bơm theo 2 chế độ **Thủ công (MANUAL)** và **Tự động (AUTO)** (`T > 20 °C` và `H < 60 %`).

---

## Sơ đồ đấu nối phần cứng

| Thiết bị ngoại vi | Chân thiết bị | Chân NodeMCU ESP8266 / Nguồn | Ghi chú |
| :--- | :--- | :--- | :--- |
| Cảm biến DHT11 | `VCC` / `DATA` / `GND` | `3V3` / `D2 (GPIO4)` / `GND` | Chu kỳ đọc 2500 ms |
| Đèn LED 5mm | `Anode (+)` / `Cathode (-)` | `D5 (GPIO14)` / `GND` | Qua điện trở hạn dòng 220 Ω (`HIGH` = BẬT) |
| Module Relay 1 kênh 5V | `VCC` / `IN` / `GND` | `VU (+5V)` / `D6 (GPIO12)` / `GND` | Kích mức cao (`RELAY_ON = HIGH`) |
| Bơm chìm mini DC 5V | `(+)` / `(-)` | Tiếp điểm `NO` của Relay / `GND` | Chân `COM` của Relay nối nguồn `+5V DC` |

---

## Quy ước MQTT Topics

| Topic | Chiều truyền | Payload | Ghi chú |
| :--- | :--- | :--- | :--- |
| `iot/sensor/nhietdo` | ESP8266 → App | Số thực (°C) | Gửi mỗi 2,5 giây |
| `iot/sensor/doam` | ESP8266 → App | Số thực (%RH) | Gửi mỗi 2,5 giây |
| `iot/control/den` | App → ESP8266 | `ON` / `OFF` | App gửi QoS 1 |
| `iot/control/bom` | App → ESP8266 | `ON` / `OFF` | App gửi QoS 1 |
| `iot/status/bom` | ESP8266 → App | `ON` / `OFF` | Cờ `retained = true` |

---

## Hướng dẫn cài đặt

### 1. Firmware ESP8266 (`ESP8266/`)
1. Cài đặt **Arduino IDE**, driver USB–UART **CH340**, gói bo mạch `esp8266` và các thư viện: `WiFiManager`, `PubSubClient`, `DHT sensor library`.
2. Sao chép `ESP8266/secrets.h.example` thành `ESP8266/secrets.h` và điền thông tin kết nối HiveMQ Cloud của bạn.
3. Mở `ESP8266/ESP8266.ino`, chọn bo **NodeMCU 1.0 (ESP-12E Module)** và nạp firmware.
4. Cấp nguồn, kết nối Wi-Fi `SmartPlant_Setup` (mật khẩu mặc định `plant1234`) và truy cập `192.168.4.1` để cấu hình Wi-Fi.

### 2. Ứng dụng Android (`App/`)
1. Sao chép `App/secrets.properties.example` thành `App/secrets.properties` và điền `MQTT_SERVER_URI`, `MQTT_USERNAME`, `MQTT_PASSWORD`.
2. Mở thư mục `App/` bằng **Android Studio**, đồng bộ Gradle và biên dịch cài đặt lên thiết bị Android (Android 7.0 / API 24 trở lên).
3. Mở ứng dụng **SmartPlant** và bấm **Kết nối HiveMQ** để giám sát và điều khiển hệ thống.
