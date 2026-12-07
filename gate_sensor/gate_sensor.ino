// Reed switch on D2 (INPUT_PULLUP): HIGH = open, LOW = closed.
#include "WiFiS3.h"
#include "WiFiSSLClient.h"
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

const unsigned long HEARTBEAT_INTERVAL_MS = 60000UL;
unsigned long lastHeartbeat = 0;

WiFiSSLClient client;

// Every serial line is prefixed with uptime in seconds, so the 60 s heartbeat
// cadence, retries and reconnects are readable in the monitor.
void logPrefix() {
  Serial.print('[');
  Serial.print(millis() / 1000);
  Serial.print("s] ");
}

void logMsg(const char* msg) {
  logPrefix();
  Serial.println(msg);
}

bool postRequest(const char* path, const char* body ) {
  char buffer[64];
  char temp;
  int i=0;

  if (client.connect(SECRET_SERVER_HOST, 443)) {
    client.print("POST ");
    client.print(path);
    client.print(" HTTP/1.1\r\n");
    client.print("Host: ");
    client.print(SECRET_SERVER_HOST);
    client.print("\r\n");
    client.print("X-Token: ");
    client.print(SECRET_TOKEN);
    client.print("\r\n");
    client.print("Content-Type: text/plain\r\n");
    client.print("Connection: close\r\n");
    client.print("Content-Length: ");
    client.print(strlen(body));
    client.print("\r\n\r\n");
    client.print(body);

    // Read the reply before stop(): the R4 modem can drop the POST if the socket closes early.
    unsigned long start = millis();
    while ((client.connected() || client.available()) && millis() - start < 5000) {
      if (client.available()) { 
        temp = client.read();
        if (temp == '\n') {
          break;
        }
        else if (i < 63 && temp != '\r') {
          buffer[i] = temp;
          i++;
        }
      }
    }
    buffer[i] = '\0';

    if (i == 0) {
      client.stop();
      return false;
    }

    int code = 0;
    if (strncmp(buffer, "HTTP/", 5) == 0) {
      const char *space = strchr(buffer, ' ');
      if (space != nullptr) {
        code = atoi(space + 1);
      }
    }

    client.stop();

    if (code < 200 || code >= 300) {
      logPrefix();
      Serial.print("HTTP status: ");
      Serial.println(code);
      return false;
    }
    return true;
  }
  logMsg("Connect to client failed");
  return false;
}

bool postEvent(const char* msg) {
  return postRequest("/event", msg);
}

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

  logMsg("WiFi connected");
  Serial.print("IP: ");
  Serial.println(WiFi.localIP());
  Serial.print("Server: ");
  Serial.println(SECRET_SERVER_HOST);

  if (postRequest("/heartbeat", "")) {
    logMsg("Heartbeat OK");
  } else {
    logMsg("Heartbeat failed");
  }
  lastHeartbeat = millis();
}

void loop() {
  unsigned long now = millis();

  if (WiFi.status() != WL_CONNECTED) {
    if (now - lastWifiAttempt >= WIFI_RETRY_MS) {
      lastWifiAttempt = now;
      logMsg("WiFi lost, reconnecting");
      WiFi.begin(ssid, pass);
    }
    return; // don't try to send while offline
  }
  currentState = digitalRead(SENSOR_PIN);

  //Debounce logic
  if (currentState != lastState) {
    delay(50);
    currentState = digitalRead(SENSOR_PIN);

    if (currentState != lastState) {
      const char* msg = (currentState == HIGH) ? "OPEN" : "CLOSED";

      if (postEvent(msg)) {
        lastState = currentState;
        logMsg(msg);
      } else {
        logPrefix();
        Serial.print(msg);
        Serial.println(" not sent, will retry");
      }
    }
  }

  //Heartbeat post
  if (millis() - lastHeartbeat > HEARTBEAT_INTERVAL_MS) { 
    lastHeartbeat = millis();

    if (postRequest("/heartbeat", "")) {
      logMsg("Heartbeat OK");
    } else {
      logMsg("Heartbeat failed");
    }
  }
 
}
