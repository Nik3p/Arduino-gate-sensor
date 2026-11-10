# Gate Sensor Monitor

A reed-switch gate sensor that reports `OPEN` / `CLOSED` events from an Arduino
UNO R4 WiFi to a small Flask server, which forwards them to an Android phone as
Firebase Cloud Messaging (FCM) push notifications.

```
Reed switch (D2) ──► Arduino UNO R4 WiFi ──POST /event──► Flask server ──FCM──► Android app
                                            (X-Token)      (server.py)          (MyFirebaseService)
```

## Components

| Part | Location | Responsibility |
|---|---|---|
| Arduino firmware | `gate_sensor/gate_sensor.ino` | Reads the reed switch, debounces it, sends `OPEN`/`CLOSED` over HTTP |
| Backend | `server.py` | Validates requests, stores the app's Firebase Installation ID (FID), sends FCM pushes |
| Android app | `Android app/` | Registers its FID with the server and receives notifications |

## Project structure

```
Arduino gate sensor/
├── server.py                     Flask backend (served by waitress)
├── requirements.txt
├── .env.example                  configuration template
├── .env                          real config (gitignored)
├── fid.txt                       stored FID (gitignored, runtime state)
├── gate_sensor/
│   ├── gate_sensor.ino
│   └── arduino_secrets.h         WiFi + server credentials (gitignored)
└── Android app/
    ├── build.gradle.kts
    ├── settings.gradle.kts
    ├── local.properties          SERVER_URL + REGISTER_TOKEN (gitignored)
    └── app/
        ├── build.gradle.kts
        ├── google-services.json  Firebase config (gitignored)
        └── src/main/
            ├── AndroidManifest.xml
            ├── java/com/example/gate_sensor/
            │   ├── MainActivity.java
            │   └── MyFirebaseService.java
            └── res/xml/network_security_config.xml
```

## Hardware

- **Board:** Arduino UNO R4 WiFi
- **Sensor:** reed switch wired between **D2** and **GND**
- The firmware enables the internal pull-up, so:
  - `HIGH` = gate open
  - `LOW` = gate closed
- A 50 ms debounce filters switch chatter.

## Prerequisites

- **Python 3.10+** (the code uses `str | None` syntax)
- A **Firebase project** with an Android app registered as `com.example.gate_sensor`
- **Android Studio** (or the Gradle wrapper) to build the app
- **Arduino IDE** with the UNO R4 board package installed
- The phone and server PC on the **same LAN** (the app registers over the LAN)

## Setup

### 1. Firebase

1. Create a Firebase project.
2. Add an Android app with package name `com.example.gate_sensor`.
3. Download `google-services.json` and place it at `Android app/app/google-services.json`.
4. Generate a service-account key (Project settings → Service accounts) and save the JSON next to `server.py`.

### 2. Server

```powershell
python -m pip install -r requirements.txt
Copy-Item .env.example .env
```

Fill in `.env`:

| Variable | Meaning |
|---|---|
| `GATE_SECRET` | Shared secret the Arduino sends as `X-Token` |
| `GATE_REGISTER_SECRET` | Shared secret the Android app sends as `X-Register-Token` |
| `FIREBASE_KEY_PATH` | Path to the service-account JSON (relative paths resolve next to `server.py`) |
| `FID_PATH` | Optional override for where the FID is stored (default `fid.txt`) |

Generate strong secrets with:

```powershell
python -c "import secrets; print(secrets.token_urlsafe(32))"
```

Start the server:

```powershell
python server.py
```

It listens on `0.0.0.0:5000` using waitress. Check it with `GET /health`.

### 3. Arduino

Fill in `gate_sensor/arduino_secrets.h`:

```cpp
#define SECRET_SSID "your-wifi"
#define SECRET_PASS "your-password"
#define SECRET_SERVER_IP "192.168.x.x"   // the server PC's LAN IP
#define SECRET_TOKEN "same-as-GATE_SECRET"
```

`SECRET_TOKEN` **must** match `GATE_SECRET` in `.env`, or `/event` returns `401`.
Upload the sketch to the board.

### 4. Android app

In `Android app/local.properties` (created by Android Studio, gitignored), add:

```properties
SERVER_URL=http://192.168.x.x:5000
REGISTER_TOKEN=same-as-GATE_REGISTER_SECRET
```

Build and install:

```powershell
cd "Android app"
.\gradlew.bat assembleDebug
```

Then install `app/build/outputs/apk/debug/app-debug.apk` on the phone, open it
once, and allow notifications. On launch the app registers its FID with the
server, which is required before any push can be delivered.

