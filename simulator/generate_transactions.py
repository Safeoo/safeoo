"""Generate contract-compliant daily CSVs for the fixed F01 → D01 scenario."""

import argparse
import csv
from contextlib import ExitStack, contextmanager
from datetime import date, timedelta
from decimal import Decimal
from hashlib import sha256
from io import StringIO
import json
import os
from pathlib import Path
from tempfile import NamedTemporaryFile

START = date(2025, 12, 1)
STATE_NAME = ".safeoo-state.json"
SCENARIOS = (
    "duplicate-file", "duplicate-transaction", "sequence-gap",
    "late-arrival", "invalid-value", "transfer-mismatch",
)
DEBITS = {"PRODUCTION_CONSUME", "TRANSFER_OUT", "DELIVERY", "DISPOSAL"}
HEADER = (
    "txn_id", "txn_type", "occurred_at", "site_code", "item_type", "item_code",
    "lot_no", "qty", "unit", "counterparty_type", "counterparty_code", "ref_no",
    "mfg_date", "expiry_date",
)


def transactions(day, tick):
    date_code = day.strftime("%Y%m%d")
    production = f"PR-F01-{date_code}-001"
    shipment = f"SH-F01-{date_code}-0001"
    delivery = f"D01-T{tick * 3 + 2:09d}"
    plans = {
        "F01": [
            ("MATERIAL_RECEIPT", "08:10", "M0412", "300", "SUPPLIER", "S017", "", 180),
            ("MATERIAL_RECEIPT", "08:20", "M0101", "120", "SUPPLIER", "S003", "", 90),
            ("PRODUCTION_CONSUME", "09:00", "M0412", "250", "", "", production, None),
            ("PRODUCTION_CONSUME", "09:00", "M0101", "100", "", "", production, None),
            ("PRODUCTION_OUTPUT", "09:40", "P0123", "500", "", "", production, 180),
            ("TRANSFER_OUT", "10:30", "P0123", "300", "SITE", "D01", shipment, None),
            ("DISPOSAL", "11:30", "M0101", "2.500", "", "", "", None),
        ],
        "D01": [
            ("TRANSFER_IN", "15:10", "P0123", "300", "SITE", "F01", shipment, None),
            ("DELIVERY", "16:00", "P0123", "120", "CUSTOMER", "C0042", "", None),
            ("RETURN", "17:30", "P0123", "5", "CUSTOMER", "C0042", delivery, None),
        ],
    }
    for site, plan in plans.items():
        rows = []
        for index, entry in enumerate(plan, start=1):
            kind, at, item, qty, party_type, party, ref, shelf_life = entry
            product = item.startswith("P")
            lot_date = day
            if kind == "DISPOSAL" and tick > 0:
                lot_date -= timedelta(days=1)
            rows.append((
                f"{site}-T{tick * len(plan) + index:09d}",
                kind, f"{day}T{at}:00+09:00", site,
                "PRODUCT" if product else "MATERIAL", item, f"{item}-{lot_date:%Y%m%d}-01",
                qty, "EA" if product else "KG", party_type, party, ref,
                day.isoformat() if shelf_life is not None else "",
                (day + timedelta(days=shelf_life)).isoformat() if shelf_life is not None else "",
            ))
        yield site, rows


def atomic_write(path, data):
    with NamedTemporaryFile(dir=path.parent, prefix=path.name + ".", suffix=".tmp",
                            delete=False) as output:
        temporary = Path(output.name)
        try:
            output.write(data)
        except BaseException:
            output.close()
            temporary.unlink()
            raise
    try:
        temporary.replace(path)
    finally:
        temporary.unlink(missing_ok=True)


def publish(path, data):
    if path.exists():
        if path.read_bytes() != data:
            raise ValueError(f"Existing file has different contents: {path}")
        return
    atomic_write(path, data)


def apply_balances(balances, rows):
    for row in rows:
        _, kind, _, site, _, _, lot, qty, *_ = row
        key = f"{site}:{lot}"
        delta = Decimal(qty) * (-1 if kind in DEBITS else 1)
        updated = balances.get(key, Decimal(0)) + delta
        if updated < 0:
            raise ValueError(f"Negative inventory for {key}")
        balances[key] = updated


@contextmanager
def lock_inbox(inbox):
    inbox.mkdir(parents=True, exist_ok=True)
    # The OS releases the lock on process exit. Keep the lock file so every
    # process opening this inbox acquires its lock on the same file.
    with (inbox / ".safeoo.lock").open("a+b") as lock:
        lock.seek(0)
        try:
            if os.name == "nt":
                import msvcrt

                msvcrt.locking(lock.fileno(), msvcrt.LK_NBLCK, 1)
            else:
                import fcntl

                fcntl.flock(lock.fileno(), fcntl.LOCK_EX | fcntl.LOCK_NB)
        except OSError as error:
            raise ValueError(f"Cannot acquire the simulator inbox lock: {inbox}") from error
        yield


def generate(inbox, offset, days):
    with lock_inbox(inbox):
        generate_ticks(inbox, offset, days)


