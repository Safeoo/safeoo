"""k6 CSV 결과를 시간 구간별 표로 바꾼다(LOADTEST_PLAN §6 저하 지점 찾기).

실행: python loadtest/tools/timeline.py data/loadtest/<결과>.csv.gz --max-rate 100 [--ramp 600 --hold 120 --bucket 30]

구간마다 목표 요청률, TPS(정상 처리), 평균·p95 지연(정상 응답), 오류율, dropped_iterations, VU 수를 보여 주고
아래 중 하나가 처음 나타난 구간을 성능 저하 지점으로 표시한다.
  TPS < 목표의 95% / dropped_iterations 발생 / p95 > 1초 / 오류율 > 1%
처음 30초는 요청 수가 적어 비율이 흔들리므로 판정에서 뺀다.
"""
import argparse
import sys
import csv
import gzip
import math
from collections import defaultdict


def open_any(path):
    return gzip.open(path, "rt", encoding="utf-8", newline="") if path.endswith(".gz") else open(path, encoding="utf-8", newline="")


def p95(values):
    if not values:
        return None
    s = sorted(values)
    return s[min(len(s) - 1, math.ceil(0.95 * len(s)) - 1)]


def target_rate(t, max_rate, ramp, hold):
    if t <= ramp:
        return max_rate * t / ramp
    return max_rate


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("csv")
    ap.add_argument("--max-rate", type=float, required=True)
    ap.add_argument("--ramp", type=float, default=600)
    ap.add_argument("--hold", type=float, default=120)
    ap.add_argument("--bucket", type=float, default=30)
    a = ap.parse_args()

    t0 = None
    dur = defaultdict(list)          # 정상 조회 응답 지연
    ok = defaultdict(int)            # 정상 조회 수
    total = defaultdict(int)         # 전체 조회 수
    failed = defaultdict(int)        # 실패 조회 수
    dropped = defaultdict(float)
    vus = defaultdict(float)

    with open_any(a.csv) as f:
        for row in csv.DictReader(f):
            ts = float(row["timestamp"])
            if t0 is None:
                t0 = ts
            b = int((ts - t0) // a.bucket)
            name = row["metric_name"]
            extra = row.get("extra_tags") or ""
            is_query = "kind=query" in extra
            if name == "http_req_duration" and is_query and row.get("expected_response") == "true":
                dur[b].append(float(row["metric_value"]))
            elif name == "http_reqs" and is_query:
                total[b] += 1
                if row.get("expected_response") == "true":
                    ok[b] += 1
            elif name == "http_req_failed" and is_query:
                failed[b] += float(row["metric_value"])
            elif name == "dropped_iterations":
                dropped[b] += float(row["metric_value"])
            elif name == "vus":
                vus[b] = max(vus[b], float(row["metric_value"]))

    buckets = sorted(set(total) | set(dropped))
    print("| 구간(초) | 목표 req/s | TPS | TPS/목표 | 평균 ms | p95 ms | 오류율 | dropped | VU |")
    print("|---|---|---|---|---|---|---|---|---|")
    first_bad = None
    for b in buckets:
        start, end = b * a.bucket, (b + 1) * a.bucket
        target = target_rate((start + end) / 2, a.max_rate, a.ramp, a.hold)
        tps = ok[b] / a.bucket
        avg = sum(dur[b]) / len(dur[b]) if dur[b] else None
        q95 = p95(dur[b])
        err = failed[b] / total[b] if total[b] else 0
        ratio = tps / target if target > 0 else None
        reasons = []
        if start >= 30:
            if ratio is not None and ratio < 0.95:
                reasons.append("TPS<95%")
            if dropped[b] > 0:
                reasons.append("dropped")
            if q95 is not None and q95 > 1000:
                reasons.append("p95>1s")
            if err > 0.01:
                reasons.append("오류>1%")
        mark = ""
        if reasons and first_bad is None:
            first_bad = (start, target, reasons)
            mark = " ← 저하 시작"
        print(f"| {start:.0f}-{end:.0f} | {target:.1f} | {tps:.1f} | {'' if ratio is None else f'{ratio:.0%}'} | "
              f"{'' if avg is None else f'{avg:.0f}'} | {'' if q95 is None else f'{q95:.0f}'} | {err:.1%} | "
              f"{dropped[b]:.0f} | {vus[b]:.0f} |{mark}")
    print()
    if first_bad:
        start, target, reasons = first_bad
        print(f"성능 저하 지점: {start:.0f}초 구간, 목표 약 {target:.0f} req/s ({', '.join(reasons)})")
    else:
        print("성능 저하 지점: 측정 범위 안에서 없음 (최대 요청률을 올려 다시 측정)")


if __name__ == "__main__":
    main()
