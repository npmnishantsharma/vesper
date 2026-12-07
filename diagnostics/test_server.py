import json
from contextlib import closing
import tempfile
import threading
import unittest
import urllib.request
import urllib.error
import uuid
from pathlib import Path
from http.server import ThreadingHTTPServer
from server import handler_for, connect

class ServerTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.db = Path(self.tmp.name) / "events.db"
        self.server = ThreadingHTTPServer(("127.0.0.1", 0), handler_for(self.db))
        self.thread = threading.Thread(target=self.server.serve_forever, daemon=True)
        self.thread.start()
        self.url = f"http://127.0.0.1:{self.server.server_port}/v1/errors"
        self.event = {"id": str(uuid.uuid4()), "component": "playback", "operation": "player_error",
            "error_type": "PlaybackException", "frames": ["in.nishantapps.vesper.playback.PlaybackService.onCreate:99"],
            "android_sdk": 35, "app_version": "0.1.0", "code": 2004}

    def tearDown(self):
        self.server.shutdown()
        self.server.server_close()
        self.thread.join()
        self.tmp.cleanup()

    def send(self, event):
        req = urllib.request.Request(self.url, data=json.dumps(event).encode(), headers={"Content-Type":"application/json"})
        try:
            with urllib.request.urlopen(req, timeout=3) as response:
                return response.status
        except urllib.error.HTTPError as error:
            with error:
                return error.code

    def test_persist_and_deduplicate(self):
        self.assertEqual(201, self.send(self.event))
        self.assertEqual(200, self.send(self.event))
        with closing(connect(self.db)) as db:
            self.assertEqual(1, db.execute("SELECT COUNT(*) FROM events").fetchone()[0])

    def test_reject_extra_sensitive_fields(self):
        self.assertEqual(400, self.send({**self.event, "cookie": "dummy"}))
        self.assertEqual(400, self.send({**self.event, "url": "https://example.org"}))

    def test_reject_invalid_frames(self):
        self.assertEqual(400, self.send({**self.event, "frames": ["https://example.org/?token=dummy"]}))

    def get(self, path):
        with urllib.request.urlopen(self.url.removesuffix("/v1/errors") + path, timeout=3) as response:
            return response.status, response.headers, response.read()

    def test_dashboard_assets(self):
        status, headers, body = self.get("/")
        self.assertEqual(200, status)
        self.assertIn(b"Error monitor", body)
        self.assertIn("script-src 'self'", headers["Content-Security-Policy"])
        self.assertEqual(200, self.get("/dashboard.css")[0])
        self.assertEqual(200, self.get("/dashboard.js")[0])

    def test_dashboard_summary_and_filters(self):
        self.assertEqual(201, self.send(self.event))
        self.assertEqual(201, self.send({**self.event, "id": str(uuid.uuid4()), "component": "artwork", "operation": "decode_cover_failed"}))
        self.assertEqual(201, self.send({**self.event, "id": str(uuid.uuid4()), "component": "app", "operation": "uncaught_exception"}))
        data = json.loads(self.get("/v1/dashboard?range=24h&component=playback&q=2004")[2])
        self.assertEqual(3, data["total"])
        self.assertEqual(1, data["counts"]["artwork"])
        self.assertEqual(1, data["crashes"])
        self.assertEqual(3, sum(p["count"] for p in data["trend"]))
        self.assertEqual(1, data["filtered_total"])
        self.assertEqual(self.event["id"], data["events"][0]["id"])

    def test_empty_dashboard_and_page_validation(self):
        data = json.loads(self.get("/v1/dashboard?range=all&page=999")[2])
        self.assertEqual(0, data["total"])
        self.assertEqual(1, data["page"])
        self.assertEqual([], data["events"])
        with self.assertRaises(urllib.error.HTTPError) as caught:
            self.get("/v1/dashboard?component=notreal")
        with caught.exception as error:
            self.assertEqual(400, error.code)

    def test_pagination(self):
        from server import save
        for i in range(52):
            save(self.db, {**self.event, "id": str(uuid.uuid4())})
        first = json.loads(self.get("/v1/dashboard?page=1")[2])
        second = json.loads(self.get("/v1/dashboard?page=2")[2])
        self.assertEqual(52, first["filtered_total"])
        self.assertEqual(50, len(first["events"]))
        self.assertEqual(2, len(second["events"]))
        self.assertFalse(set(e["id"] for e in first["events"]) & set(e["id"] for e in second["events"]))


if __name__ == "__main__":
    unittest.main()
