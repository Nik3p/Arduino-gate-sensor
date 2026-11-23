"""Gate sensor backend.

Receives OPEN/CLOSED events from the Arduino on /event and forwards them to the
Android app via FCM. /register stores the app's Firebase Installation ID (FID).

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

# Anchor paths to this file so the server works from any CWD.
BASE_DIR = Path(__file__).resolve().parent
load_dotenv(BASE_DIR / ".env")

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
db.init_db()

def secret_ok(provided, expected):
    # compare_digest avoids timing leaks; encode() compares bytes.
    if provided is None:
        return False
    return hmac.compare_digest(provided.encode(), expected.encode())

def save_fid(fid):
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
    if load_fid() == dead_fid:
        FID_PATH.unlink(missing_ok=True)

def send_push(fid,body,ts):

    # fid= replaces the deprecated token= (needs firebase-admin >= 7.5).
    message = messaging.Message(
        notification = messaging.Notification(title = "GATE", body = body),
        
        data = {"state": body, "ts": str(ts)},
        android = messaging.AndroidConfig(
            priority = "high",
            notification = messaging.AndroidNotification(channel_id = "gate_events"),
        ),
        fid = fid
    )

    try:
        response = messaging.send(message)
    except messaging.UnregisteredError as e:
        # Dead FID can't recover alone; clear it so the app re-registers.
        print(f"FID is no longer registered, clearing it: {e}")
        clear_fid(fid)
        abort(410)
    except Exception as e:
        # Other failures are transient/upstream; surface as 502.
        print(f"Push failed: {e}")
        abort(502)

    print('Successfully sent message:', response)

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

    ts = int(time.time())
    db.add_event(state,ts)

    fid = load_fid()
    if not fid:
        # No FID yet means the app hasn't registered.
        abort(503)
    send_push(fid, state,ts)

    return 'OK'

@app.get("/state")
def state():
    registerToken = request.headers.get("X-Register-Token")
    if not secret_ok(registerToken,RSECRET):
        abort(401)

    event = db.latest_event()
    if event is None:
        return jsonify({"state": "UNKNOWN", "ts": None})
    return jsonify(event)

@app.get("/events")
def events():
    registerToken = request.headers.get("X-Register-Token")
    if not secret_ok(registerToken,RSECRET):
        abort(401)

    limit = request.args.get("limit", 50, type=int)
    limit = max(1, min(limit, 200))
    return jsonify(db.recent_events(limit))


if __name__ == "__main__":
    # waitress is a real WSGI server; app.run is dev-only.
    from waitress import serve
    # LAN: all interfaces. Behind a VPS proxy, bind 127.0.0.1.
    serve(app, host="0.0.0.0", port=5000, threads=4)
    