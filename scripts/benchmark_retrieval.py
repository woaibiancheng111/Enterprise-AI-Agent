"""Read-only local retrieval evaluation. No document text, tokens or queries are printed."""
import argparse
import concurrent.futures
import http.client
import json
import math
import os
import threading
import time
from urllib.parse import urlencode

parser = argparse.ArgumentParser()
parser.add_argument("--port", type=int, default=8123)
parser.add_argument("--cases", required=True, help="UTF-8 JSON array of [query, filename, optional evidence]")
parser.add_argument("--rounds", type=int, default=10)
parser.add_argument("--workers", type=int, default=4)
args = parser.parse_args()
with open(args.cases, encoding="utf-8-sig") as stream:
    cases = json.load(stream)
if not cases or not 1 <= args.workers <= 16 or not 1 <= args.rounds <= 100:
    raise SystemExit("Use nonempty cases, 1-16 workers and 1-100 rounds")
local = threading.local()
headers = {"Authorization": "Bearer " + os.environ["RAG_BENCH_TOKEN"]}


def query(case):
    if not hasattr(local, "connection"):
        local.connection = http.client.HTTPConnection("127.0.0.1", args.port, timeout=15)
    path = "/api/rag/search?" + urlencode({"query":case[0], "topK":3})
    start = time.perf_counter()
    local.connection.request("GET", path, headers=headers)
    response = local.connection.getresponse()
    body = response.read()
    elapsed = (time.perf_counter() - start) * 1000
    if response.status != 200:
        raise RuntimeError(f"HTTP {response.status}")
    hits = json.loads(body)["results"]
    rank = next((i for i,h in enumerate(hits,1) if h["sourceFile"] == case[1]
                 and (len(case) == 2 or case[2] in h["content"])),0)
    return elapsed,rank


ranks = [query(case)[1] for case in cases]
with concurrent.futures.ThreadPoolExecutor(args.workers) as pool:
    start = time.perf_counter()
    measurements = list(pool.map(query, cases * args.rounds))
    duration = time.perf_counter() - start
latencies = sorted(t for t,_ in measurements)
print(json.dumps(dict(cases=len(cases), hit1=ranks.count(1), hit3=sum(bool(r) for r in ranks),
                      misses=[i for i,r in enumerate(ranks,1) if not r], workers=args.workers,
                      requests=len(latencies), requests_per_second=round(len(latencies)/duration,1),
                      latency_ms={f"p{p}":round(latencies[math.ceil(len(latencies)*p/100)-1],2)
                                  for p in (50,95,99)}), indent=2))
