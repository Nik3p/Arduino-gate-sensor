// Reed switch on D2 (INPUT_PULLUP): HIGH = open, LOW = closed.
#include "WiFiS3.h"
#include "arduino_secrets.h"

char ssid[] = SECRET_SSID;
char pass[] = SECRET_PASS;
int status = WL_IDLE_STATUS;

// Switch wired between D2 and GND; internal pull-up reads HIGH when open.
const int SENSOR_PIN = 2;
int lastState;
int currentState;

unsigned long lastWifiAttempt = 0;
const unsigned long WIFI_RETRY_MS = 10000;

WiFiClient client;

void setup() {
  Serial.begin(9600);
  pinMode(SENSOR_PIN,INPUT_PULLUP);
  lastState = digitalRead(SENSOR_PIN);

  while (status != WL_CONNECTED) {
    Serial.print("Connecting to: ");
    Serial.println(ssid);
    status = WiFi.begin(ssid, pass);
    delay(4000);
  }
}

void loop() {
  unsigned long now = millis();

  if (WiFi.status() != WL_CONNECTED) {
    if (now - lastWifiAttempt >= WIFI_RETRY_MS) {
      lastWifiAttempt = now;
      WiFi.begin(ssid, pass);
    }
    return;                 // don't try to send while offline
  }
  currentState = digitalRead(SENSOR_PIN);

  //Debounce logic
  if (currentState != lastState) {
    delay(50);
    currentState = digitalRead(SENSOR_PIN);

    if (currentState != lastState) {
      const char* msg = (currentState == HIGH) ? "OPEN" : "CLOSED";
      if (client.connect(SECRET_SERVER_IP, 5000)) {
        client.print("POST /event HTTP/1.1\r\n");
        client.print("Host: ");
        client.print(SECRET_SERVER_IP);
        client.print(":5000\r\n");
        client.print("X-Token: ");
        client.print(SECRET_TOKEN);
        client.print("\r\n");
        client.print("Content-Type: text/plain\r\n");
        client.print("Connection: close\r\n");
        client.print("Content-Length: ");
        client.print(strlen(msg));
        client.print("\r\n\r\n");
        client.print(msg);

        // Read the reply before stop(): the R4 modem can drop the POST if the socket closes early.
        unsigned long start = millis();
        while (client.connected() && millis() - start < 3000) {
          while (client.available()) {
            Serial.write(client.read());
          }
        }
        client.stop();
       
        lastState = currentState;
        Serial.println();
        Serial.println(msg);
      }
    }
  }
 
}