> Cleartext HTTP is only allowed for `192.168.x.x` (see
> `res/xml/network_security_config.xml`). If the server IP changes, update that
> file, `SERVER_URL`, and `SECRET_SERVER_IP`, then rebuild/reflash.

## API

| Method | Path | Auth | Body | Responses |
|---|---|---|---|---|
| `GET` | `/health` | none | – | `200 OK` |
| `POST` | `/register` | `X-Register-Token` | FID text (1–200 chars) | `200`, `400`, `401` |
| `POST` | `/event` | `X-Token` | exactly `OPEN` or `CLOSED` | `200`, `400`, `401`, `410`, `502`, `503` |

Notes:

- `410` means the stored FID is no longer registered; the server deletes it and
  the app re-registers the next time it launches.
- `503` means no FID has been registered yet.
- `502` means FCM delivery failed for another reason.
- The server stores a single FID (single-device design); a new registration
  replaces the previous one.

## Testing

In PowerShell, use `curl.exe` (plain `curl` is an alias for `Invoke-WebRequest`).
Load the secrets from `.env` without printing them:

```powershell
$base = "http://192.168.1.145:5000"
$gate = (Select-String -Path .env -Pattern '^GATE_SECRET=(.+)$').Matches.Groups[1].Value
$reg  = (Select-String -Path .env -Pattern '^GATE_REGISTER_SECRET=(.+)$').Matches.Groups[1].Value
```

Essential checks:

```powershell
# 1. Liveness
curl.exe -s -o NUL -w "%{http_code}`n" "$base/health"          # 200

# 2. Valid event (sends a real push)
curl.exe -s -o NUL -w "%{http_code}`n" -X POST "$base/event" -H "X-Token: $gate" --data "OPEN"   # 200

# 3. Wrong token
curl.exe -s -o NUL -w "%{http_code}`n" -X POST "$base/event" -H "X-Token: wrong" --data "OPEN"   # 401

# 4. Register the current FID
$fid = (Get-Content fid.txt -Raw).Trim()
curl.exe -s -o NUL -w "%{http_code}`n" -X POST "$base/register" -H "X-Register-Token: $reg" --data "$fid"   # 200
```

The server console prints the event body and the FCM send result. Note that
waitress does not log every request by default.

## Troubleshooting

| Symptom | Likely cause / fix |
|---|---|
| `/event` returns `401` | `SECRET_TOKEN` (Arduino) does not match `GATE_SECRET` (`.env`). Update the header and re-upload the sketch. |
| `/register` returns `401` | `REGISTER_TOKEN` (`local.properties`) does not match `GATE_REGISTER_SECRET`. Rebuild and reinstall the APK. |
| `/health` returns `404` | An old server process is still running. Stop it and restart `python server.py`. |
| No notification | Check for `503` (no FID registered), `410` (stale FID), notification permission on the phone, and Firebase configuration. |
| Server terminal is silent | Expected with waitress: it does not log access lines. Only application `print`s and errors appear. |
| App cannot register | The phone must be on the LAN and able to reach `SERVER_URL`; check firewall and cleartext config. |
| Changed server IP | Update `arduino_secrets.h`, `local.properties`, and `network_security_config.xml`. |

## Security notes

- `.env`, `arduino_secrets.h`, `local.properties`, `google-services.json`, the
  service-account JSON, and `fid.txt` are gitignored. Keep it that way.
- Rotate any secret that has been committed, pasted, or shipped in a build.
- `REGISTER_TOKEN` is compiled into the APK and can be extracted; acceptable for
  a personal LAN deployment, but rate limiting/App Check is recommended if the
  server is ever exposed publicly.
- Cleartext HTTP is limited to the LAN IP. Use HTTPS for any non-LAN deployment.
- The server supports one device (one stored FID).

## Roadmap

- **VPS deployment:** put the server behind Caddy/nginx with HTTPS, bind waitress
  to `127.0.0.1`, and open only 80/443.
- **Abuse protection:** rate-limit `/register` and `/event`, and/or add Firebase
  App Check or a one-time pairing code.
- **Persistent storage:** move the FID from `fid.txt` to SQLite or another store
  when deploying to containers or ephemeral hosts.
- **Service management:** run the server under systemd (or as a Windows service)
  with automatic restart.
- **Foreground notifications:** implement `onMessageReceived` so messages are
  shown while the app is open.
- **Registration reliability:** retry `/register` with backoff when the server is
  temporarily unreachable.
- **Multi-device support:** store a set of FIDs and notify all registered phones.
