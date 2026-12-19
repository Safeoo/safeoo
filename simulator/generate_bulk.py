"""처리량 측정용 1년치 대량 거래 CSV를 만든다 (F01-02, ⑫).

생산 1건을 한 묶음으로 만든다: 원재료 입고·투입 → 완제품 생산 → 물류센터 이동 → 납품·반품·폐기.
나간 수량이 들어온 수량을 넘지 않게 나누므로 모든 (사업장, LOT) 잔량은 0 이상이고,
모든 TRANSFER_OUT에는 같은 출고 번호의 TRANSFER_IN이 있다. 같은 seed면 파일이 바이트까지 같다.

거래 ID가 generate_transactions.py와 겹치므로 generate_master.py 전체 마스터만 든 빈 DB에 적재한다.

    python simulator/generate_bulk.py --rows 1000000 --out data/bulk/inbox
"""

import argparse
import csv
from datetime import date, datetime, timedelta
from decimal import ROUND_UP, Decimal
from hashlib import sha256
from io import StringIO
from itertools import accumulate
import json
from pathlib import Path
import random

from generate_master import CUSTOMERS, DCS, FACTORIES, generate as generate_master
from generate_transactions import DEBITS, HEADER, atomic_write

START = date(2025, 12, 1)
DAYS = 365
ROWS_PER_RUN = 49          # 생산 1건이 만드는 평균 행 수. 생산을 1년에 고르게 펴는 데만 쓴다
PERIOD_END = datetime.combine(START + timedelta(days=DAYS), datetime.min.time())
MILLI = Decimal("0.001")


