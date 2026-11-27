import sqlite3
from pathlib import Path

import pytest

from build_codes import main as build_main
from irdata.brands import canonical_brand
from irdata.category import BOX, CATEGORIES, FAN, TV
from irdata.db import brand_ranks, write_db
from irdata.merge import coverage, merge
from irdata.protocols import encode_flipper
from irdata.sources import iter_flipper

FIX = Path(__file__).parent / "fixtures"
REPO = Path(__file__).resolve().parents[2]
SOURCES = REPO / "tools" / "sources" / "flipper"
ASSETS = REPO / "app" / "src" / "main" / "assets"
FLIPPER_SHA = "d126fb1b6f1e114c52b4a8c19839ea65e3a9c24d"


def _open_ro(path: Path) -> sqlite3.Connection:
    return sqlite3.connect(f"{path.resolve().as_uri()}?mode=ro", uri=True)  # legt keine leere Datei an


def nec(addr, cmd):
    return encode_flipper("NEC", addr, cmd)


def test_categories_and_assets():
    assert CATEGORIES == {"tv": TV, "fan": FAN, "box": BOX}
    assert (TV.asset, FAN.asset, BOX.asset) == ("codes.db", "codes_fan.db", "codes_box.db")
    assert BOX.flipper_dirs == ("Cable_Boxes", "DVB-T", "TV_Tuner")
    assert FAN.flipper_dirs == ("Fans",)


def test_fan_files_skip_unbranded_and_unknown_names():
    files = {Path(f.path).name: f for f in iter_flipper(FIX / "flipper", FAN)}
    assert sorted(files) == ["Acme_A.ir", "Acme_B.ir", "Breeze_1.ir", "Breeze_Nopower.ir", "Thomson_Fan.ir"]
    b = files["Acme_B.ir"]
    assert set(b.keys) == {"POWER", "FAN_SPEED", "FAN_OSC", "FAN_TIMER"}
    assert b.skipped == {"Ionizer": 1} and b.basic_named == 4
    assert files["Breeze_1.ir"].brand == "Breeze Co"
    assert set(files["Breeze_1.ir"].keys) == {"POWER_ON", "POWER_OFF", "FAN_SPEED_UP", "FAN_SPEED_DOWN"}


def test_fan_merge_needs_power_and_has_no_families_or_variants():
    files = list(iter_flipper(FIX / "flipper", FAN))
    r = merge(files, FAN)
    assert r.dropped_files == 1  # Breeze_Nopower: kein POWER
    assert [cs.support for cs in r.code_sets] == [2, 1, 1]
    assert r.code_sets[0].brand_support == {"Acme": 2}
    assert set(r.brand_sets) == {"Acme", "Breeze Co", "Thomson"}  # Thomson ohne TCL-Familie
    assert r.variants == [] and all(v == [] for v in r.variant_order.values())
    scan = {label: sig for _, label, sig in r.scan}
    assert scan == {"Acme": nec(1, 1), "Breeze Co": nec(2, 1), "Thomson": nec(4, 1)}  # POWER, sonst POWER_ON
    assert coverage(files, FAN) == 1.0


def _rule_files():
    return {Path(f.path).name: f for f in iter_flipper(FIX / "fan_rules", FAN)}


def test_fan_bare_fan_key_is_power_with_light_and_no_power():
    files = _rule_files()
    c1 = files["Ceiling_1.ir"].keys
    assert c1["POWER"] == nec(1, 1) and "FAN_SPEED" not in c1
    assert {"FAN_LIGHT", "FAN_SPEED_LOW", "FAN_SPEED_HIGH"} <= set(c1)
    c2 = files["Ceiling_2.ir"].keys  # eigene Power-Taste: "Fan" bleibt Stufe
    assert c2["FAN_SPEED"] == nec(2, 1) and c2["POWER"] == nec(2, 3)


def test_fan_on_speed_combo_also_speed_without_other_speed_key():
    files = _rule_files()
    k1 = files["Combo_1.ir"].keys
    assert k1["POWER_ON"] == nec(3, 1) and k1["FAN_SPEED"] == nec(3, 1)
    k2 = files["Combo_2.ir"].keys  # hat Speed_up: keine zusaetzliche Stufe
    assert k2["POWER_ON"] == nec(4, 1) and "FAN_SPEED" not in k2 and "FAN_SPEED_UP" in k2


def test_fan_brand_prefix_stripped_and_counted():
    lasko = _rule_files()["Lasko_1.ir"]
    assert set(lasko.keys) == {"POWER", "FAN_OSC"} and lasko.skipped == {"Lasko_therm": 1}


def test_fan_off_with_absolute_speeds_is_valid():
    files = list(iter_flipper(FIX / "fan_rules", FAN))
    r = merge(files, FAN)
    assert r.dropped_files == 1  # Plain_1: nur Off + Swing
    deka = next(cs for cs in r.code_sets if "Deka" in cs.brand_support)
    assert {"POWER_OFF", "FAN_SPEED_LOW", "FAN_SPEED_MID", "FAN_SPEED_HIGH"} == set(deka.keys)
    scan = {label: sig for _, label, sig in r.scan}
    assert scan["Deka"] == nec(5, 2)  # Suchlauf mit kleiner Stufe


