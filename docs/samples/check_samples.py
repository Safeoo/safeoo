"""PROJECT_SPEC.md §7.1·§8.2 CSV 계약으로 docs/samples/ 아래 샘플을 검증한다.

사용법 (저장소 루트에서): python docs/samples/check_samples.py

- 표준 라이브러리만 쓴다.
- 품목 마스터는 ⑦ 마스터 데이터가 나오기 전까지 쓰는 임시 규칙이다(MASTER_* 상수).
- 정상 샘플(inbox/)은 오류 0건, 오류 샘플(invalid/)은 EXPECTED와 같은 오류가 나와야 통과한다.
- Writer 단계 판정(TXN_CONFLICT, NEGATIVE_STOCK, 기존 LOT 날짜)은 메모리 상태로 흉내 낸다.
"""
import csv
import hashlib
import io
import json
import re
import sys
from datetime import date, datetime
from decimal import Decimal, InvalidOperation
from pathlib import Path

ROOT = Path(__file__).resolve().parent

HEADER = ["txn_id", "txn_type", "occurred_at", "site_code", "item_type", "item_code", "lot_no",
          "qty", "unit", "counterparty_type", "counterparty_code", "ref_no", "mfg_date", "expiry_date"]
ALWAYS = HEADER[:9]

# txn_type: (발생 사업장 종류, item_type, counterparty_type, ref_no 종류, mfg/expiry 필수, 부호)
TYPES = {
    "MATERIAL_RECEIPT":   ({"F"},      "MATERIAL", "SUPPLIER", None,  True,  +1),
    "PRODUCTION_CONSUME": ({"F"},      "MATERIAL", None,       "PR",  False, -1),
    "PRODUCTION_OUTPUT":  ({"F"},      "PRODUCT",  None,       "PR",  True,  +1),
    "TRANSFER_OUT":       ({"F", "D"}, "PRODUCT",  "SITE",     "SH",  False, -1),
    "TRANSFER_IN":        ({"F", "D"}, "PRODUCT",  "SITE",     "SH",  False, +1),
    "DELIVERY":           ({"F", "D"}, "PRODUCT",  "CUSTOMER", None,  False, -1),
    "RETURN":             ({"D"},      "PRODUCT",  "CUSTOMER", "TXN", False, +1),
    "DISPOSAL":           ({"F", "D"}, None,       None,       None,  False, -1),
}

SITE_RE = r"(?:F0[1-5]|D(?:0[1-9]|1\d|20))"
RE = {
    "file": re.compile(rf"^({SITE_RE})_(\d{{14}})_(\d{{6}})\.csv$"),
    "site": re.compile(rf"^{SITE_RE}$"),
    "txn": re.compile(rf"^({SITE_RE})-T\d{{9}}$"),
    "item": re.compile(r"^([PM])(\d{4})$"),
    "lot": re.compile(r"^([PM]\d{4})-(\d{8})-\d{2}$"),
    "PR": re.compile(r"^PR-F0[1-5]-\d{8}-\d{3}$"),
    "SH": re.compile(rf"^SH-{SITE_RE}-\d{{8}}-\d{{4}}$"),
    "time": re.compile(r"^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}\+09:00$"),
    "customer": re.compile(r"^C(\d{4})$"),
    "supplier": re.compile(r"^S(\d{3})$"),
}


# --- 임시 마스터: P0001~P0400 완제품(EA), M0001~M0500 원재료(KG), M0501~M0600 원재료(EA) ---
def master_item(code):
    m = RE["item"].match(code)
    if not m:
        return None
    kind, n = m.group(1), int(m.group(2))
    if kind == "P" and 1 <= n <= 400:
        return ("PRODUCT", "EA")
    if kind == "M" and 1 <= n <= 600:
        return ("MATERIAL", "KG" if n <= 500 else "EA")
    return None


def known_party(cp_type, code):
    if cp_type == "SITE":
        return bool(RE["site"].match(code))
    if cp_type == "CUSTOMER":
        m = RE["customer"].match(code)
        return bool(m) and 1 <= int(m.group(1)) <= 500
    if cp_type == "SUPPLIER":
        m = RE["supplier"].match(code)
        return bool(m) and 1 <= int(m.group(1)) <= 80
    return False


def parse_date(v):
    try:
        return datetime.strptime(v, "%Y-%m-%d").date()
    except ValueError:
        return None


