"""Loopback-only receiver for the OA, finance and notification integration demo."""
import argparse
import json
import os
import sqlite3
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path

CHANNELS = ("/oa", "/finance", "/message")


class Receiver(BaseHTTPRequestHandler):
    def reply(self, status, data):
        body = json.dumps(data).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def do_POST(self):
        if self.path not in CHANNELS:
            return self.reply(404, {})
        if self.headers.get("Authorization") != "Bearer " + self.server.token:
            return self.reply(401, {})
        try:
            size = int(self.headers.get("Content-Length", "0"))
            if not 0 < size <= 16384:
                raise ValueError()
            event = json.loads(self.rfile.read(size))
            key = event["eventId"]
            typ = event["eventType"]
            ref = event["referenceId"]
            data = event["data"]
            if key != self.headers.get("Idempotency-Key") or event["schemaVersion"] != 1:
                raise ValueError()
            if self.path == "/finance" and (typ != "EXPENSE_APPROVED" or data["currency"] != "CNY"
                                             or not isinstance(data["amount"], str)):
                raise ValueError()
            if self.path == "/message" and set(data) != {"employeeId"}:
                raise ValueError()
        except (ValueError, KeyError, TypeError):
            return self.reply(400, {})
        if self.server.reject == self.path:
            return self.reply(503, {})
        with sqlite3.connect(self.server.database) as db:
            inserted = db.execute("INSERT OR IGNORE INTO receipts VALUES (?,?,?,?,CURRENT_TIMESTAMP)",
                                  (key, self.path, ref, typ)).rowcount
            if not inserted and db.execute("SELECT channel,ref,kind FROM receipts WHERE id=?", (key,)).fetchone() != (self.path, ref, typ):
                return self.reply(409, {})
        # Simulate a lost acknowledgement after persistence.
        if inserted and self.server.fail_first:
            return self.reply(503, {})
        return self.reply(200, {"accepted": True, "eventId": key})


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=18770)
    parser.add_argument("--database", type=Path, default=Path("target/demo-receipts.sqlite"))
    parser.add_argument("--fail-first", action="store_true")
    parser.add_argument("--reject", choices=["oa", "finance", "message"])
    args = parser.parse_args()
    args.database.parent.mkdir(parents=True, exist_ok=True)
    with sqlite3.connect(args.database) as db:
        db.execute("CREATE TABLE IF NOT EXISTS receipts(id TEXT PRIMARY KEY, channel TEXT, ref TEXT, kind TEXT, received TEXT)")
    with ThreadingHTTPServer(("127.0.0.1", args.port), Receiver) as server:
        server.database = args.database
        server.fail_first = args.fail_first
        server.reject = "/" + (args.reject or "")
        server.token = os.environ.get("BRIDGE_DEMO_TOKEN", "local-demo-only")
        print(f"Local integration demo listening on 127.0.0.1:{args.port}", flush=True)
        server.serve_forever()


if __name__ == "__main__":
    main()
