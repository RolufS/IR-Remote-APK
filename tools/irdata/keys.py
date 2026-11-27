"""Normalisiert Tastennamen aus Flipper-IRDB und irdb auf das kanonische Vokabular."""
import re
from typing import TypeVar

T = TypeVar("T")

BASIC_KEYS = frozenset({"POWER", "MUTE", "VOL_UP", "VOL_DOWN", "CH_UP", "CH_DOWN"})
HDMI_KEYS = ("HDMI1", "HDMI2", "HDMI3", "HDMI4")
BOX_BASIC_KEYS = frozenset(
    {"POWER", "MUTE", "VOL_UP", "VOL_DOWN", "CH_UP", "CH_DOWN", "OK", "UP", "DOWN", "LEFT", "RIGHT", "MENU", "GUIDE"}
)
FAN_BASIC_KEYS = frozenset(
    {"POWER", "FAN_SPEED", "FAN_SPEED_UP", "FAN_SPEED_DOWN", "FAN_OSC", "FAN_TIMER", "FAN_TIMER_UP",
     "FAN_TIMER_DOWN", "FAN_MODE", "FAN_SLEEP", "FAN_LIGHT", "FAN_SPEED_LOW", "FAN_SPEED_MID", "FAN_SPEED_HIGH"}
)
# Feste Stufen schalten einen Ventilator auch ein.
FAN_ABSOLUTE_SPEEDS = ("FAN_SPEED_LOW", "FAN_SPEED_MID", "FAN_SPEED_HIGH")

_CH = r"(?:CH|CHAN|CHANNEL|PROG|P)"


def _dir(name: str) -> str:
    return (
        rf"{name}|CURSOR {name}|ARROW {name}|{name} ARROW|ARW {name}|NAV {name}"
    )


# Reihenfolge ist wichtig: spezifischere Muster vor allgemeineren.
_TV_RULES = [
    ("POWER_ON", r"POWER ON|PWR ON|ON|DISCRETE ON"),
    ("POWER_OFF", r"POWER OFF|PWR OFF|OFF|DISCRETE OFF"),
    ("POWER", r"POWER|POWER TOGGLE|ON OFF|ONOFF|STANDBY|PWR"),
    ("MUTE", r"MUTE|MUTING"),
    ("VOL_UP", r"(?:VOL|VOLUME) ?(?:UP|PLUS)|VOLUP"),
    ("VOL_DOWN", r"(?:VOL|VOLUME) ?(?:DOWN|DN|MINUS)|VOLDN|VOLDOWN"),
    ("CH_UP", rf"{_CH} ?(?:UP|PLUS|NEXT)"),
    ("CH_DOWN", rf"{_CH} ?(?:DOWN|DN|MINUS|PREV|PREVIOUS)"),
    *[(f"DIGIT_{n}", rf"(?:DIGIT |NUM |KEY )?{n}") for n in range(10)],
    *[(f"HDMI{n}", rf"(?:(?:INPUT|SOURCE) )?HDMI ?{n}(?: INPUT)?") for n in range(1, 5)],
    ("SOURCE", r"SOURCE|INPUT|INPUT SOURCE|AV|TV AV|TV/AV|INPUT SELECT|EXT"),
    ("MENU", r"MENU|SETTINGS|SETUP"),
    ("HOME", r"HOME|SMART HUB|SMARTHUB|SMART"),
    ("OK", r"OK|ENTER|SELECT|CONFIRM"),
    ("UP", _dir("UP")),
    ("DOWN", _dir("DOWN")),
    ("LEFT", _dir("LEFT")),
    ("RIGHT", _dir("RIGHT")),
    ("BACK", r"BACK|RETURN|RET"),
    ("EXIT", r"EXIT|CLOSE"),
    ("INFO", r"INFO|DISPLAY|INFORMATION"),
    ("LIST", r"LIST|CH LIST|CHANNEL LIST"),
    ("PRE_CH", r"PRE CH|PRECH|LAST|PREV CH|RECALL|FLASHBACK|Q VIEW"),
    *[(c, rf"{c}(?: KEY| BUTTON)?") for c in ("RED", "GREEN", "YELLOW", "BLUE")],
]

