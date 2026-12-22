"""Exercise the local demo using only Python's standard library."""
import argparse
import json
import sqlite3
import time
from urllib.request import Request, build_opener, ProxyHandler

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=8123)
parser.add_argument("--database", default="target/demo-receipts.sqlite")
args = parser.parse_args()
api = f"http://127.0.0.1:{args.port}/api/"
client = build_opener(ProxyHandler({}))


def call(path, token=None, body=None):
    req = Request(api + path, data=None if body is None else json.dumps(body).encode(),
                  headers={"Content-Type": "application/json"})
    if token:
        req.add_header("Authorization", "Bearer " + token)
    with client.open(req, timeout=10) as response:
        return json.load(response)


def login(user):
    return call("auth/login", body={"username": user, "password": "123456"})["token"]


admin = login("admin")
if not call("admin/deliveries", admin).get("sandbox") and not call("enterprise/health").get("demo"):
    raise SystemExit("Only run this check in a disposable demo database.")
assert set(call("admin/deliveries", admin)["enabled"]) == {"OA", "FINANCE", "MESSAGE"}
employee = login("zhangsan")
reviewers = [login(user) for user in ["demo_manager", "demo_director", "demo_finance"]]
row = call("workflow/reimbursement", employee, dict(type="TRAVEL", amount=2500, description="Bridge demo"))["application"]
ref = row["applicationId"]


def deliveries():
    return [item for item in call("admin/deliveries", admin)["items"] if item["reference_id"] == ref]


for index, reviewer in enumerate(reviewers):
    assert all(item["channel"] != "FINANCE" for item in deliveries())
    row = call(f"workflow/reimbursement/{ref}/review", reviewer,
               {"decision": "APPROVED", "comment": "demo"})["application"]
    assert row["status"] == ("APPROVED" if index == 2 else "PENDING")
    print(ref, index + 1, row["status"], flush=True)

deadline = time.monotonic() + 90
while time.monotonic() < deadline:
    events = deliveries()
    if len(events) == 9 and all(it["state"] == "DELIVERED" for it in events):
        break
    time.sleep(1)
else:
    raise SystemExit("Delivery timeout. Check /admin/deliveries and receiver logs.")
with sqlite3.connect(f"file:{args.database}?mode=ro", uri=True) as db:
    counts = dict(db.execute("SELECT channel,count(*) FROM receipts WHERE ref=? GROUP BY channel", (ref,)))
assert counts == {"/oa": 4, "/message": 4, "/finance": 1}, counts
print("Unique receipts:", counts, "HTTP attempts:", sum(it["attempts"] for it in events))