def generate_ticks(inbox, offset, days):
    state_file = inbox / STATE_NAME
    if state_file.exists():
        state = json.loads(state_file.read_text(encoding="utf-8"))
        if state.get("version") != 1:
            raise ValueError("Unsupported simulator state version")
        next_tick = state["next_tick"]
        balances = {key: Decimal(qty) for key, qty in state["balances"].items()}
    else:
        if any(inbox.glob("*/*.csv")) or any(inbox.glob("*/*.done")):
            raise ValueError("An existing inbox has no simulator state. Use a new inbox.")
        next_tick = 0
        balances = {}
    if offset is not None and offset != next_tick:
        raise ValueError(f"Expected offset {next_tick} from simulator state; got {offset}")
    if next_tick + days > 999999:
        raise ValueError("Daily tick limit reached")

    def checkpoint(tick):
        state = {"version": 1, "next_tick": tick,
                 "balances": {key: str(qty) for key, qty in balances.items()}}
        atomic_write(state_file, (json.dumps(state, sort_keys=True) + "\n").encode("utf-8"))

    if not state_file.exists():
        checkpoint(next_tick)
    for tick in range(next_tick, next_tick + days):
        day = START + timedelta(days=tick)
        batches = list(transactions(day, tick))
        for _, rows in batches:
            apply_balances(balances, rows)
        for site, rows in batches:
            publish_batch(inbox, tick, site, rows)
        checkpoint(tick + 1)



def publish_batch(inbox, tick, site, rows):
    day = START + timedelta(days=tick)
    folder = inbox / site
    folder.mkdir(parents=True, exist_ok=True)
    path = folder / f"{site}_{day:%Y%m%d}180000_{tick + 1:06d}.csv"
    buffer = StringIO(newline="")
    writer = csv.writer(buffer, lineterminator="\n")
    writer.writerow(HEADER)
    writer.writerows(rows)
    payload = buffer.getvalue().encode("utf-8")
    marker = {"file": path.name, "rows": len(rows), "sha256": sha256(payload).hexdigest()}
    done = path.with_suffix(".done")
    marker_bytes = (json.dumps(marker) + "\n").encode("utf-8")
    if done.exists() and (not path.exists() or done.read_bytes() != marker_bytes):
        raise ValueError(f"Completion marker does not match generated CSV: {done}")
    publish(path, payload)
    publish(done, marker_bytes)


def scenario_batches(tick, scenario):
    day = START + timedelta(days=tick)
    for site, rows in transactions(day, tick):
        if scenario in {"sequence-gap", "late-arrival"} and site == "F01":
            # Independent daily lots keep missing or delayed files from causing
            # unrelated negative inventory on the days that do arrive.
            rows[-1] = rows[-1][:6] + (f"M0101-{day:%Y%m%d}-01",) + rows[-1][7:]
        elif scenario == "duplicate-transaction" and site == "F01":
            original = rows[0]
            rows += [original, original[:7] + ("301",) + original[8:]]
        elif scenario == "invalid-value" and site == "F01":
            # Add bad rows after the valid flow so its input quantities are intact.
            for item, qty, unit in (
                ("M0412", "-1", "KG"), ("M9999", "1", "KG"), ("M0412", "1", "EA")
            ):
                row = list(rows[0])
                row[0] = f"F01-T{len(rows) + 1:09d}"
                row[5:9] = [item, f"{item}-{day:%Y%m%d}-01", qty, unit]
                rows.append(tuple(row))
        elif scenario == "transfer-mismatch" and site == "D01":
            incoming = rows[0]
            rows[0] = incoming[:7] + ("299",) + incoming[8:]
        yield site, rows


def generate_scenario(root, scenario, normal_inbox):
    destination = (root / scenario).resolve()
    normal = normal_inbox.resolve()
    if (destination == normal or destination in normal.parents or normal in destination.parents
            or (destination / STATE_NAME).exists()
            or any((parent / STATE_NAME).exists() for parent in destination.parents)):
        raise ValueError("Scenario output must be separate from the normal simulator inbox")
    phases = {
        "duplicate-file": (0, 0),
        "sequence-gap": (0, 2),
        "late-arrival": (0, 2, 1),
    }.get(scenario, (0,))
    inboxes = [(destination / f"{phase:02d}" / "inbox").resolve()
               for phase in range(1, len(phases) + 1)]
    with ExitStack() as locks:
        for inbox in inboxes:
            if not inbox.is_relative_to(destination):
                raise ValueError(f"Scenario inbox must stay under its output directory: {inbox}")
            locks.enter_context(lock_inbox(inbox))
            if (inbox / STATE_NAME).exists():
                raise ValueError(f"Scenario inbox already contains normal simulator state: {inbox}")
        for phase, (inbox, tick) in enumerate(zip(inboxes, phases), 1):
            for site, rows in scenario_batches(tick, scenario):
                if scenario == "duplicate-file" and phase == 2 and site != "F01":
                    continue
                publish_batch(inbox, tick, site, rows)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--inbox", type=Path, default=Path("data/inbox"))
    parser.add_argument("--days", type=int, help="Number of normal daily ticks to write (default: 1)")
    parser.add_argument("--scenario", choices=SCENARIOS, help="Generate isolated anomaly fixtures")
    parser.add_argument("--scenario-output", type=Path, default=Path("data/scenarios"),
                        help="Root for numbered scenario delivery phases")
    parser.add_argument("--offset", type=int, help="Optional expected next offset for this inbox")
    args = parser.parse_args()
    try:
        if args.scenario:
            if args.days is not None or args.offset is not None:
                parser.error("--days and --offset apply only to normal generation")
            generate_scenario(args.scenario_output, args.scenario, args.inbox)
        else:
            if args.days is not None and args.days < 1:
                parser.error("--days must be positive")
            generate(args.inbox, args.offset, args.days if args.days is not None else 1)
    except (ValueError, OSError, KeyError) as error:
        parser.error(str(error))


if __name__ == "__main__":
    main()