# Receiver: Fernseher-Tasten plus Wiedergabe, Guide, Favoriten, Videotext, Ton, Untertitel.
_BOX_RULES = [
    ("POWER", r"ON ?/ ?OFF|POWER (?:BOX|STB|DSTV)|PWR (?:BOX|STB|DIRECT)"),
    ("VOL_UP", r"V ?UP|UP VOLUME"),
    ("VOL_DOWN", r"V ?DOWN|DOWN VOLUME"),
    ("CH_UP", r"C ?UP|UP CHANNEL"),
    ("CH_DOWN", r"C ?DOWN|DOWN CHANNEL"),
    *[(f"DIGIT_{n}", rf"{n} ?/ ?[A-Z]{{3,4}}") for n in range(10)],  # "2/abc"
    *_TV_RULES,
    ("GUIDE", r"GUIDE|EPG|TV GUIDE"),
    ("PLAY_PAUSE", r"PLAY ?/ ?PAUSE|PLAY PAUSE|PLAYPAUSE"),
    ("PLAY", r"PLAY"),
    ("PAUSE", r"PAUSE"),
    ("STOP", r"STOP"),
    ("REC", r"REC|RECORD"),
    ("REWIND", r"REWIND|REW|RWD|FAST REWIND"),
    ("FORWARD", r"FORWARD|FWD|FF|FAST FORWARD|FAST FWD"),
    ("FAV", r"FAV|FAVORITE|FAVORITES|FAVOURITE|FAVOURITES"),
    ("TEXT", r"TEXT|TXT|TTX|TELETEXT"),
    ("AUDIO", r"AUDIO|LANG|LANGUAGE"),
    ("SUBTITLE", r"SUBTITLE|SUBTITLES|SUB|SUBT"),
]

_UP = r"(?:UP|PLUS|INCREASE)"
_DOWN = r"(?:DOWN|DN|DWN|MINUS|DECREASE)"

_FAN_COMBO_ON = r"ON ?/? ?SPEED|POWER SPEED"  # Ein/Stufe-Kombitasten
_FAN_SPEED_PREFIX = r"(?:(?:FAN )?SPEED ?|FAN )?"

# Ventilatoren: nur diese Tasten, alles andere wird ausgelassen.
_FAN_RULES = [
    ("POWER_ON", rf"POWER ON|PWR ON|ON|{_FAN_COMBO_ON}"),
    ("POWER_OFF", r"POWER OFF|PWR OFF|OFF|FAN OFF"),
    ("POWER", r"POWER|PWR|ON OFF|OFF ON|ONOFF|ON ?/ ?OFF|STANDBY|POWER ?TOGGLE|(?:FAN|VENT) POWER|POWER FAN"
              r"|VENT ON OFF|POWER POWER|START"),
    ("FAN_SPEED_LOW", rf"{_FAN_SPEED_PREFIX}(?:LOW|1)|LOW SPEED"),
    ("FAN_SPEED_MID", rf"{_FAN_SPEED_PREFIX}(?:MID|MED|MEDIUM|2)|MEDIUM SPEED"),
    ("FAN_SPEED_HIGH", rf"{_FAN_SPEED_PREFIX}(?:HIGH|HI|3)|HIGH SPEED"),
    ("FAN_TIMER_UP", rf"(?:TIMER|TIME) ?{_UP}"),
    ("FAN_TIMER_DOWN", rf"(?:TIMER|TIME) ?{_DOWN}"),
    ("FAN_TIMER", r"TIMER|TIME|TIMING"),
    ("FAN_SPEED_UP", rf"(?:(?:FAN )?SPEED|FAN|FANPOWER|STRENGTH) ?{_UP}|{_UP}(?: FAN)?(?: SPEED)?|FASTER"),
    ("FAN_SPEED_DOWN", rf"(?:(?:FAN )?SPEED|FAN|FANPOWER|STRENGTH) ?{_DOWN}|{_DOWN}(?: FAN)?(?: SPEED)?|SLOWER"),
    ("FAN_SPEED", r"SPEED|FAN SPEED|FAN|STRENGTH|VITESSE|VELOCIDAD|SPEED CYCLE|SPEED STEP|SPD|SPPED|FAN LEVEL"),
    ("FAN_OSC", r"OSC|OSCIL|OSCILLATE|OSCILLATION|OSCILLATING|OSCILATE|OSCILATION|OCILATE|OSC HOR(?:IZ)?|SWING|SWIVEL"
                r"|ROTATE|ROTATION|ROTATE TOGGLE|ROTATE < ?>|SPIN|TURN"),
    ("FAN_MODE", r"MODE|MODUS|FAN MODE|BREEZE|WIND|WIND TYPE|NATURAL|NATURAL WIND|NATURAL BREEZE|BRZ MODE"),
    ("FAN_SLEEP", r"SLEEP|SLEEP MODE|SLEEP TIMER|NIGHT|NIGHT MODE|SILENT NIGHT"),
    ("FAN_LIGHT", r"LIGHT|LIGHTS|LAMP|LIGHT ON OFF|LIGHT POWER"),
]
_FAN_COMBO_ON_RX = re.compile(_FAN_COMBO_ON)
_FAN_SPEED_KEYS = ("FAN_SPEED", "FAN_SPEED_UP", "FAN_SPEED_DOWN")
_POWER_KEYS = ("POWER", "POWER_ON")

