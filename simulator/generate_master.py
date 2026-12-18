"""마스터 데이터 생성기 (PROJECT_SPEC F01-01, 작업 ⑦)

사업장 25, 공급사 80, 납품처 500, 품목 1,000(완제품 400 + 원재료 600), BOM을 만들어
PostgreSQL seed SQL로 쓴다. 모든 이름·코드는 가상 데이터다(DEC-015).

같은 seed면 결과 파일이 바이트까지 같다(F01-01 인수 조건).

사용 (저장소 루트에서, 표준 라이브러리만 사용):
    python simulator/generate_master.py                  # data/generated/master_seed.sql (전체)
    python simulator/generate_master.py --profile test   # backend/src/test/resources/seed/master_test.sql
"""

import argparse
import csv
import random
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SAMPLES_DIR = ROOT / "docs" / "samples"
DEFAULT_OUT = {
    "full": ROOT / "data" / "generated" / "master_seed.sql",
    "test": ROOT / "backend" / "src" / "test" / "resources" / "seed" / "master_test.sql",
}

# --- 규모와 코드 범위 (PROJECT_SPEC §1.2, §8.2 식별자 형식) ---
FACTORIES = [f"F{n:02d}" for n in range(1, 6)]
DCS = [f"D{n:02d}" for n in range(1, 21)]
SUPPLIERS = [f"S{n:03d}" for n in range(1, 81)]
CUSTOMERS = [f"C{n:04d}" for n in range(1, 501)]
PRODUCTS = [f"P{n:04d}" for n in range(1, 401)]
MATERIALS_KG = [f"M{n:04d}" for n in range(1, 501)]     # 원재료(원료): KG
MATERIALS_EA = [f"M{n:04d}" for n in range(501, 601)]   # 원재료(포장재): EA

EXPECTED_INTERVAL_MIN = 60  # DDL 기본값. 사업장 파일 지연 판정 기준(분)

# --- docs/samples와 맞추는 고정값 ---
# 샘플 CSV의 공급사, 제조일~소비기한 간격, 생산 투입량과 어긋나지 않게 한다.
PINNED_MATERIALS = {
    "M0412": {"supplier": "S017", "shelf_life_days": 180},  # 2026-11-20 → 2027-05-19
    "M0101": {"supplier": "S003", "shelf_life_days": 90},   # 2026-12-01 → 2027-03-01
}
PINNED_PRODUCTS = {
    "P0123": {"shelf_life_days": 180},                      # 2026-12-14 → 2027-06-12
}
PINNED_BOM = {
    "P0123": {"M0412": "0.5000", "M0101": "0.2000"},        # 500 EA 생산에 250 KG, 100 KG 투입
}

REGIONS = ["서울", "부산", "대구", "인천", "광주", "대전", "울산", "세종", "경기",
           "강원", "충북", "충남", "전북", "전남", "경북", "경남", "제주"]
CUSTOMER_TYPES = ["마트", "편의점", "급식", "식자재마트", "온라인몰", "외식"]

# 완제품: 분류 → (제품 이름 후보, 용량 후보)
PRODUCT_CATEGORIES = {
    "장류": (["고추장", "된장", "쌈장", "청국장", "초고추장"], ["500g", "1kg", "3kg"]),
    "소스류": (["불고기양념", "돈까스소스", "굴소스", "스테이크소스", "데리야끼소스"], ["300g", "500g", "2kg"]),
    "유지류": (["참기름", "들기름", "카놀라유", "포도씨유", "고추기름"], ["300ml", "500ml", "1.8L"]),
    "면류": (["칼국수면", "냉면", "우동면", "소면", "쫄면"], ["400g", "1kg", "2kg"]),
    "과자류": (["쌀과자", "보리과자", "김부각", "고구마칩", "누룽지칩"], ["60g", "120g", "300g"]),
    "음료류": (["보리차", "옥수수차", "매실음료", "식혜", "수정과"], ["340ml", "500ml", "1.5L"]),
    "즉석식품류": (["즉석밥", "즉석죽", "즉석국", "볶음밥", "덮밥소스"], ["210g", "300g", "3입"]),
    "김치류": (["배추김치", "깍두기", "총각김치", "열무김치", "백김치"], ["500g", "1kg", "5kg"]),
}
PRODUCT_VARIANTS = ["", "순한맛", "매운맛", "저염", "프리미엄", "골드", "실속", "오리지널"]

