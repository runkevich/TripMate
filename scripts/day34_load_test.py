#!/usr/bin/env python3
"""Small dependency-free Day 34 load test for cache, limits and graceful fallback."""

import json
import os
import statistics
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from urllib.error import HTTPError, URLError
from urllib.request import Request, urlopen

BASE = os.environ.get("TRIPMATE_BASE_URL", "http://127.0.0.1:8080").rstrip("/")
COUNT = int(os.environ.get("DAY34_REQUESTS", "24"))
WORKERS = int(os.environ.get("DAY34_WORKERS", "8"))


def call(path, method="GET", payload=None):
    body = None if payload is None else json.dumps(payload).encode()
    request = Request(f"{BASE}{path}", data=body, method=method, headers={"Content-Type": "application/json"})
    started = time.perf_counter()
    try:
        with urlopen(request, timeout=45) as response:
            data = json.loads(response.read().decode())
            return response.status, data, (time.perf_counter() - started) * 1000
    except (HTTPError, URLError) as error:
        return getattr(error, "code", 599), {"error": str(error)}, (time.perf_counter() - started) * 1000


def main():
    status, trip, _ = call("/api/tripmate/trips", "POST", {
        "destination": "Прага", "startDate": "2027-05-14", "endDate": "2027-05-17",
        "travelers": 2, "budget": 600, "interests": ["архитектура", "музеи"],
    })
    if status >= 300:
        raise SystemExit(f"Не удалось создать поездку: {status} {trip}")
    trip_id = trip["id"]
    before_status, before, _ = call("/api/tripmate/monitoring/summary?hours=24")

    def request_one(_):
        return call(f"/api/tripmate/trips/{trip_id}/assistant", "POST", {"message": "Посчитай бюджет поездки"})

    results = []
    with ThreadPoolExecutor(max_workers=WORKERS) as pool:
        futures = [pool.submit(request_one, index) for index in range(COUNT)]
        for future in as_completed(futures):
            results.append(future.result())

    _, after, _ = call("/api/tripmate/monitoring/summary?hours=24")
    latencies = sorted(item[2] for item in results)
    success = sum(1 for item in results if item[0] < 300)
    print(json.dumps({
        "baseUrl": BASE, "tripId": trip_id, "requests": COUNT, "workers": WORKERS,
        "httpSuccess": success, "httpErrors": COUNT - success,
        "latencyMs": {"avg": round(statistics.mean(latencies), 2), "p95": round(latencies[max(0, int(len(latencies) * .95) - 1)], 2) if latencies else 0},
        "metricsBefore": before if before_status < 300 else {"error": before},
        "metricsAfter": after,
        "cacheHitsAdded": after.get("cacheHits", 0) - before.get("cacheHits", 0),
        "limitedAdded": after.get("limitedRequests", 0) - before.get("limitedRequests", 0),
    }, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    main()

