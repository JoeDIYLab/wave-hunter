/*
 * Wave Hunter firmware -- ESP32-S3 and ESP32-C5
 * Joe's DIY Lab
 *
 * Scans for Wi-Fi networks and Bluetooth LE devices, and reports them over USB
 * to the phone app. Every message is one line of JSON.
 *
 *   Commands: hello, wifi_scan, ble_scan, stop, ping
 *   The app sends them as {"cmd":"wifi_scan"}. In the Serial Monitor you can
 *   type just the word.
 *
 * What goes on the air:
 *   Wi-Fi scanning only listens.
 *   Bluetooth scanning sends the standard scan request, because many devices
 *   only give their name when asked. It never connects to anything.
 *
 * Boards:  ESP32S3 Dev Module  2.4 GHz Wi-Fi + Bluetooth LE
 *          ESP32C5 Dev Module  2.4 GHz and 5 GHz Wi-Fi + Bluetooth LE
 *          The same sketch works on both.
 * Setting: USB CDC On Boot = Enabled, and use the board's own USB port
 *          (often marked USB, not UART or COM)
 * Serial:  115200 baud, line ending "New Line"
 * Library: none to install, Wi-Fi and BLE come with the ESP32 board package
 */

#include <WiFi.h>
#include <esp_wifi.h>
#include <BLEDevice.h>
#include "protocol.h"

const char* FW_NAME    = "Wave Hunter";
const char* FW_VERSION = "0.1.3";
const int   PROTOCOL   = 1;                   // raise when old apps would break

const uint32_t      WIFI_MS_PER_CHANNEL = 120;   // a bit over one beacon gap
const uint32_t      BLE_ROUND_SECONDS   = 4;     // then the list refreshes
const unsigned long IDLE_STOP_MS        = 60000; // stop if the app goes quiet
const unsigned long RETRY_MS            = 250;
const int           MAX_START_FAILURES  = 20;
const size_t        MAX_LINE            = 200;

enum Mode { IDLE, WIFI_SCAN, BLE_SCAN };
Mode mode = IDLE;

unsigned long lastCommand  = 0;
unsigned long nextStart    = 0;      // do not start a scan round before this
int           startFailures = 0;
uint8_t       wifiChannel  = 0;      // 0 = every channel; otherwise just this one
bool          roundRunning = false;
bool          bleReady     = false;
int           bleSeen      = 0;      // devices reported in this round

// ---- Bluetooth results ----
// They arrive on the Bluetooth task. They wait in this queue so that only
// loop() ever writes to Serial and messages can't get mixed up.
struct BleHit {
  char     address[18];
  char     name[64];
  uint8_t  nameLen;
  bool     randomAddress;
  int8_t   rssi;
  bool     isBeacon;
  uint8_t  uuid[16];
  uint16_t major;
  uint16_t minor;
};
QueueHandle_t bleHits   = nullptr;
volatile bool bleRoundDone = false;

class BleEvents : public BLEAdvertisedDeviceCallbacks {
  void onResult(BLEAdvertisedDevice d) override {
    BleHit h = {};
    String address = d.getAddress().toString();
    address.toUpperCase();           // same style as the Wi-Fi addresses
    strlcpy(h.address, address.c_str(), sizeof(h.address));
    h.randomAddress = d.getAddressType() != BLE_ADDR_PUBLIC;
    h.rssi = d.getRSSI();

    String name = d.getName();
    h.nameLen = min((size_t)name.length(), sizeof(h.name));
    memcpy(h.name, name.c_str(), h.nameLen);

    // iBeacon: Apple company ID, type 0x02, length 0x15, UUID, major, minor.
    String m = d.getManufacturerData();
    const uint8_t* b = (const uint8_t*)m.c_str();
    if (m.length() >= 25 && b[0] == 0x4C && b[1] == 0x00 && b[2] == 0x02 && b[3] == 0x15) {
      h.isBeacon = true;
      memcpy(h.uuid, b + 4, 16);
      h.major = (b[20] << 8) | b[21];
      h.minor = (b[22] << 8) | b[23];
    }
    xQueueSend(bleHits, &h, 0);      // if full, the next round reports it
  }
};

void onBleRoundDone(BLEScanResults) { bleRoundDone = true; }

// ---- Messages to the app ----

void send(const std::string& line) {
  Serial.println(line.c_str());
}

void sendError(const char* message) {
  send("{\"type\":\"error\",\"msg\":" + jsonString(message, strlen(message)) + "}");
}