# 원재료(원료, KG): 분류 → 원료 이름 후보
MATERIAL_CATEGORIES = {
    "곡류": ["밀가루(중력분)", "밀가루(강력분)", "쌀가루", "보리", "옥수수전분", "찹쌀"],
    "두류": ["대두", "탈지대두", "검정콩", "녹두", "팥"],
    "양념류": ["고춧가루", "마늘", "생강", "양파분말", "후추", "정제염", "천일염"],
    "당류": ["설탕", "물엿", "올리고당", "조청", "과당"],
    "유지원료": ["참깨", "들깨", "대두유", "카놀라유(원료)", "옥수수유"],
    "채소류": ["배추", "무", "대파", "부추", "고구마"],
    "수산물": ["멸치", "다시마", "김", "새우분말", "굴농축액"],
    "첨가물": ["효모추출물", "구연산", "젖산", "덱스트린", "변성전분"],
}
MATERIAL_ORIGINS = ["국산", "중국산", "미국산", "호주산", "베트남산", "캐나다산"]
MATERIAL_GRADES = ["A등급", "B등급", "특급", "상급", "일반"]

# 원재료(포장재, EA): 이름 후보
PACKAGING = ["PET병", "유리병", "파우치", "용기", "뚜껑", "라벨", "박스", "트레이", "캔", "비닐봉투"]
PACKAGING_SIZES = ["소", "중", "대", "300ml", "500ml", "1L", "1kg", "3kg"]


def ean13(rng):
    """GS1 '20' 접두(매장 내부용 번호대)로 바코드를 만든다. 실제 유통 상품 바코드와 겹치지 않는다."""
    body = "20" + "".join(str(rng.randrange(10)) for _ in range(10))
    total = sum(int(d) * (3 if i % 2 else 1) for i, d in enumerate(body))
    return body + str((10 - total % 10) % 10)


def unique_name(rng, used, make):
    """이름이 겹치지 않게 만든다. 여러 번 겹치면 번호를 붙인다."""
    for _ in range(20):
        name = make()
        if name not in used:
            used.add(name)
            return name
    n = 2
    while f"{name} {n}" in used:
        n += 1
    used.add(f"{name} {n}")
    return f"{name} {n}"


