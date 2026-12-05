"""Event storage (SQLite). Ingestion is idempotent because SQS delivers at-least-once."""
from __future__ import annotations

import json
import sqlite3
import threading
from typing import Iterable

REQUIRED = ("type", "sessionId", "botId", "turn", "timestamp")

SCHEMA = """
CREATE TABLE IF NOT EXISTS events (
    event_key   TEXT PRIMARY KEY,
    type        TEXT NOT NULL,
    session_id  TEXT NOT NULL,
    bot_id      TEXT NOT NULL,
    turn        INTEGER NOT NULL,
    intent      TEXT,
    confidence  REAL,
    attributes  TEXT NOT NULL,
    ts          TEXT NOT NULL
);
CREATE INDEX IF NOT EXISTS idx_events_bot ON events(bot_id, type);
"""


class ValidationError(ValueError):
    pass


def event_key(e: dict) -> str:
    """Natural key: the same event redelivered by SQS maps to the same row."""
    attrs = e.get("attributes") or {}
    return "|".join(str(x) for x in (e["sessionId"], e["turn"], e["type"], e.get("intent") or "", attrs.get("slot", ""), attrs.get("reason", "")))


def validate(e: dict) -> dict:
    if not isinstance(e, dict):
        raise ValidationError("event must be an object")
    missing = [k for k in REQUIRED if e.get(k) in (None, "")]
    if missing:
        raise ValidationError(f"missing fields: {', '.join(missing)}")
    if not isinstance(e["turn"], int) or e["turn"] < 0:
        raise ValidationError("turn must be a non-negative integer")
    conf = e.get("confidence", 0) or 0
    if not 0 <= float(conf) <= 1:
        raise ValidationError("confidence must be in [0, 1]")
    if not isinstance(e.get("attributes", {}) or {}, dict):
        raise ValidationError("attributes must be an object")
    return e


class EventStore:
    def __init__(self, path: str = ":memory:"):
        self._lock = threading.Lock()
        self._db = sqlite3.connect(path, check_same_thread=False)
        self._db.executescript(SCHEMA)

    def ingest(self, events: Iterable[dict]) -> tuple[int, int]:
        """Returns (inserted, duplicates). Validates everything before writing anything."""
        rows = []
        for e in events:
            validate(e)
            rows.append(
                (
                    event_key(e),
                    e["type"],
                    e["sessionId"],
                    e["botId"],
                    e["turn"],
                    e.get("intent"),
                    float(e.get("confidence") or 0),
                    json.dumps(e.get("attributes") or {}, sort_keys=True),
                    str(e["timestamp"]),
                )
            )
        with self._lock, self._db:
            before = self._db.total_changes
            self._db.executemany("INSERT OR IGNORE INTO events VALUES (?,?,?,?,?,?,?,?,?)", rows)
            inserted = self._db.total_changes - before
        return inserted, len(rows) - inserted

    def rows(self, bot_id: str | None = None) -> list[dict]:
        q = "SELECT type, session_id, bot_id, turn, intent, confidence, attributes, ts FROM events"
        args: tuple = ()
        if bot_id:
            q += " WHERE bot_id = ?"
            args = (bot_id,)
        with self._lock:
            cur = self._db.execute(q + " ORDER BY session_id, turn", args)
            cols = [c[0] for c in cur.description]
            out = [dict(zip(cols, r)) for r in cur.fetchall()]
        for r in out:
            r["attributes"] = json.loads(r["attributes"])
        return out