def test_brand_aliases():
    assert canonical_brand("Comcast") == canonical_brand("Xfinity") == "Xfinity (Comcast)"
    assert canonical_brand("ServilleClassics") == canonical_brand("Seville_Classics") == "Seville Classics"


def test_box_reads_all_folders_and_maps_box_keys():
    files = {f.brand: f for f in iter_flipper(FIX / "flipper", BOX)}
    assert set(files) == {"Humax", "Octagon"}
    humax = files["Humax"].keys
    assert {"POWER", "MUTE", "OK", "GUIDE", "PLAY_PAUSE", "X:Netflix"} <= set(humax)
    assert files["Humax"].skipped == {"Tv/Radio": 1}
    assert {"POWER", "UP", "DOWN", "TEXT"} == set(files["Octagon"].keys)
    r = merge(list(files.values()), BOX)
    assert r.dropped_files == 0 and len(r.code_sets) == 2 and len(r.scan) == 2


def test_tv_iteration_ignores_other_folders():
    assert all("TVs" in f.path for f in iter_flipper(FIX / "flipper"))


def test_brand_ranks_by_file_count():
    r = merge(list(iter_flipper(FIX / "flipper", FAN)), FAN)
    assert brand_ranks(r, FAN) == {"Acme": 1}  # nur Marken mit >= 2 Dateien
    tv = merge(list(iter_flipper(FIX / "flipper")))
    assert brand_ranks(tv, TV)["Samsung"] == 1


def test_canonical_brand_folder_names():
    assert canonical_brand("Big_Ass_Fans") == "Big Ass Fans"
    assert canonical_brand("DIRECTV") == "DirecTV"
    assert canonical_brand("DSTV") == "DStv"
    assert canonical_brand("KDK") == "KDK"
    assert canonical_brand("ARRIS") == "Arris"
    assert canonical_brand("Syntax-Brillian") == "Syntax-Brillian"


def test_write_fan_db_same_schema(tmp_path):
    r = merge(list(iter_flipper(FIX / "flipper", FAN)), FAN)
    out = tmp_path / "codes_fan.db"
    write_db(r, out, {"flipper_commit": "f"}, FAN)
    db = sqlite3.connect(out)
    tv_tables = _open_ro(ASSETS / "codes.db").execute(
        "SELECT name, sql FROM sqlite_master WHERE type='table' ORDER BY name").fetchall()
    assert db.execute("SELECT name, sql FROM sqlite_master WHERE type='table' ORDER BY name").fetchall() == tv_tables
    assert db.execute("SELECT name, hotel_rank FROM brand ORDER BY id").fetchall() == [
        ("Acme", 1), ("Breeze Co", None), ("Thomson", None)]
    assert db.execute("SELECT COUNT(*) FROM input_variant").fetchone() == (0,)


def test_build_rejects_irdb_for_fan(tmp_path):
    with pytest.raises(SystemExit):
        build_main(["--flipper", str(FIX / "flipper"), "--category", "fan", "--irdb", str(FIX / "irdb"),
                    "--out", str(tmp_path / "x.db")])


def _content(path: Path) -> dict:
    db = _open_ro(path)
    out = {}
    for (t,) in db.execute("SELECT name FROM sqlite_master WHERE type='table'"):
        out[t] = sorted(db.execute(f"SELECT * FROM {t}").fetchall(), key=repr)
    out["meta"] = [row for row in out["meta"] if row[0] != "built_at"]
    db.close()
    return out


def _sources_at_pinned_commit() -> bool:
    from build_codes import git_commit
    return SOURCES.is_dir() and git_commit(SOURCES) == FLIPPER_SHA


@pytest.mark.skipif(not _sources_at_pinned_commit(), reason="Flipper-IRDB nicht ausgecheckt (tools/fetch_sources.sh)")
@pytest.mark.parametrize("category", [TV, FAN, BOX], ids=lambda c: c.name)
def test_rebuild_matches_checked_in_asset(tmp_path, category, capsys):
    out = tmp_path / category.asset
    assert build_main(["--flipper", str(SOURCES), "--category", category.name, "--out", str(out)]) == 0
    capsys.readouterr()
    assert _content(out) == _content(ASSETS / category.asset)


@pytest.mark.parametrize("category", [FAN, BOX], ids=lambda c: c.name)
def test_category_assets_small_and_power_everywhere(category):
    path = ASSETS / category.asset
    assert path.stat().st_size <= 1024 * 1024
    db = _open_ro(path)
    no_power = db.execute(
        "SELECT COUNT(*) FROM code_set WHERE id NOT IN "
        "(SELECT code_set_id FROM code_set_key WHERE key IN ('POWER', 'POWER_ON')) AND id NOT IN "
        "(SELECT a.code_set_id FROM code_set_key a JOIN code_set_key b ON a.code_set_id = b.code_set_id "
        " WHERE a.key = 'POWER_OFF' AND b.key IN ('FAN_SPEED_LOW', 'FAN_SPEED_MID', 'FAN_SPEED_HIGH'))"
    ).fetchone()[0]
    assert no_power == 0
    assert db.execute("SELECT COUNT(*) FROM scan").fetchone()[0] > 0
    assert dict(db.execute("SELECT k, v FROM meta"))["flipper_commit"] == FLIPPER_SHA