_EXTRA_OK = re.compile(r"[A-Z0-9 ]{1,20}")


def _compile(rules):
    return [(name, re.compile(pat)) for name, pat in rules]


# Kategorie -> (Regeln, Extras "X:<Label>" erlaubt)
_TABLES = {
    "tv": (_compile(_TV_RULES), True),
    "box": (_compile(_BOX_RULES), True),
    "fan": (_compile(_FAN_RULES), False),
}


def _normalize(raw: str) -> str:
    s = raw.upper().replace("+", " PLUS")
    s = re.sub(r"-$", " MINUS", s.strip())
    s = re.sub(r"[_.\-]", " ", s)
    return re.sub(r" +", " ", s).strip()


def _match(name: str, rules) -> str | None:
    return next((canon for canon, rx in rules if rx.fullmatch(name)), None)


def canonical_key(raw_name: str, category: str = "tv", brand: str | None = None) -> str | None:
    """Kanonischer Tastenname, `X:<Label>` fuer Extras (nicht bei Ventilatoren) oder None (verwerfen).

    Bei Ventilatoren wird ein fuehrender Markenname abgetrennt ("Lasko_power" -> POWER)."""
    rules, extras = _TABLES[category]
    name = _normalize(raw_name)
    canon = _match(name, rules)
    if canon is None and category == "fan" and brand:
        prefix = _normalize(brand) + " "
        if name.startswith(prefix):
            canon = _match(name[len(prefix):], rules)
    if canon is not None:
        return canon
    if extras and _EXTRA_OK.fullmatch(name):
        return "X:" + name.title()
    return None


def fan_file_keys(keys: dict[str, T], names: dict[str, str]) -> dict[str, T]:
    """Regeln, die die ganze Ventilator-Datei brauchen. `names`: Taste -> Rohname.

    - Eine blanke "Fan"-Taste neben einer Licht-Taste ohne eigenes POWER/POWER_ON ist der Ein/Aus-Schalter
      des Ventilators (Deckenventilatoren), keine Stufe.
    - Eine Ein/Stufe-Kombitaste (POWER_ON) ist zusaetzlich FAN_SPEED, wenn es sonst keine Stufentaste gibt."""
    out = dict(keys)
    fan = names.get("FAN_SPEED")
    if (fan is not None and _normalize(fan) == "FAN" and "FAN_LIGHT" in names
            and not any(k in names for k in _POWER_KEYS)):
        if "FAN_SPEED" in out:
            out["POWER"] = out.pop("FAN_SPEED")
    on = names.get("POWER_ON")
    if (on is not None and _FAN_COMBO_ON_RX.fullmatch(_normalize(on)) and "POWER_ON" in out
            and not any(k in names for k in _FAN_SPEED_KEYS)):
        out["FAN_SPEED"] = out["POWER_ON"]
    return out


def fan_file_names(names: dict[str, str]) -> dict[str, str]:
    """Wie fan_file_keys, aber fuer die benannten Tasten (auch ohne sendbares Signal)."""
    return fan_file_keys(names, names)