def generate(seed):
    rng = random.Random(seed)

    sites = []
    for i, code in enumerate(FACTORIES, 1):
        sites.append({"code": code, "type": "FACTORY", "name": f"제{i}공장 (가상)"})
    for i, code in enumerate(DCS, 1):
        sites.append({"code": code, "type": "DC", "name": f"제{i}물류센터 (가상)"})

    suppliers = [{"code": c, "name": f"가상공급사 {c}"} for c in SUPPLIERS]

    customers = []
    for c in CUSTOMERS:
        region = rng.choice(REGIONS)
        customers.append({"code": c, "region": region,
                          "name": f"{region} {rng.choice(CUSTOMER_TYPES)} {c} (가상)"})

    items = []
    used_names = set()

    for code in MATERIALS_KG:
        category = rng.choice(sorted(MATERIAL_CATEGORIES))
        base = rng.choice(MATERIAL_CATEGORIES[category])
        name = unique_name(rng, used_names, lambda: f"{base} {rng.choice(MATERIAL_ORIGINS)} {rng.choice(MATERIAL_GRADES)}")
        pinned = PINNED_MATERIALS.get(code, {})
        items.append({
            "code": code, "type": "MATERIAL", "name": name, "unit": "KG", "category": category,
            "barcode": None, "report_no": None,
            "supplier": pinned.get("supplier", rng.choice(SUPPLIERS)),
            "shelf_life_days": pinned.get("shelf_life_days", rng.randint(30, 365)),
        })

    for code in MATERIALS_EA:
        name = unique_name(rng, used_names, lambda: f"{rng.choice(PACKAGING)} {rng.choice(PACKAGING_SIZES)}")
        items.append({
            "code": code, "type": "MATERIAL", "name": name, "unit": "EA", "category": "포장재",
            "barcode": None, "report_no": None,
            "supplier": rng.choice(SUPPLIERS),
            "shelf_life_days": rng.randint(180, 365),
        })

    for code in PRODUCTS:
        category = rng.choice(sorted(PRODUCT_CATEGORIES))
        names, sizes = PRODUCT_CATEGORIES[category]
        base = rng.choice(names)

        def make():
            variant = rng.choice(PRODUCT_VARIANTS)
            return " ".join(p for p in [base, variant, rng.choice(sizes)] if p)

        pinned = PINNED_PRODUCTS.get(code, {})
        items.append({
            "code": code, "type": "PRODUCT", "name": unique_name(rng, used_names, make), "unit": "EA",
            "category": category, "barcode": ean13(rng),
            # 실제 품목보고번호는 숫자뿐이라 'V' 접두로 겹치지 않게 한다
            "report_no": "V" + "".join(str(rng.randrange(10)) for _ in range(13)),
            "supplier": None,
            "shelf_life_days": pinned.get("shelf_life_days", rng.randint(7, 540)),
        })

    bom = []
    for code in PRODUCTS:
        if code in PINNED_BOM:
            parts = dict(PINNED_BOM[code])
        else:
            parts = {}
            for m in rng.sample(MATERIALS_KG, rng.randint(2, 5)):
                parts[m] = f"{rng.uniform(0.005, 0.5):.4f}"
        for m in rng.sample(MATERIALS_EA, rng.randint(1, 2)):
            parts[m] = "1.0000"
        for m in sorted(parts):
            bom.append({"product": code, "material": m, "qty": parts[m]})

    return {"sites": sites, "suppliers": suppliers, "customers": customers, "items": items, "bom": bom}


def sample_codes():
    """docs/samples CSV가 쓰는 품목·공급사·납품처 코드 (테스트용 마스터 범위)."""
    codes = {"item": set(), "SUPPLIER": set(), "CUSTOMER": set()}
    for path in sorted(SAMPLES_DIR.rglob("*.csv")):
        with path.open(encoding="utf-8", newline="") as f:
            for row in csv.DictReader(f):
                codes["item"].add(row["item_code"])
                if row["counterparty_type"] in ("SUPPLIER", "CUSTOMER"):
                    codes[row["counterparty_type"]].add(row["counterparty_code"])
    return codes


def subset_for_tests(master):
    """샘플이 쓰는 코드만 남긴다. 사업장은 전부, BOM 원재료와 그 공급사도 포함한다.
    샘플에 있어도 마스터에 없는 코드(오류 샘플의 M9999 등)는 들어가지 않는다."""
    codes = sample_codes()
    bom = [b for b in master["bom"] if b["product"] in codes["item"]]
    item_codes = codes["item"] | {b["material"] for b in bom}
    items = [i for i in master["items"] if i["code"] in item_codes]
    supplier_codes = codes["SUPPLIER"] | {i["supplier"] for i in items if i["supplier"]}
    return {
        "sites": master["sites"],
        "suppliers": [s for s in master["suppliers"] if s["code"] in supplier_codes],
        "customers": [c for c in master["customers"] if c["code"] in codes["CUSTOMER"]],
        "items": items,
        "bom": bom,
    }


def lit(v):
    if v is None:
        return "NULL"
    if isinstance(v, bool):
        return "TRUE" if v else "FALSE"
    if isinstance(v, int):
        return str(v)
    return "'" + str(v).replace("'", "''") + "'"


