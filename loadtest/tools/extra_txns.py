"""배치 실행 중 조회(P5) 측정용 추가 거래 CSV를 만든다.

이미 적재한 1년치 CSV(generate_bulk.py 출력)에서 수량이 늘기만 하고 짝 거래가 필요 없는
MATERIAL_RECEIPT·RETURN만 골라, 거래 ID 앞자리를 바꾼 사본을 만든다.
- 거래 ID 형식(`{사업장}-T` + 9자리)은 그대로 두고 앞의 0을 접두어로 바꾼다. 기존 ID와 겹치지 않아 실제 INSERT·잔량 UPSERT가 일어난다
- 수량이 늘기만 해서 음수 재고가 생기지 않고, 정합성 SQL(거래 합계 = 잔량)이 그대로 맞는다
- 파일 이름 seq는 기존 파일(000001) 다음부터, 완료 표시 .done은 생성기와 같은 형식(행 수, sha256)

    python loadtest/tools/extra_txns.py data/load/staging data/load/extra-p5 --prefixes 5,6,7,8 --first-seq 2
    DATA_DIR=data/load/extra-p5 bash infra/scripts/load-data.sh start   # 측정 후 finish

이미 쓴 접두어·seq는 다시 쓰지 않는다(같은 ID는 중복으로 건너뛰고, 같은 파일 이름은 거부된다).
"""
import argparse
import csv
import io
import json
from hashlib import sha256
from pathlib import Path

KEEP = {"MATERIAL_RECEIPT", "RETURN"}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("src", type=Path, help="generate_bulk.py 출력 폴더(<사업장>/<파일>.csv)")
    ap.add_argument("out", type=Path)
    ap.add_argument("--prefixes", required=True, help="사본마다 거래 ID 앞자리에 넣을 숫자. 예: 5,6,7,8 또는 90,91")
    ap.add_argument("--first-seq", type=int, required=True, help="첫 사본의 파일 seq. 이후 사본은 1씩 늘린다")
    ap.add_argument("--date", default="20261223", help="파일 이름의 날짜. 시각은 seq를 시(hour)로 쓴다")
    a = ap.parse_args()
    prefixes = a.prefixes.split(",")
    total = 0
    for site_dir in sorted(p for p in a.src.iterdir() if p.is_dir()):
        rows, header = [], None
        for f in sorted(site_dir.glob("*.csv")):
            with f.open(encoding="utf-8", newline="") as fh:
                reader = csv.reader(fh)
                h = next(reader)
                header = header or h
                rows += [row for row in reader if row[1] in KEEP]
        for i, prefix in enumerate(prefixes):
            seq = a.first_seq + i
            buf = io.StringIO(newline="")
            w = csv.writer(buf, lineterminator="\n")
            w.writerow(header)
            for row in rows:
                site, num = row[0].split("-T")
                if len(num) != 9 or not num.startswith("0" * len(prefix)):
                    raise SystemExit(f"접두어 {prefix}를 넣을 자리가 없음: {row[0]}")
                w.writerow([f"{site}-T{prefix}{num[len(prefix):]}"] + row[1:])
            data = buf.getvalue().encode("utf-8")
            name = f"{site_dir.name}_{a.date}{seq % 24:02d}0000_{seq:06d}.csv"
            d = a.out / site_dir.name
            d.mkdir(parents=True, exist_ok=True)
            (d / name).write_bytes(data)
            done = {"file": name, "rows": len(rows), "sha256": sha256(data).hexdigest()}
            (d / name.replace(".csv", ".done")).write_text(json.dumps(done), encoding="utf-8")
            total += len(rows)
    print(f"행 {total:,}개, 사본 {len(prefixes)}벌")


if __name__ == "__main__":
    main()
