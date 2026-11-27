"""Baut eine Code-Datenbank:
python tools/build_codes.py --flipper DIR [--category tv|fan|box] [--irdb DIR] [--out PATH]

Ohne --out landet die Datei unter app/src/main/assets (codes.db, codes_fan.db, codes_box.db)."""
import argparse
import subprocess
import sys
from collections import Counter
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

from irdata.category import CATEGORIES, TV  # noqa: E402
from irdata.db import write_db  # noqa: E402
from irdata.merge import coverage, merge  # noqa: E402
from irdata.sources import iter_flipper, iter_irdb  # noqa: E402


def git_commit(directory: Path) -> str:
    """HEAD of `directory`, but only if it is itself the top level of a git checkout."""
    try:
        r = subprocess.run(
            ["git", "-C", str(directory), "rev-parse", "--show-toplevel", "HEAD"],
            capture_output=True, text=True, check=True,
        )
        top, head = r.stdout.splitlines()[-2:]
        if Path(top).resolve() == Path(directory).resolve():
            return head
    except (OSError, ValueError, subprocess.CalledProcessError):
        pass
    return "unknown"


ASSETS = Path(__file__).resolve().parents[1] / "app" / "src" / "main" / "assets"
MAX_ASSET_BYTES = 1024 * 1024  # fuer fan/box; codes.db (tv) ist aelter und groesser
TOP_SKIPPED = 25


def unbranded_files(flipper: Path, folders) -> int:
    """.ir-Dateien direkt im Kategorie-Ordner (ohne Markenordner), die iter_flipper auslaesst."""
    return sum(1 for d in folders for _ in (flipper / d).glob("*.ir"))


def main(argv: list[str] | None = None) -> int:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8")
    p = argparse.ArgumentParser()
    p.add_argument("--flipper", type=Path, required=True)
    p.add_argument("--category", choices=sorted(CATEGORIES), default=TV.name)
    p.add_argument("--irdb", type=Path)
    p.add_argument("--out", type=Path)
    p.add_argument("--min-coverage", type=float, default=0.95)
    a = p.parse_args(argv)
    category = CATEGORIES[a.category]
    if a.irdb and category is not TV:
        p.error("--irdb gibt es nur fuer --category tv")
    out = a.out or ASSETS / category.asset

    flipper = list(iter_flipper(a.flipper, category))
    irdb = list(iter_irdb(a.irdb)) if a.irdb else []
    files = flipper + irdb
    result = merge(files, category)
    cov = coverage(files, category)

    meta = {
        "flipper_commit": git_commit(a.flipper),
        "irdb_commit": git_commit(a.irdb) if a.irdb else "",
        "built_at": datetime.now(timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ"),
        "coverage": f"{cov:.4f}",
    }
    write_db(result, out, meta, category)
    size = out.stat().st_size

    unsupported: Counter[str] = Counter()
    for f in files:
        unsupported.update(f.unsupported)
    unsup = ", ".join(f"{k} {v}" for k, v in sorted(unsupported.items(), key=lambda kv: (-kv[1], kv[0])))
    skipped: Counter[str] = Counter()
    for f in files:
        for name, n in f.skipped.items():
            skipped[name.strip().lower()] += n
    top = ", ".join(f"{k} {v}" for k, v in sorted(skipped.items(), key=lambda kv: (-kv[1], kv[0]))[:TOP_SKIPPED])
    print(f"Kategorie: {category.name} -> {out}")
    print(f"Dateien: Flipper {len(flipper)}, irdb {len(irdb)}, ohne Marke {unbranded_files(a.flipper, category.flipper_dirs)}")
    print(f"Verworfene Dateien: {result.dropped_files}")
    print(f"Nicht unterstützte Protokolle: {unsup or 'keine'}")
    print(f"Code-Sätze: {len(result.code_sets)}")
    print(f"Marken: {len(result.brand_sets)}")
    print(f"Varianten: {len(result.variants)}")
    print(f"Suchlauf: {len(result.scan)}")
    print(f"Abdeckung: {cov * 100:.1f} %")
    print(f"Ausgelassene Tastennamen: {sum(skipped.values())} ({len(skipped)} verschiedene)")
    print(f"  häufigste: {top or 'keine'}")
    print(f"Größe: {size} Bytes ({size / 1024:.0f} KiB)")

    if cov < a.min_coverage:
        print(f"Abdeckung unter Minimum ({a.min_coverage * 100:.1f} %)", file=sys.stderr)
        return 2
    if category is not TV and size > MAX_ASSET_BYTES:
        print(f"Datei größer als {MAX_ASSET_BYTES} Bytes", file=sys.stderr)
        return 3
    return 0


if __name__ == "__main__":
    sys.exit(main())
