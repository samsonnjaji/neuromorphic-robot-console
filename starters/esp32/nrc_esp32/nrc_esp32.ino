// Shows an ESP32 robot in the NRC app: the distance an HC-SR04 ultrasonic sensor measures straight ahead.
// Start `nrc-edge nearby` on a computer or Raspberry Pi on the same Wi-Fi, then fill in the five lines below.
// The ESP32 sends plain http, which others on the same Wi-Fi could read. Use your own network.
#include <HTTPClient.h>
#include <WiFi.h>
#include <sys/time.h>

const char* WIFI_NAME = "your Wi-Fi";
const char* WIFI_PASSWORD = "your Wi-Fi password";
const char* COMPUTER = "192.168.1.20";   // where nrc-edge runs
const char* PAIRING_CODE = "ABCD-2345";  // what nrc-edge shows
const char* ROBOT_ID = "esp32-robot";

const int TRIGGER_PIN = 5;
const int ECHO_PIN = 18;  // through a voltage divider: the sensor answers with 5 V, the ESP32 takes 3.3 V

int64_t unixMs() {
  timeval now;
  gettimeofday(&now, nullptr);
  return (int64_t)now.tv_sec * 1000 + now.tv_usec / 1000;
}

// Metres, or a negative number when nothing answered.
float distanceAhead() {
  digitalWrite(TRIGGER_PIN, LOW);
  delayMicroseconds(2);
  digitalWrite(TRIGGER_PIN, HIGH);
  delayMicroseconds(10);
  digitalWrite(TRIGGER_PIN, LOW);
  unsigned long echo = pulseIn(ECHO_PIN, HIGH, 25000);
  return echo == 0 ? -1.0f : echo * 0.0001715f;
}

void setup() {
  Serial.begin(115200);
  pinMode(TRIGGER_PIN, OUTPUT);
  pinMode(ECHO_PIN, INPUT);
  WiFi.begin(WIFI_NAME, WIFI_PASSWORD);
  while (WiFi.status() != WL_CONNECTED) {
    Serial.println("Connecting to the Wi-Fi");
    delay(500);
  }
  // NRC needs the real time, because every snapshot must be newer than the last one, also after a restart.
  configTime(0, 0, "pool.ntp.org");
  while (time(nullptr) < 1700000000) {
    Serial.println("Waiting for the time from the internet");
    delay(500);
  }
}

void loop() {
  static HTTPClient http;
  int64_t now = unixMs();
  // The number must keep rising, also after a restart, so it starts from the clock.
  static int64_t sequence = now;
  sequence++;
  float distance = distanceAhead();

  // No answer from the sensor means no reading. It is left out, never sent as a made-up number.
  char lidar[80] = "";
  if (distance >= 0) snprintf(lidar, sizeof(lidar), ",\"lidar\":[{\"angleRadians\":0,\"distanceMeters\":%.3f}]", distance);
  char body[400];
  snprintf(body, sizeof(body),
           "{\"schemaVersion\":1,\"messageType\":\"telemetry.snapshot\",\"robotId\":\"%s\",\"sequence\":%lld,"
           "\"timestampUnixMs\":%lld,\"payload\":{\"sequence\":%lld,\"timestampMs\":%lld%s}}",
           ROBOT_ID, sequence, now, sequence, now, lidar);

  http.setReuse(true);
  http.begin(String("http://") + COMPUTER + ":8791/api/v1/robots/" + ROBOT_ID + "/telemetry");
  http.addHeader("Content-Type", "application/json");
  http.addHeader("Authorization", String("Bearer ") + PAIRING_CODE);
  int answer = http.POST(body);
  if (answer != 202) Serial.printf("NRC did not take the snapshot: %d\n", answer);
  http.end();
  delay(200);
}
