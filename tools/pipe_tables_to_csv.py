"""Convert the pipe-delimited table exports into proper CSV files.

The three attached data exports arrived as pipe-delimited tables. The app imports
real CSV (quoted fields, commas inside descriptions), so this script produces the
sample CSVs that live in data/sample/.

Run:  python tools/pipe_tables_to_csv.py
"""

from __future__ import annotations

import csv
import pathlib
import re
import sys

ROOT = pathlib.Path(__file__).resolve().parent.parent
RAW = ROOT / "data" / "sample" / "raw"
OUT = ROOT / "data" / "sample"

SOURCES = [
    ("aleara_master_scriptora_list.csv", "scriptora.csv"),
    ("aleara_town_shops_and_wares.csv", "shops.csv"),
    ("Beastiary.csv", "bestiary.csv"),
    ("books.csv", "books.csv"),
]

SEPARATOR = re.compile(r"^-{3,}$")


def split_row(line: str) -> list[str]:
    """Split a pipe row, honouring backslash-escaped pipes inside cells."""
    body = line.strip()
    if body.startswith("|"):
        body = body[1:]
    if body.endswith("|"):
        body = body[:-1]
    cells: list[str] = []
    current: list[str] = []
    i = 0
    while i < len(body):
        ch = body[i]
        if ch == "\\" and i + 1 < len(body) and body[i + 1] == "|":
            current.append("|")
            i += 2
            continue
        if ch == "|":
            cells.append("".join(current).strip())
            current = []
            i += 1
            continue
        current.append(ch)
        i += 1
    cells.append("".join(current).strip())
    return cells


def read_rows(path: pathlib.Path) -> list[list[str]]:
    rows: list[list[str]] = []
    for line in path.read_text(encoding="utf-8").splitlines():
        if not line.strip().startswith("|"):
            continue
        cells = split_row(line)
        if all(SEPARATOR.match(c) for c in cells if c):
            continue
        rows.append([clean(c) for c in cells])
    return rows


def clean(value: str) -> str:
    # Windows-1252 apostrophes that survived extraction as replacement chars.
    return value.replace("\ufffd", "'").replace("\u00a0", " ")


def main() -> int:
    OUT.mkdir(parents=True, exist_ok=True)
    for source, target in SOURCES:
        src = RAW / source
        if not src.exists():
            print(f"missing input: {src}", file=sys.stderr)
            return 1
        rows = read_rows(src)
        with (OUT / target).open("w", encoding="utf-8", newline="") as handle:
            csv.writer(handle, quoting=csv.QUOTE_MINIMAL).writerows(rows)
        print(f"{target}: {len(rows)} rows ({len(rows[0])} columns)")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