def check_row(r, file_site):
    """Processor 단계 판정. 오류 코드 하나 또는 None."""
    # 1. 기본 컬럼: 필수 → 형식 → 유형
    if any(not r[c] for c in ALWAYS):
        return "MISSING_FIELD"
    m_txn = RE["txn"].match(r["txn_id"])
    if not m_txn or not RE["time"].match(r["occurred_at"]):
        return "INVALID_FORMAT"
    try:
        datetime.fromisoformat(r["occurred_at"])
        qty = Decimal(r["qty"])
    except (ValueError, InvalidOperation):
        return "INVALID_FORMAT"
    unit = r["unit"].strip().upper()
    if r["item_type"] not in ("PRODUCT", "MATERIAL") or unit not in ("EA", "KG"):
        return "INVALID_FORMAT"
    if qty.as_tuple().exponent < -3:
        return "INVALID_FORMAT"
    if r["txn_type"] not in TYPES:
        return "UNSUPPORTED_TYPE"
    sites, target, cp_type, ref_kind, need_dates, _ = TYPES[r["txn_type"]]

    # 2. 사업장
    if r["site_code"] != file_site or m_txn.group(1) != file_site:
        return "SITE_MISMATCH"
    if file_site[0] not in sites:
        return "INVALID_SITE_FOR_TYPE"

    # 3. 코드·마스터
    master = master_item(r["item_code"])
    if master is None:
        return "UNKNOWN_CODE"
    if r["item_type"] != master[0] or (target and r["item_type"] != target):
        return "ITEM_TYPE_MISMATCH"
    m_lot = RE["lot"].match(r["lot_no"])
    if not m_lot or m_lot.group(1) != r["item_code"]:
        return "INVALID_FORMAT"

    # 4. 유형별 조건부 컬럼
    if cp_type:
        if not r["counterparty_type"] or not r["counterparty_code"]:
            return "MISSING_FIELD"
        if r["counterparty_type"] != cp_type:
            return "INVALID_FORMAT"
        if not known_party(cp_type, r["counterparty_code"]):
            return "UNKNOWN_CODE"
    elif r["counterparty_type"] or r["counterparty_code"]:
        return "INVALID_FORMAT"
    if ref_kind:
        if not r["ref_no"]:
            return "MISSING_FIELD"
        if not RE["txn" if ref_kind == "TXN" else ref_kind].match(r["ref_no"]):
            return "INVALID_FORMAT"
    elif r["ref_no"]:
        return "INVALID_FORMAT"
    if need_dates:
        if not r["mfg_date"] or not r["expiry_date"]:
            return "MISSING_FIELD"
        if not parse_date(r["mfg_date"]) or not parse_date(r["expiry_date"]):
            return "INVALID_FORMAT"
    elif r["mfg_date"] or r["expiry_date"]:
        return "INVALID_FORMAT"

    # 5. 수량·단위·날짜
    if qty <= 0 or (unit == "EA" and qty != qty.to_integral_value()):
        return "INVALID_QTY"
    if unit != master[1]:
        return "UNIT_MISMATCH"
    if need_dates:
        mfg, exp = parse_date(r["mfg_date"]), parse_date(r["expiry_date"])
        if exp < mfg or m_lot.group(2) != mfg.strftime("%Y%m%d"):
            return "LOT_DATE_MISMATCH"
    return None


class Ledger:
    """Writer 단계 흉내: 거래 멱등, LOT 날짜, 잔량."""

    def __init__(self):
        self.txns, self.lots, self.balance, self.shipments, self.productions = {}, {}, {}, {}, {}

    def apply(self, r):
        key = r["txn_id"]
        content = tuple(r[c] for c in HEADER)
        if key in self.txns:
            return None if self.txns[key] == content else "TXN_CONFLICT"   # 같은 내용이면 중복(dup_rows)
        lot_key = (r["item_code"], r["lot_no"])
        if r["mfg_date"] and lot_key in self.lots and self.lots[lot_key] != (r["mfg_date"], r["expiry_date"]):
            return "LOT_DATE_MISMATCH"
        sign = TYPES[r["txn_type"]][5]
        bal_key = (r["site_code"], lot_key)
        new = self.balance.get(bal_key, Decimal(0)) + sign * Decimal(r["qty"])
        if new < 0:
            return "NEGATIVE_STOCK"
        self.txns[key] = content
        self.balance[bal_key] = new
        if r["mfg_date"]:
            self.lots.setdefault(lot_key, (r["mfg_date"], r["expiry_date"]))
        if r["txn_type"] in ("TRANSFER_OUT", "TRANSFER_IN"):
            self.shipments.setdefault(r["ref_no"], {})[r["txn_type"]] = Decimal(r["qty"])
        if r["txn_type"].startswith("PRODUCTION_"):
            self.productions.setdefault(r["ref_no"], []).append((r["txn_type"], r["lot_no"]))
        return None


