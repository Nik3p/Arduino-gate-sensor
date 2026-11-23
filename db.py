import sqlite3
from contextlib import closing
from pathlib import Path

DB_PATH = Path(__file__).resolve().parent / "events.db"
MAX_EVENTS = 200

def _connect():
    conn = sqlite3.connect(DB_PATH)
    conn.row_factory = sqlite3.Row
    return conn

def init_db():
    with closing(_connect()) as  conn, conn:
        conn.execute("PRAGMA journal_mode=WAL")
        conn.execute(""" CREATE TABLE IF NOT EXISTS events (
            id INTEGER PRIMARY KEY AUTOINCREMENT,
            sensor_id TEXT NOT NULL DEFAULT 'gate',
            state TEXT NOT NULL,
            ts INTEGER NOT NULL)
        """)
        conn.execute("CREATE INDEX IF NOT EXISTS idx_events_ts ON events(ts)")

def add_event(state,ts):
    with closing(_connect()) as conn, conn:
        conn.execute("INSERT INTO events (state,ts) VALUES (?, ?)", (state,ts))
        conn.execute("DELETE FROM events WHERE id NOT IN ( SELECT id FROM events ORDER BY id DESC LIMIT ?)",(MAX_EVENTS,))
        
def latest_event():
    with closing(_connect()) as conn:
        row = conn.execute("SELECT state, ts FROM events ORDER BY id DESC LIMIT 1").fetchone()
        return dict(row) if row else None

def recent_events(limit):
    with closing(_connect()) as conn:
        rows = conn.execute("SELECT state, ts FROM events ORDER by id DESC LIMIT ?", (limit,)).fetchall()
        return [dict(r) for r in rows]