"""Gerätekategorien der Code-Datenbanken (Fernseher, Ventilatoren, Receiver)."""
from dataclasses import dataclass

from .keys import BASIC_KEYS, BOX_BASIC_KEYS, FAN_ABSOLUTE_SPEEDS, FAN_BASIC_KEYS


@dataclass(frozen=True)
class Category:
    name: str
    flipper_dirs: tuple[str, ...]
    asset: str
    basic_keys: frozenset[str]  # Grundtasten (POWER steht fuer POWER/POWER_ON/POWER_OFF)
    min_basic: int  # so viele Grundtasten braucht eine Datei fuer einen Code-Satz
    needs_power: bool  # Code-Satz braucht POWER oder POWER_ON (Testtaste im Assistenten) ...
    off_with_on_keys: tuple[str, ...]  # ... oder POWER_OFF plus eine dieser Tasten (schalten ein)
    power_mute_signature: bool  # Code-Saetze nach POWER+MUTE zusammenfassen
    input_variants: bool  # HDMI-Eingangsvarianten
    families: bool  # Geraete-Familien (Vestel, TCL, Grundig)
    hotel_brands: bool  # feste Hotelmarken-Rangliste statt Rang nach Haeufigkeit
    scan_keys: tuple[str, ...]  # bevorzugte Taste fuer den Suchlauf


TV = Category(
    name="tv",
    flipper_dirs=("TVs",),
    asset="codes.db",
    basic_keys=BASIC_KEYS,
    min_basic=3,
    needs_power=False,
    off_with_on_keys=(),
    power_mute_signature=True,
    input_variants=True,
    families=True,
    hotel_brands=True,
    scan_keys=("POWER_OFF", "POWER"),
)

FAN = Category(
    name="fan",
    flipper_dirs=("Fans",),
    asset="codes_fan.db",
    basic_keys=FAN_BASIC_KEYS,
    min_basic=2,
    needs_power=True,
    off_with_on_keys=FAN_ABSOLUTE_SPEEDS,
    power_mute_signature=False,
    input_variants=False,
    families=False,
    hotel_brands=False,
    scan_keys=("POWER", "POWER_ON", *FAN_ABSOLUTE_SPEEDS),
)

BOX = Category(
    name="box",
    flipper_dirs=("Cable_Boxes", "DVB-T", "TV_Tuner"),
    asset="codes_box.db",
    basic_keys=BOX_BASIC_KEYS,
    min_basic=3,
    needs_power=True,
    off_with_on_keys=(),
    power_mute_signature=True,
    input_variants=False,
    families=False,
    hotel_brands=False,
    scan_keys=("POWER", "POWER_ON"),
)

CATEGORIES = {c.name: c for c in (TV, FAN, BOX)}

# Rang nach Haeufigkeit: Marken mit mindestens so vielen Dateien bekommen einen Rang.
MIN_RANKED_FILES = 2