def values(rows):
    return ",\n".join("  (" + ", ".join(lit(v) for v in row) + ")" for row in rows)


def to_sql(master, seed, profile):
    out = [
        f"-- 마스터 seed (PROJECT_SPEC F01-01). 생성: simulator/generate_master.py --seed {seed} --profile {profile}",
        "-- 손으로 고치지 않는다. 생성기를 고쳐 다시 만든다. 모든 이름·코드는 가상 데이터다(DEC-015).",
        "-- 빈 마스터 테이블에 넣는다. 컬럼은 PROJECT_SPEC §8.3 DDL 기준.",
        f"-- 건수: 사업장 {len(master['sites'])}, 공급사 {len(master['suppliers'])}, "
        f"납품처 {len(master['customers'])}, 품목 {len(master['items'])}, BOM {len(master['bom'])}",
        "BEGIN;",
        "",
        "INSERT INTO site (site_code, site_type, name, expected_interval_min) VALUES",
        values([(s["code"], s["type"], s["name"], EXPECTED_INTERVAL_MIN) for s in master["sites"]]) + ";",
        "",
        "INSERT INTO supplier (supplier_code, name, is_virtual) VALUES",
        values([(s["code"], s["name"], True) for s in master["suppliers"]]) + ";",
        "",
        "INSERT INTO customer (customer_code, name, region) VALUES",
        values([(c["code"], c["name"], c["region"]) for c in master["customers"]]) + ";",
        "",
        "-- supplier_id는 공급사 코드로 찾는다",
        "INSERT INTO item (item_code, item_type, name, unit, barcode, report_no, category, supplier_id, shelf_life_days, is_recall_linked)",
        "SELECT v.item_code, v.item_type, v.name, v.unit, v.barcode, v.report_no, v.category, s.supplier_id, v.shelf_life_days, FALSE",
        "FROM (VALUES",
        values([(i["code"], i["type"], i["name"], i["unit"], i["barcode"], i["report_no"], i["category"],
                 i["supplier"], i["shelf_life_days"]) for i in master["items"]]),
        ") AS v (item_code, item_type, name, unit, barcode, report_no, category, supplier_code, shelf_life_days)",
        "LEFT JOIN supplier s ON s.supplier_code = v.supplier_code",
        "ORDER BY v.item_code;",
        "",
        "-- product_id·material_id는 품목 코드로 찾는다",
        "INSERT INTO bom (product_id, material_id, qty_per_unit)",
        "SELECT p.item_id, m.item_id, v.qty_per_unit::numeric",
        "FROM (VALUES",
        values([(b["product"], b["material"], b["qty"]) for b in master["bom"]]),
        ") AS v (product_code, material_code, qty_per_unit)",
        "JOIN item p ON p.item_code = v.product_code",
        "JOIN item m ON m.item_code = v.material_code",
        "ORDER BY v.product_code, v.material_code;",
        "",
        "COMMIT;",
        "",
    ]
    return "\n".join(out)


def main():
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--seed", type=int, default=42)
    parser.add_argument("--profile", choices=["full", "test"], default="full",
                        help="full: 전체 마스터, test: docs/samples가 쓰는 코드만")
    parser.add_argument("--out", type=Path, help="출력 파일 (기본: profile별 위치)")
    args = parser.parse_args()

    master = generate(args.seed)
    if args.profile == "test":
        master = subset_for_tests(master)
    out = args.out or DEFAULT_OUT[args.profile]
    out.parent.mkdir(parents=True, exist_ok=True)
    out.write_bytes(to_sql(master, args.seed, args.profile).encode("utf-8"))
    print(f"{out.relative_to(ROOT) if out.is_relative_to(ROOT) else out}: "
          f"사업장 {len(master['sites'])}, 공급사 {len(master['suppliers'])}, 납품처 {len(master['customers'])}, "
          f"품목 {len(master['items'])}, BOM {len(master['bom'])}")


if __name__ == "__main__":
    main()
