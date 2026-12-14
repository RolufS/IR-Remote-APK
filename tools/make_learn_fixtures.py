"""Verkleinert Kameraaufnahmen des Lernmodus zu Testdaten: python tools/make_learn_fixtures.py --src DIR --out DIR [--all]

Eingabe je Aufnahme: .csv (erste Zeile JSON-Kopf, dann Zeitstempel,Skew,Belichtung,ISO,Bilddauer) und .bin (je Bild
int64 BE Zeitstempel in ns und h Zeilen x 16 Spalten int16 BE, Mittelwert * 128).

Ausgabe je Aufnahme: keyN_i.rows.gz (N aus dem Dateinamen v2_keyN_..., i laufend), alles Big Endian:
  int32 Zeilen, int32 Bilder, int32 Skew in ns, int16[Zeilen] Grundprofil in 1/64 Graustufen,
  dann je Bild int64 Zeit in ns ab dem ersten Bild der Aufnahme und int8[Zeilen] Abweichung vom Grundprofil in 1/64,
  oder, wenn sie nicht in int8 passt: Zeit mit gesetztem hoechsten Bit und int16[Zeilen].
Der Kopf mit Dateipfaden und Kameradaten wird nicht uebernommen. Nur Bilder rund um Impulse bleiben erhalten (--all: alle).
"""
import argparse
import gzip
import json
import struct
from pathlib import Path

import numpy as np

QUANT = 64
BEFORE, AFTER = 16, 10  # Bilder vor und nach einem Bild mit Impulsen
MAX_FRAMES_WITHOUT_PULSES = 60


def load(path: Path) -> tuple[int, np.ndarray, np.ndarray]:
    """Skew in ns, Zeitstempel, Zeilenmittel (Bilder x Zeilen) in Graustufen."""
    lines = path.with_suffix(".csv").read_text(encoding="utf-8").splitlines()
    height = json.loads(lines[0].lstrip("# "))["h"]
    skew = int(lines[1].split(",")[1])
    size = 8 + height * 32
    raw = np.frombuffer(path.read_bytes(), dtype=np.uint8)
    n = len(raw) // size
    raw = raw[: n * size].reshape(n, size)
    ts = raw[:, :8].copy().view(">i8").ravel().astype(np.int64)
    rows = raw[:, 8:].copy().view(">i2").reshape(n, height, 16).astype(float).mean(axis=2) / 128
    return skew, ts, rows


def pulse_frames(rows: np.ndarray) -> np.ndarray:
    """Bilder mit mindestens zwei steilen Kanten."""
    d = rows - np.median(rows, axis=0)
    c = np.cumsum(np.pad(d, ((0, 0), (1, 0))), axis=1)
    mean = (c[:, 14:] - c[:, :-14]) / 14
    step = np.abs(mean[:, 20:] - mean[:, :-20])
    thr = 6 * 1.48 * np.median(step)
    hits = step > thr
    return np.flatnonzero([np.count_nonzero(np.diff(h.astype(int)) == 1) >= 2 for h in hits])


def convert(path: Path, target: Path, keep_all: bool) -> int:
    skew, ts, rows = load(path)
    keep = np.zeros(len(ts), dtype=bool)
    for i in pulse_frames(rows):
        keep[max(0, i - BEFORE) : i + AFTER + 1] = True
    moving = np.abs(rows - np.median(rows, axis=0)).mean() > 1  # Handbewegung: ein Ausschnitt genuegt
    if moving or not keep.any():
        keep[:] = False
        keep[:MAX_FRAMES_WITHOUT_PULSES] = True
    if keep_all:
        keep[:] = True
    q = np.round(rows[keep] * QUANT).astype(np.int64)
    profile = np.round(np.median(q, axis=0)).astype(np.int64)
    data = bytearray(struct.pack(">iii", rows.shape[1], len(q), skew))
    data += profile.astype(">i2").tobytes()
    for t, d in zip(ts[keep] - ts[0], q - profile):
        if np.abs(d).max() <= 127:
            data += struct.pack(">q", int(t)) + d.astype(np.int8).tobytes()
        else:
            data += struct.pack(">Q", int(t) | 1 << 63) + d.astype(">i2").tobytes()
    with open(target, "wb") as f, gzip.GzipFile("", "wb", 9, f, mtime=0) as z:
        z.write(data)
    print(f"{target.name}: {len(q)} von {len(ts)} Bildern, {target.stat().st_size} Bytes")
    return target.stat().st_size


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    parser.add_argument("--src", type=Path, required=True)
    parser.add_argument("--out", type=Path, required=True)
    parser.add_argument("--all", action="store_true", help="alle Bilder behalten")
    args = parser.parse_args()
    args.out.mkdir(parents=True, exist_ok=True)
    total = 0
    count: dict[str, int] = {}
    for path in sorted(args.src.glob("v2_key*.bin")):
        key = path.stem.split("_")[1]
        count[key] = count.get(key, 0) + 1
        total += convert(path, args.out / f"{key}_{count[key]}.rows.gz", args.all)
    print("Summe", total, "Bytes")


if __name__ == "__main__":
    main()
