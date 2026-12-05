"""Afterglow development diagnostics. No third-party dependencies."""
import argparse
from contextlib import closing
import json
import re
import sqlite3
import time
import uuid
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from urllib.parse import urlsplit, parse_qs

MAX_BODY = 8192
MAX_ROWS = 5000
COMPONENTS = {"playback", "artwork", "catalog", "account", "library", "app"}
TOKEN = re.compile(r"[A-Za-z0-9_.$<>-]{1,120}")
FRAME = re.compile(r"com\.afterglow\.recordroom\.[A-Za-z0-9_.$<>-]{1,180}:\d{1,6}")
REQUIRED = {"id", "component", "operation", "error_type", "frames", "android_sdk", "app_version"}
OPTIONAL = {"code"}

def validate(event):
    if not isinstance(event, dict) or not REQUIRED <= event.keys() or event.keys() - REQUIRED - OPTIONAL:
        raise ValueError("invalid fields")
    if not isinstance(event["id"], str) or str(uuid.UUID(event["id"])) != event["id"]:
        raise ValueError("invalid event id")
    if not isinstance(event["component"], str) or event["component"] not in COMPONENTS:
        raise ValueError("invalid component")
    for key in ("operation", "error_type", "app_version"):
        if not isinstance(event[key], str) or not TOKEN.fullmatch(event[key]):
            raise ValueError("invalid field")
    frames = event["frames"]
    if not isinstance(frames, list) or len(frames) > 8 or any(not isinstance(f, str) or not FRAME.fullmatch(f) for f in frames):
        raise ValueError("invalid stack frames")
    if type(event["android_sdk"]) is not int or not 1 <= event["android_sdk"] <= 999:
        raise ValueError("invalid SDK")
    if "code" in event and (type(event["code"]) is not int or not -100000 <= event["code"] <= 100000):
        raise ValueError("invalid error code")
    return event

def connect(path):
    db = sqlite3.connect(path, timeout=10)
    db.execute("PRAGMA journal_mode=WAL")
    db.execute("""CREATE TABLE IF NOT EXISTS events (
        id TEXT PRIMARY KEY, received_at INTEGER NOT NULL, component TEXT NOT NULL,
        operation TEXT NOT NULL, payload TEXT NOT NULL)""")
    return db

def save(path, event):
    with closing(connect(path)) as db, db:
        cursor = db.execute("INSERT OR IGNORE INTO events VALUES (?, ?, ?, ?, ?)",
            (event["id"], int(time.time()), event["component"], event["operation"], json.dumps(event, separators=(",", ":"))))
        inserted = cursor.rowcount == 1
        db.execute("DELETE FROM events WHERE rowid IN (SELECT rowid FROM events ORDER BY rowid DESC LIMIT -1 OFFSET ?)", (MAX_ROWS,))
    return inserted

STATIC = Path(__file__).with_name("static")
WINDOWS = {"1h": 3600, "24h": 86400, "7d": 604800, "all": None}