void sendHello() {
  const char* chip = ESP.getChipModel();
  std::string s = "{\"type\":\"hello\",\"name\":";
  s += jsonString(FW_NAME, strlen(FW_NAME));
  s += ",\"fw\":" + jsonString(FW_VERSION, strlen(FW_VERSION));
  s += ",\"protocol\":" + std::to_string(PROTOCOL);
  s += ",\"chip\":" + jsonString(chip, strlen(chip));
#if SOC_WIFI_SUPPORT_5G
  s += ",\"wifi_bands\":[\"2.4\",\"5\"]";
#else
  s += ",\"wifi_bands\":[\"2.4\"]";
#endif
  s += ",\"can\":[\"wifi_scan\",\"wifi_channel\"";
  if (bleReady) s += ",\"ble_scan\"";
  send(s + "]}");
}

const char* securityName(wifi_auth_mode_t a) {
  switch (a) {
    case WIFI_AUTH_OPEN:            return "Open";
    case WIFI_AUTH_WEP:             return "WEP";
    case WIFI_AUTH_WPA_PSK:         return "WPA";
    case WIFI_AUTH_WPA2_PSK:        return "WPA2";
    case WIFI_AUTH_WPA_WPA2_PSK:    return "WPA/WPA2";
    case WIFI_AUTH_WPA3_PSK:        return "WPA3";
    case WIFI_AUTH_WPA2_WPA3_PSK:   return "WPA2/WPA3";
    case WIFI_AUTH_OWE:             return "Enhanced Open";
    case WIFI_AUTH_WPA_ENTERPRISE:
    case WIFI_AUTH_WPA2_ENTERPRISE:
    case WIFI_AUTH_WPA3_ENTERPRISE:
    case WIFI_AUTH_WPA2_WPA3_ENTERPRISE:
    case WIFI_AUTH_WPA3_ENT_192:    return "Enterprise";
    default:                        return "Other";
  }
}

void sendWifi(int i) {
  String ssid = WiFi.SSID(i);        // empty when the network hides its name
  int channel = WiFi.channel(i);
  std::string s = "{\"type\":\"wifi\",\"ssid\":" + jsonString(ssid.c_str(), ssid.length());
  s += ",\"bssid\":\"" + std::string(WiFi.BSSIDstr(i).c_str()) + "\"";
  s += ",\"band\":\"" + std::string(channel > 14 ? "5" : "2.4") + "\"";
  s += ",\"ch\":" + std::to_string(channel);
  s += ",\"rssi\":" + std::to_string(WiFi.RSSI(i));
  s += ",\"sec\":\"" + std::string(securityName(WiFi.encryptionType(i))) + "\"}";
  send(s);
}

void sendBle(const BleHit& h) {
  std::string s = "{\"type\":\"ble\",\"name\":" + jsonString(h.name, h.nameLen);
  s += ",\"addr\":\"" + std::string(h.address) + "\"";
  s += ",\"addr_type\":\"" + std::string(h.randomAddress ? "random" : "public") + "\"";
  s += ",\"rssi\":" + std::to_string(h.rssi);
  if (h.isBeacon) {
    const uint8_t* u = h.uuid;
    char uuid[37];
    snprintf(uuid, sizeof(uuid),
             "%02X%02X%02X%02X-%02X%02X-%02X%02X-%02X%02X-%02X%02X%02X%02X%02X%02X",
             u[0], u[1], u[2], u[3], u[4], u[5], u[6], u[7],
             u[8], u[9], u[10], u[11], u[12], u[13], u[14], u[15]);
    s += ",\"ibeacon\":{\"uuid\":\"" + std::string(uuid) + "\"";
    s += ",\"major\":" + std::to_string(h.major);
    s += ",\"minor\":" + std::to_string(h.minor) + "}";
  }
  send(s + "}");
}

void sendRoundDone(const char* scan, int count) {
  send("{\"type\":\"round\",\"scan\":\"" + std::string(scan) +
       "\",\"count\":" + std::to_string(count) + "}");
}

// ---- Scanning ----

void stopScan() {
  if (mode == WIFI_SCAN) {
    esp_wifi_scan_stop();
    WiFi.scanDelete();
  } else if (mode == BLE_SCAN) {
    BLEDevice::getScan()->stop();
    xQueueReset(bleHits);
  }
  mode = IDLE;
  roundRunning = false;
  nextStart = millis() + RETRY_MS;   // let the radio finish before a new scan
}

void startScan(Mode m) {
  stopScan();
  mode = m;
  startFailures = 0;
  std::string s = "{\"type\":\"started\",\"scan\":\"" + std::string(m == WIFI_SCAN ? "wifi" : "ble") + "\"";
  if (m == WIFI_SCAN) s += ",\"channel\":" + std::to_string(wifiChannel);
  send(s + "}");
}