class Generator:
    def __init__(self, seed):
        master = generate_master(seed)
        self.rng = random.Random(seed)
        self.items = {i["code"]: i for i in master["items"]}
        self.bom = {}
        for part in master["bom"]:
            self.bom.setdefault(part["product"], []).append((part["material"], Decimal(part["qty"])))
        # 상위 20% 품목이 생산의 70%를 차지한다(§8.1)
        self.products = sorted(self.bom)
        self.rng.shuffle(self.products)
        top = len(self.products) // 5
        weights = [0.7 / top] * top + [0.3 / (len(self.products) - top)] * (len(self.products) - top)
        self.cumulative = list(accumulate(weights))
        self.counters = {}
        self.by_site = {site: [] for site in FACTORIES + DCS}
        self.count = 0

    def next_no(self, *key):
        self.counters[key] = self.counters.get(key, 0) + 1
        return self.counters[key]

    def new_lot(self, item, day):
        return f"{item}-{day:%Y%m%d}-{self.next_no(item, day):02d}"

    def add(self, at, kind, site, item, lot, qty, party=("", ""), ref="", made=None):
        """ref에는 문자열이나, 반품이면 원 납품 행을 넣는다(거래 ID는 나중에 정해진다)."""
        master = self.items[item]
        expiry = made + timedelta(days=master["shelf_life_days"]) if made else ""
        row = [None, kind, at, site, master["type"], item, lot, qty, master["unit"], party[0], party[1], ref,
               made or "", expiry]
        self.by_site[site].append(row)
        self.count += 1
        return row

    def split(self, total, parts):
        """total을 parts개의 1 이상 정수로 나눈다."""
        cuts = sorted(self.rng.sample(range(1, total), parts - 1))
        return [b - a for a, b in zip([0] + cuts, cuts + [total])]

    def production_run(self, day):
        rng = self.rng
        factory = rng.choice(FACTORIES)
        product = rng.choices(self.products, cum_weights=self.cumulative)[0]
        output = rng.randrange(200, 1001, 10)
        run_no = f"PR-{factory}-{day:%Y%m%d}-{self.next_no('run', factory, day):03d}"
        start = datetime.combine(day, datetime.min.time()) + timedelta(hours=9, minutes=rng.randrange(180))

        for material, per_unit in self.bom[product]:
            whole = self.items[material]["unit"] == "EA"
            used = (per_unit * output).quantize(Decimal(1) if whole else MILLI, ROUND_UP)
            received = (used * rng.randint(100, 130) / 100).quantize(Decimal(1) if whole else MILLI, ROUND_UP)
            lot = self.new_lot(material, day)
            self.add(start - timedelta(hours=2), "MATERIAL_RECEIPT", factory, material, lot, received,
                     ("SUPPLIER", self.items[material]["supplier"]), made=day)
            self.add(start, "PRODUCTION_CONSUME", factory, material, lot, used, ref=run_no)

        lot = self.new_lot(product, day)
        self.add(start + timedelta(hours=2), "PRODUCTION_OUTPUT", factory, product, lot, output, ref=run_no, made=day)
        shipped = output * rng.randint(70, 100) // 100
        for center, qty in zip(rng.sample(DCS, 3), self.split(shipped, 3)):
            sent = start + timedelta(hours=3)
            arrived = sent + timedelta(hours=rng.randint(3, 8))
            shipment = f"SH-{factory}-{day:%Y%m%d}-{self.next_no('ship', factory, day):04d}"
            self.add(sent, "TRANSFER_OUT", factory, product, lot, qty, ("SITE", center), shipment)
            # 기간 밖에서 도착해도 짝이 되는 입고는 빠뜨리지 않는다
            self.add(arrived, "TRANSFER_IN", center, product, lot, qty, ("SITE", factory), shipment)
            self.sell(center, product, lot, qty, arrived)

    def sell(self, center, product, lot, qty, arrived):
        rng = self.rng
        sellable_days = min(60, self.items[product]["shelf_life_days"] - 1)
        for index, part in enumerate(self.split(qty, min(qty, rng.randint(8, 14)))):
            at = arrived + timedelta(minutes=rng.randint(30, sellable_days * 24 * 60))
            if at >= PERIOD_END or rng.random() < 0.1:
                continue                                        # 기간이 끝났거나 안 팔린 재고로 남는다
            if index == 0 and rng.random() < 0.1:
                self.add(at, "DISPOSAL", center, product, lot, part)
                continue
            customer = ("CUSTOMER", rng.choice(CUSTOMERS))
            delivery = self.add(at, "DELIVERY", center, product, lot, part, customer)
            returned_at = at + timedelta(days=1)
            if rng.random() < 0.03 and returned_at < PERIOD_END:
                self.add(returned_at, "RETURN", center, product, lot, rng.randint(1, part), customer, delivery)

    def run(self, target):
        runs = max(1, target // ROWS_PER_RUN)
        index = 0
        while self.count < target:
            self.production_run(START + timedelta(days=index * DAYS // runs % DAYS))
            index += 1


def finish(by_site):
    """사업장별로 시각 순으로 놓고 거래 ID를 매긴다. 같은 시각이면 만든 순서(입고가 먼저)를 지킨다."""
    for site, rows in by_site.items():
        rows.sort(key=lambda row: row[2])
        for number, row in enumerate(rows, start=1):
            row[0] = f"{site}-T{number:09d}"
    for rows in by_site.values():
        for row in rows:
            if isinstance(row[11], list):
                row[11] = row[11][0]
            row[2] = f"{row[2]:%Y-%m-%dT%H:%M:%S}+09:00"


def check(by_site):
    """F01-02 인수 조건: 순서대로 합산한 잔량은 늘 0 이상이고, 이동은 출고와 입고가 짝이 맞는다."""
    transfers = {}
    for site, rows in by_site.items():
        balances = {}
        for row in rows:
            kind, lot, qty = row[1], row[6], row[7]
            balances[lot] = balances.get(lot, 0) + (-qty if kind in DEBITS else qty)
            if balances[lot] < 0:
                raise ValueError(f"음수 재고: {site} {lot}")
            if kind in ("TRANSFER_OUT", "TRANSFER_IN"):
                transfers.setdefault(row[11], {})[kind] = (lot, qty)
    for shipment, pair in transfers.items():
        if len(pair) != 2 or pair["TRANSFER_OUT"] != pair["TRANSFER_IN"]:
            raise ValueError(f"짝이 맞지 않는 이동: {shipment}")


def write(by_site, inbox):
    for site, rows in by_site.items():
        if not rows:
            continue
        # 배치는 파일명의 시각 순으로 읽는다. 완제품 LOT을 만드는 공장 파일이 물류센터 파일보다 먼저다
        stamp = PERIOD_END + timedelta(hours=0 if site in FACTORIES else 1)
        name = f"{site}_{stamp:%Y%m%d%H%M%S}_000001.csv"
        folder = inbox / site
        folder.mkdir(parents=True, exist_ok=True)
        text = StringIO(newline="")
        writer = csv.writer(text, lineterminator="\n")
        writer.writerow(HEADER)
        writer.writerows(rows)
        data = text.getvalue().encode("utf-8")
        atomic_write(folder / name, data)
        done = {"file": name, "rows": len(rows), "sha256": sha256(data).hexdigest()}
        atomic_write(folder / name.replace(".csv", ".done"), json.dumps(done).encode("utf-8"))


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--rows", type=int, default=1_000_000, help="최소 행 수. 마지막 생산 묶음만큼 조금 넘는다")
    parser.add_argument("--seed", type=int, default=42, help="generate_master.py와 같은 값을 쓴다")
    parser.add_argument("--out", type=Path, default=Path("data/bulk/inbox"), help="inbox 폴더")
    args = parser.parse_args()
    if args.rows < 1:
        parser.error("--rows는 1 이상이어야 합니다")

    generator = Generator(args.seed)
    generator.run(args.rows)
    finish(generator.by_site)
    check(generator.by_site)
    write(generator.by_site, args.out)
    files = sum(1 for rows in generator.by_site.values() if rows)
    print(f"{args.out}: {generator.count:,}행, 파일 {files}개")


if __name__ == "__main__":
    main()