def dashboard_data(path, query):
    def one(key, default):
        return query.get(key, [default])[0]
    window = one("range", "24h")
    component = one("component", "all")
    term = one("q", "").strip()[:120].lower()
    if window not in WINDOWS or component not in COMPONENTS | {"all"}:
        raise ValueError("invalid filter")
    page = max(1, min(int(one("page", "1")), 100))
    now = int(time.time())
    with closing(connect(path)) as db:
        start = now - WINDOWS[window] if WINDOWS[window] else (
            db.execute("SELECT MIN(received_at) FROM events").fetchone()[0] or now - 3600
        )
        rows = db.execute("SELECT received_at, payload FROM events WHERE received_at >= ? ORDER BY rowid DESC", (start,)).fetchall()
    events = [{"received_at": stamp, **json.loads(payload)} for stamp, payload in rows]
    counts = {c: 0 for c in sorted(COMPONENTS)}
    operations = {}
    bins = [0] * 24
    span = max(24, now - start + 1)
    step = (span + 23) // 24
    for event in events:
        counts[event["component"]] += 1
        key = (event["component"], event["operation"])
        operations[key] = operations.get(key, 0) + 1
        bins[min(23, max(0, (event["received_at"] - start) // step))] += 1
    filtered = [e for e in events if (component == "all" or e["component"] == component)
                and (not term or term in " ".join(str(e.get(k, "")) for k in
                    ("component", "operation", "error_type", "code", "app_version", "android_sdk")).lower())]
    page = min(page, max(1, (len(filtered) + 49) // 50))
    return {"now": now, "range": window, "total": len(events), "crashes": sum(e["operation"] == "uncaught_exception" for e in events),
            "counts": counts, "last_event": events[0]["received_at"] if events else None,
            "trend": [{"time": start + i * step, "count": n} for i, n in enumerate(bins)],
            "top": [{"component": c, "operation": o, "count": n}
                    for (c, o), n in sorted(operations.items(), key=lambda item: (-item[1], item[0]))[:5]],
            "filtered_total": len(filtered), "page": page, "page_size": 50, "events": filtered[(page-1)*50:page*50]}

def handler_for(path):
    class Handler(BaseHTTPRequestHandler):
        def setup(self):
            super().setup()
            self.connection.settimeout(5)

        def log_message(self, *args):
            # Do not log IPs, URLs, request headers or request bodies.
            pass

        def reply(self, status, payload):
            body = json.dumps(payload).encode()
            self.send_response(status)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.end_headers()
            self.wfile.write(body)

        def asset(self, name, mime):
            body = (STATIC / name).read_bytes()
            self.send_response(200)
            self.send_header("Content-Type", mime)
            self.send_header("Content-Length", str(len(body)))
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            self.send_header("Referrer-Policy", "no-referrer")
            self.send_header("Content-Security-Policy", "default-src 'self'; script-src 'self'; style-src 'self'; connect-src 'self'; object-src 'none'; base-uri 'none'; frame-ancestors 'none'")
            self.end_headers()
            self.wfile.write(body)

        def do_GET(self):
            parsed = urlsplit(self.path)
            if parsed.path == "/health":
                self.reply(200, {"status": "ok"})
            elif parsed.path == "/":
                self.asset("index.html", "text/html; charset=utf-8")
            elif parsed.path == "/dashboard.css":
                self.asset("dashboard.css", "text/css; charset=utf-8")
            elif parsed.path == "/dashboard.js":
                self.asset("dashboard.js", "text/javascript; charset=utf-8")
            elif parsed.path == "/v1/dashboard":
                try:
                    self.reply(200, dashboard_data(path, parse_qs(parsed.query, max_num_fields=8)))
                except (ValueError, TypeError):
                    self.reply(400, {"error": "invalid filter"})
                except sqlite3.Error:
                    self.reply(503, {"error": "storage unavailable"})
            else:
                self.reply(404, {"error": "not found"})

        def do_POST(self):
            if self.path != "/v1/errors":
                self.reply(404, {"error": "not found"})
                return
            if self.headers.get("Content-Type", "").split(";")[0].strip() != "application/json":
                self.reply(415, {"error": "JSON required"})
                return
            try:
                length = int(self.headers.get("Content-Length", "0"))
                if not 0 < length <= MAX_BODY:
                    self.reply(413, {"error": "invalid body size"})
                    return
                event = validate(json.loads(self.rfile.read(length)))
            except (ValueError, TypeError, UnicodeError, OSError, RecursionError):
                self.reply(400, {"error": "invalid event"})
                return
            try:
                inserted = save(path, event)
            except sqlite3.Error:
                self.reply(503, {"error": "storage unavailable"})
                return
            if inserted:
                print(f"[{time.strftime('%H:%M:%S')}] {event['component']}/{event['operation']} "
                      f"{event['error_type']} code={event.get('code', '-')}", flush=True)
            self.reply(201 if inserted else 200, {"accepted": True})
    return Handler

def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=8765)
    parser.add_argument("--db", type=Path, default=Path(__file__).with_name("errors.sqlite3"))
    parser.add_argument("--recent", type=int, metavar="N", help="Print recent events instead of starting server")
    args = parser.parse_args()
    args.db.parent.mkdir(parents=True, exist_ok=True)
    with closing(connect(args.db)) as db, db:
        if args.recent is not None:
            for received, payload in db.execute("SELECT received_at, payload FROM events ORDER BY rowid DESC LIMIT ?", (max(0, min(args.recent, MAX_ROWS)),)):
                print(json.dumps({"received_at": received, **json.loads(payload)}, indent=2))
            return
    with ThreadingHTTPServer(("127.0.0.1", args.port), handler_for(args.db)) as server:
        print(f"Afterglow dashboard: http://127.0.0.1:{args.port}/", flush=True)
        print(f"Error receiver: http://127.0.0.1:{args.port}/v1/errors", flush=True)
        print(f"Database: {args.db}", flush=True)
        try:
            server.serve_forever()
        except KeyboardInterrupt:
            pass

if __name__ == "__main__":
    main()