def check_file(csv_path, ledger):
    """(파일 오류 코드 또는 None, {줄 번호: 행 오류 코드}) 반환. 줄 번호는 헤더 = 1."""
    m = RE["file"].match(csv_path.name)
    if not m or m.group(1) != csv_path.parent.name:
        return "FILE_NAME_INVALID", {}
    done_path = csv_path.with_suffix(".done")
    if not done_path.exists():
        return "NO_DONE(처리 안 함)", {}
    raw = csv_path.read_bytes()
    done = json.loads(done_path.read_text(encoding="utf-8"))
    rows = list(csv.DictReader(io.StringIO(raw.decode("utf-8"), newline="")))
    with io.StringIO(raw.decode("utf-8"), newline="") as f:
        header = next(csv.reader(f))
    if header != HEADER:
        return "HEADER_INVALID", {}
    if done.get("rows") != len(rows):
        return "ROW_COUNT_MISMATCH", {}
    if done.get("sha256") != hashlib.sha256(raw).hexdigest():
        return "HASH_MISMATCH", {}
    errors = {}
    for line_no, r in enumerate(rows, start=2):
        code = check_row(r, m.group(1)) or ledger.apply(r)
        if code:
            errors[line_no] = code
    return None, errors


# invalid/ 샘플의 기대 결과 (README 표와 같다)
EXPECTED = {
    "F02_20261214110000_000001.csv": {
        2: "MISSING_FIELD", 3: "INVALID_FORMAT", 4: "UNSUPPORTED_TYPE", 5: "SITE_MISMATCH",
        6: "INVALID_SITE_FOR_TYPE", 7: "UNKNOWN_CODE", 8: "ITEM_TYPE_MISMATCH", 9: "MISSING_FIELD",
        10: "INVALID_FORMAT", 11: "INVALID_QTY", 12: "INVALID_QTY", 13: "UNIT_MISMATCH",
        14: "LOT_DATE_MISMATCH", 16: "NEGATIVE_STOCK", 17: "TXN_CONFLICT",
    },
}


def main():
    ok = True
    ledger = Ledger()
    for group in ("inbox", "invalid"):
        for csv_path in sorted((ROOT / group).glob("*/*.csv"), key=lambda p: p.name[4:]):
            file_err, errors = check_file(csv_path, ledger)
            expected = EXPECTED.get(csv_path.name, {})
            passed = file_err is None and errors == expected
            ok &= passed
            print(f"[{'PASS' if passed else 'FAIL'}] {group}/{csv_path.parent.name}/{csv_path.name}"
                  f"  file_error={file_err}  row_errors={len(errors)} (기대 {len(expected)})")
            for line_no in sorted(set(errors) | set(expected)):
                if errors.get(line_no) != expected.get(line_no):
                    print(f"    line {line_no}: 실제 {errors.get(line_no)} / 기대 {expected.get(line_no)}")

    print("\n불변식")
    negatives = [k for k, v in ledger.balance.items() if v < 0]
    print(f"  음수 잔량: {len(negatives)}건")
    for ship, legs in sorted(ledger.shipments.items()):
        status = "RECEIVED" if legs.get("TRANSFER_OUT") == legs.get("TRANSFER_IN") else "MISMATCH/IN_TRANSIT"
        print(f"  이동 {ship}: OUT={legs.get('TRANSFER_OUT')} IN={legs.get('TRANSFER_IN')} → {status}")
    for prod, legs in sorted(ledger.productions.items()):
        outs = [lot for t, lot in legs if t == "PRODUCTION_OUTPUT"]
        ins = [lot for t, lot in legs if t == "PRODUCTION_CONSUME"]
        print(f"  생산 {prod}: 완제품 LOT {outs} ← 원재료 LOT {ins}")
    print("  잔량:")
    for (site, (item, lot)), qty in sorted(ledger.balance.items()):
        print(f"    {site} {lot}: {qty}")
    ok &= not negatives
    print("\n결과:", "통과" if ok else "실패")
    sys.exit(0 if ok else 1)


if __name__ == "__main__":
    main()
