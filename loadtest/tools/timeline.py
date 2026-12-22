"""k6 CSV 결과를 시간 구간별 표로 바꾼다(LOADTEST_PLAN §6 저하 지점 찾기).

실행: python loadtest/tools/timeline.py data/loadtest/<결과>.csv.gz [--bucket 30]

VU 기반(ramping-vus) 측정용이다. 구간마다 VU 수, TPS(정상 처리), 평균·p95 지연(정상 응답), 오류율을 보여 주고
아래 중 하나가 처음 나타난 구간을 성능 저하 지점으로 표시한다.
  TPS 정체: VU는 이전 최고 TPS 구간보다 10% 이상 늘었는데 TPS는 그 최고값보다 5% 넘게 오르지 않음
  p95 > 1초 / 오류율 > 1%
처음 30초는 요청 수가 적어 흔들리므로 판정에서 뺀다.
시간 0은 setup()(로그인, LOT 수집)이 끝난 시각, 즉 VU 증가가 시작된 시각이다.
"""
import argparse
import csv
import gzip
import math
import sys
from collections import defaultdict

VU_GROWTH = 1.10    # VU가 이만큼 늘었는데
TPS_GROWTH = 1.05   # TPS가 이만큼도 안 오르면 정체


def open_any(path):
    return gzip.open(path, "rt", encoding="utf-8", newline="") if path.endswith(".gz") else open(path, encoding="utf-8", newline="")


def p95(values):
    if not values:
        return None
    s = sorted(values)
    return s[min(len(s) - 1, math.ceil(0.95 * len(s)) - 1)]


def main():
    sys.stdout.reconfigure(encoding="utf-8")
    ap = argparse.ArgumentParser()
    ap.add_argument("csv")
    ap.add_argument("--bucket", type=float, default=30)
    a = ap.parse_args()

    rows = []
    setup_end = None
    with open_any(a.csv) as f:
        for row in csv.DictReader(f):
            rows.append(row)
            if row.get("group") == "::setup":
                setup_end = float(row["timestamp"])

    t0 = setup_end
    dur = defaultdict(list)          # 정상 조회 응답 지연
    ok = defaultdict(int)            # 정상 조회 수
    total = defaultdict(int)         # 전체 조회 수
    failed = defaultdict(int)        # 실패 조회 수
    vus = defaultdict(float)

    for row in rows:
        if row.get("group") == "::setup":
            continue
        ts = float(row["timestamp"])
        if t0 is None:
            t0 = ts
        if ts < t0:
            continue
        b = int((ts - t0) // a.bucket)
        name = row["metric_name"]
        is_query = "kind=query" in (row.get("extra_tags") or "")
        if name == "http_req_duration" and is_query and row.get("expected_response") == "true":
            dur[b].append(float(row["metric_value"]))
        elif name == "http_reqs" and is_query:
            total[b] += 1
            if row.get("expected_response") == "true":
                ok[b] += 1
        elif name == "http_req_failed" and is_query:
            failed[b] += float(row["metric_value"])
        elif name == "vus":
            vus[b] = max(vus[b], float(row["metric_value"]))

    buckets = sorted(set(total) | set(vus))
    print("| 구간(초) | VU | TPS | 최고 TPS 대비 | 평균 ms | p95 ms | 오류율 |")
    print("|---|---|---|---|---|---|---|")
    first_bad = None
    best_tps, best_vu = 0.0, 0.0
    for b in buckets:
        start, end = b * a.bucket, (b + 1) * a.bucket
        tps = ok[b] / a.bucket
        avg = sum(dur[b]) / len(dur[b]) if dur[b] else None
        q95 = p95(dur[b])
        err = failed[b] / total[b] if total[b] else 0
        vu = vus[b]
        vs_best = tps / best_tps if best_tps > 0 else None
        reasons = []
        if start >= 30:
            if best_tps > 0 and vu >= best_vu * VU_GROWTH and tps < best_tps * TPS_GROWTH:
                reasons.append("TPS 정체")
            if q95 is not None and q95 > 1000:
                reasons.append("p95>1s")
            if err > 0.01:
                reasons.append("오류>1%")
        if tps > best_tps:
            best_tps, best_vu = tps, vu
        mark = ""
        if reasons and first_bad is None:
            first_bad = (start, vu, tps, reasons)
            mark = " ← 저하 시작"
        print(f"| {start:.0f}-{end:.0f} | {vu:.0f} | {tps:.1f} | {'' if vs_best is None else f'{vs_best:.0%}'} | "
              f"{'' if avg is None else f'{avg:.0f}'} | {'' if q95 is None else f'{q95:.0f}'} | {err:.1%} |{mark}")
    print()
    print(f"최고 TPS: {best_tps:.1f} (VU {best_vu:.0f})")
    if first_bad:
        start, vu, tps, reasons = first_bad
        print(f"성능 저하 지점: {start:.0f}초 구간, VU {vu:.0f}, TPS {tps:.1f} ({', '.join(reasons)})")
    else:
        print("성능 저하 지점: 측정 범위 안에서 없음 (MAX_VUS를 올려 다시 측정)")


if __name__ == "__main__":
    main()
