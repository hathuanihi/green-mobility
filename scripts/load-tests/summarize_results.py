"""
Summarizes Apache JMeter JTL CSV output against Green Mobility Thesis SLAs:
- HTTP Error Rate < 0.1%
- Avg Matching / Estimate Latency < 30,000 ms (target p95 < 1,500 ms)
- GPS / Health Latency < 5,000 ms

Usage: python scripts/load-tests/summarize_results.py results.jtl
"""
import csv
import sys


def main(jtl_path: str):
    total = 0
    errors = 0
    latencies = []

    with open(jtl_path, newline="", encoding="utf-8") as fh:
        reader = csv.DictReader(fh)
        for row in reader:
            total += 1
            if row.get("success", "true").lower() != "true":
                errors += 1
            latencies.append(int(row.get("elapsed", 0)))

    if total == 0:
        print("No samples found in JTL file.")
        sys.exit(1)

    latencies.sort()
    err_rate = (errors / total) * 100.0
    avg_ms = sum(latencies) / total
    p95_ms = latencies[int(total * 0.95) - 1]
    p99_ms = latencies[int(total * 0.99) - 1]

    print(f"Total requests : {total}")
    print(f"Error rate     : {err_rate:.3f}% (SLA < 0.1%)")
    print(f"Avg latency    : {avg_ms:.1f} ms")
    print(f"P95 latency    : {p95_ms} ms (GPS SLA < 5000 ms)")
    print(f"P99 latency    : {p99_ms} ms (Matching SLA < 30000 ms)")

    passed = err_rate < 0.1 and p95_ms < 5000 and p99_ms < 30000
    print("SLA RESULT     :", "PASS" if passed else "FAIL")
    sys.exit(0 if passed else 1)


if __name__ == "__main__":
    if len(sys.argv) != 2:
        print("Usage: python summarize_results.py <results.jtl>")
        sys.exit(2)
    main(sys.argv[1])
