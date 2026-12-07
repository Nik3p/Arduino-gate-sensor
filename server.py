"""Gate sensor backend.

Receives OPEN/CLOSED events from the Arduino on /event, stores them in SQLite
(db.py), and forwards them to the Android app via FCM. /register stores the
app's Firebase Installation ID (FID). /state and /events let the app read the
stored history.

Env vars (from .env next to this file):
  GATE_SECRET           shared token for /event
  GATE_REGISTER_SECRET  shared token for /register
  FIREBASE_KEY_PATH     service-account JSON (relative paths resolve here)
  FID_PATH              optional FID file location (default: ./fid.txt)
"""

import os
from pathlib import Path
import hmac
import firebase_admin
from firebase_admin import credentials, messaging
from flask import Flask, request, abort, jsonify
from dotenv import load_dotenv
import time
import db
import threading

# Anchor paths to this file so the server works from any CWD.
BASE_DIR = Path(__file__).resolve().parent
load_dotenv(BASE_DIR / ".env")

# Two separate secrets on purpose: the Arduino writes events with SECRET, the
# app registers and reads with RSECRET. RSECRET ships inside the APK, so it must
# never be able to post fake gate events.
SECRET = os.environ["GATE_SECRET"]
RSECRET = os.environ["GATE_REGISTER_SECRET"]

key_path = Path(os.environ["FIREBASE_KEY_PATH"])
if not key_path.is_absolute():
    key_path = BASE_DIR / key_path

FID_PATH = Path(os.environ.get("FID_PATH", BASE_DIR / "fid.txt"))
if not FID_PATH.is_absolute():
    FID_PATH = BASE_DIR / FID_PATH

cred = credentials.Certificate(str(key_path))
firebase_admin.initialize_app(cred)

app = Flask(__name__)
app.config["MAX_CONTENT_LENGTH"] = 1024
db.init_db()  # once at startup; safe to run again (IF NOT EXISTS)

CHECK_INTERVAL_S = 30
HEARTBEAT_TIMEOUT_S = 180

SENSOR_LOCK = threading.Lock()
FID_LOCK = threading.Lock()

SENSOR_STATE = {
    "last_seen": time.monotonic(),
    "online": True
}

def mark_seen():
    with SENSOR_LOCK:
        was_offline = not SENSOR_STATE["online"]
        SENSOR_STATE["last_seen"] = time.monotonic()
        SENSOR_STATE["online"] = True

    return was_offline

def check_once():
    was_offline = False
    with SENSOR_LOCK:
        if SENSOR_STATE["online"] and (time.monotonic() - SENSOR_STATE["last_seen"] > HEARTBEAT_TIMEOUT_S) :
            SENSOR_STATE["online"] = False
            was_offline = True

    if was_offline:
        notify("Sensor","No signal from the gate sensor for 3 minutes")

def checker():
    while True:
        try:
            check_once()
        except Exception as e:
            print(f"Checker failed: {e}")

        time.sleep(CHECK_INTERVAL_S)

def secret_ok(provided, expected):
    # compare_digest avoids timing leaks; encode() compares bytes.
    if not provided or not expected:
        return False
    return hmac.compare_digest(provided.encode(), expected.encode())

def save_fid(fid):
    with FID_LOCK:
        tmp = FID_PATH.with_suffix(".tmp")
        tmp.write_text(fid)
        os.replace(tmp, FID_PATH)    # temp + replace: readers never see a partial FID

def load_fid() -> str | None:
    # Missing/empty file means "no device registered".
    try:
        with open(FID_PATH, "r") as f:
            fid = f.read().strip()
    except FileNotFoundError:
        fid = None
    return fid

def clear_fid(dead_fid):
    # Idempotent: safe if another request already deleted it.
    with FID_LOCK:
        if load_fid() == dead_fid:
            FID_PATH.unlink(missing_ok=True)

# Used to send a push notification via FCM
def notify(title, body, data = None):
    #Loads the fid, builds and sends a message inside the try block so it catches all errors
    try:
        fid = load_fid()
        if not fid:
            print("No device registered, event stored but no push sent")
            return False
        
        message = messaging.Message(
            notification = messaging.Notification(title = title, body = body),
                
            data = data,
            android = messaging.AndroidConfig(
                priority = "high",
                # Must match GateNotifications.CHANNEL_ID in the app, or the push
                # silently falls back to FCM's default channel.
                notification = messaging.AndroidNotification(channel_id = "gate_events"),
            ),
            fid = fid
            )

        response = messaging.send(message)
        print('Successfully sent message:', response)
        return True
    except messaging.UnregisteredError as e:
        # Dead FID can't recover alone; clear it so the app re-registers.
        print(f"FID is no longer registered, clearing it: {e}")
        clear_fid(fid)
    except Exception as e:
        print(f"Push failed: {e}")    

    return False
 
def send_push(body,ts):
    # Wrapper for notify, only used for gate events
    notify("GATE", body, {"state": body, "ts": str(ts)})

@app.post("/heartbeat")
def heartbeat():
    token = request.headers.get("X-Token")
    if not secret_ok(token,SECRET):
        abort(401)

    if mark_seen():
        notify("Sensor","Sensor is back online")

    return "OK"

        
@app.get("/health")
def health():
    # Unauthenticated on purpose: liveness only, exposes nothing.
    return "OK"

@app.post("/register")
def register():
    # Single-device design: a new registration replaces the stored FID.
    registerToken = request.headers.get("X-Register-Token")
    if not secret_ok(registerToken,RSECRET):
        abort(401)

    fid = request.get_data(as_text=True).strip()
    if not fid or len(fid) > 200:
        abort(400)

    save_fid(fid)

    return "OK"

@app.post("/event")
def event():
    token = request.headers.get("X-Token")
    if not secret_ok(token,SECRET):
        abort(401)

    state = request.get_data(as_text=True)
    # Sketch sends exact uppercase bodies; anything else is a bug/abuse.
    if state not in ("OPEN", "CLOSED"):
        abort(400)
    print(state)

    # event counts as a sign of life
    mark_seen()

    # The server stamps the time because the Arduino has no clock.
    ts = int(time.time())

    # Store first, push second: history survives a failed push (503/502 below
    # describe the push, not the stored event).
    db.add_event(state,ts)

    send_push(state,ts)

    return 'OK'

@app.get("/state")
def state():
    registerToken = request.headers.get("X-Register-Token")
    if not secret_ok(registerToken,RSECRET):
        abort(401)

    event = db.latest_event()
    if event is None:
        # Empty database. The app maps this UNKNOWN reply to "no data".
        return jsonify({"state": "UNKNOWN", "ts": None})
    return jsonify(event)

@app.get("/events")
def events():
    registerToken = request.headers.get("X-Register-Token")
    if not secret_ok(registerToken,RSECRET):
        abort(401)

    limit = request.args.get("limit", 50, type=int)
    # Clamp so a client can't ask for 0, a negative number, or the whole table.
    # 200 matches MAX_EVENTS in db.py.
    limit = max(1, min(limit, 200))
    return jsonify(db.recent_events(limit))


if __name__ == "__main__":
    # waitress is a real WSGI server; app.run is dev-only.
    from waitress import serve

    threading.Thread(target=checker,daemon=True).start()

    # LAN: all interfaces. Behind a VPS proxy, bind 127.0.0.1.
    # 4 threads is why db.py opens one connection per call: SQLite connections
    # can't be shared across threads.
    serve(app, host=os.environ.get("BIND_HOST", "127.0.0.1"), port=5000, threads=4,
      max_request_body_size=1024)