// Called when a scan round starts or fails to start. Gives up after a while.
void noteStart(bool ok) {
  roundRunning = ok;
  if (ok) {
    startFailures = 0;
    return;
  }
  nextStart = millis() + RETRY_MS;
  if (++startFailures >= MAX_START_FAILURES) {
    stopScan();
    sendError("the scan would not start");
    send("{\"type\":\"stopped\",\"reason\":\"error\"}");
  }
}

void runWifi() {
  if (!roundRunning) {
    if ((long)(millis() - nextStart) < 0) return;
    // background, include hidden networks, listen only, one channel or all (0)
    noteStart(WiFi.scanNetworks(true, true, true, WIFI_MS_PER_CHANNEL, wifiChannel) != WIFI_SCAN_FAILED);
    return;
  }
  int found = WiFi.scanComplete();
  if (found == WIFI_SCAN_RUNNING) return;
  if (found < 0) {
    noteStart(false);
    return;
  }
  for (int i = 0; i < found && i < 255; i++) sendWifi(i);
  sendRoundDone("wifi", found);
  WiFi.scanDelete();
  roundRunning = false;
}

void runBle() {
  // Read the flag before emptying the queue, so nothing slips in between.
  bool done = roundRunning && bleRoundDone;

  BleHit h;
  while (xQueueReceive(bleHits, &h, 0) == pdTRUE) {
    sendBle(h);
    bleSeen++;
  }

  if (done) {
    sendRoundDone("ble", bleSeen);
    roundRunning = false;
  }
  if (!roundRunning && (long)(millis() - nextStart) >= 0) {
    bleSeen = 0;
    bleRoundDone = false;
    // Short rounds, because the library remembers every device until the next
    // round starts and would slowly run out of memory.
    noteStart(BLEDevice::getScan()->start(BLE_ROUND_SECONDS, onBleRoundDone, false));
  }
}

// ---- Commands from the app ----

void handleLine(const std::string& line) {
  std::string cmd = parseCommand(line);
  if (cmd.empty()) {
    if (line.find_first_not_of(" \t\r\n") != std::string::npos) sendError("no command in that line");
    return;
  }
  lastCommand = millis();

  if (cmd == "hello") {
    sendHello();
  } else if (cmd == "wifi_scan") {
    long ch = parseIntField(line, "channel", 0);   // 0 or missing = all channels
    wifiChannel = (ch < 0 || ch > 177) ? 0 : (uint8_t)ch;
#if !SOC_WIFI_SUPPORT_5G
    if (wifiChannel > 14) {
      sendError("that channel is 5 GHz; this board is 2.4 GHz only (needs an ESP32-C5)");
      return;
    }
#endif
    startScan(WIFI_SCAN);
  } else if (cmd == "ble_scan") {
    if (bleReady) startScan(BLE_SCAN);
    else sendError("Bluetooth did not start on this board");
  } else if (cmd == "stop") {
    stopScan();
    send("{\"type\":\"stopped\",\"reason\":\"command\"}");
  } else if (cmd == "ping") {
    send("{\"type\":\"pong\"}");
  } else {
    sendError("unknown command");
  }
}

void readSerial() {
  static std::string line;
  static bool tooLong = false;
  while (Serial.available() > 0) {
    char c = Serial.read();
    if (c == '\n' || c == '\r') {
      if (tooLong) sendError("line too long");
      else handleLine(line);
      line.clear();
      tooLong = false;
    } else if (line.size() >= MAX_LINE) {
      tooLong = true;                // ignore the rest of this line
    } else {
      line += c;
    }
  }
}

void setup() {
  Serial.setTxBufferSize(2048);
  Serial.begin(115200);
  delay(300);

  WiFi.persistent(false);
  WiFi.mode(WIFI_STA);
  WiFi.setAutoReconnect(false);
  WiFi.setScanTimeout(20000);
#if SOC_WIFI_SUPPORT_5G
  WiFi.setBandMode(WIFI_BAND_MODE_AUTO);       // C5: scan 2.4 GHz and 5 GHz
#endif

  bleHits = xQueueCreate(48, sizeof(BleHit));
  bleReady = bleHits != nullptr && BLEDevice::init("");
  if (bleReady) {
    BLEScan* scan = BLEDevice::getScan();
    scan->setAdvertisedDeviceCallbacks(new BleEvents(), false);
    scan->setActiveScan(true);                 // ask devices for their names
    scan->setInterval(100);
    scan->setWindow(90);
  }

  sendHello();
}

void loop() {
  readSerial();

  if (mode != IDLE && millis() - lastCommand >= IDLE_STOP_MS) {
    stopScan();
    send("{\"type\":\"stopped\",\"reason\":\"idle\"}");
  }

  if (mode == WIFI_SCAN) runWifi();
  else if (mode == BLE_SCAN) runBle();

  delay(5);
}
