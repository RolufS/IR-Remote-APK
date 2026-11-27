import pytest

from irdata.keys import BASIC_KEYS, HDMI_KEYS, canonical_key


@pytest.mark.parametrize(
    "raw,expected",
    [
        ("Power", "POWER"),
        ("On_off", "POWER"),
        ("Vol_up", "VOL_UP"),
        ("Vol_dn", "VOL_DOWN"),
        ("VOLUME +", "VOL_UP"),
        ("VOLUME -", "VOL_DOWN"),
        ("Ch_next", "CH_UP"),
        ("Ch_prev", "CH_DOWN"),
        ("CHANNEL -", "CH_DOWN"),
        ("1", "DIGIT_1"),
        ("DIGIT 0", "DIGIT_0"),
        ("INPUT SOURCE", "SOURCE"),
        ("Input", "SOURCE"),
        ("Tv_av", "SOURCE"),
        ("HDMI1", "HDMI1"),
        ("HDMI 2", "HDMI2"),
        ("Input_HDMI3", "HDMI3"),
        ("HDMI5", "X:Hdmi5"),
        ("Arw_up", "UP"),
        ("Enter", "OK"),
        ("Return", "BACK"),
        ("Red", "RED"),
        ("Netflix", "X:Netflix"),
        ("SD CARD / USB / MEDIA PLAYER", None),
        ("Power_on", "POWER_ON"),
        ("Off", "POWER_OFF"),
        ("Cursor down", "DOWN"),
        ("Nav_left", "LEFT"),
        ("Right arrow", "RIGHT"),
        ("Smart hub", "HOME"),
        ("Pre_ch", "PRE_CH"),
        ("Channel list", "LIST"),
        ("Green key", "GREEN"),
    ],
)
def test_canonical_key(raw, expected):
    assert canonical_key(raw) == expected


def test_constants():
    assert BASIC_KEYS == frozenset(
        {"POWER", "MUTE", "VOL_UP", "VOL_DOWN", "CH_UP", "CH_DOWN"}
    )
    assert HDMI_KEYS == ("HDMI1", "HDMI2", "HDMI3", "HDMI4")


@pytest.mark.parametrize(
    "raw,expected",
    [
        ("Power", "POWER"),
        ("Fan_power", "POWER"),
        ("POWERToggle", "POWER"),
        ("On", "POWER_ON"),
        ("ON_Speed", "POWER_ON"),
        ("Off", "POWER_OFF"),
        ("Speed", "FAN_SPEED"),
        ("Fan_speed", "FAN_SPEED"),
        ("Fan", "FAN_SPEED"),
        ("Speed_up", "FAN_SPEED_UP"),
        ("Speed+", "FAN_SPEED_UP"),
        ("Speedup", "FAN_SPEED_UP"),
        ("Fan_up", "FAN_SPEED_UP"),
        ("FanPower+", "FAN_SPEED_UP"),
        ("StrengthUp", "FAN_SPEED_UP"),
        ("Faster", "FAN_SPEED_UP"),
        ("Up", "FAN_SPEED_UP"),
        ("Increase", "FAN_SPEED_UP"),
        ("Speed_down", "FAN_SPEED_DOWN"),
        ("Speed-", "FAN_SPEED_DOWN"),
        ("Speeddwn", "FAN_SPEED_DOWN"),
        ("Fan_dn", "FAN_SPEED_DOWN"),
        ("Slower", "FAN_SPEED_DOWN"),
        ("Minus", "FAN_SPEED_DOWN"),
        ("Osc", "FAN_OSC"),
        ("Oscillate", "FAN_OSC"),
        ("Oscillation", "FAN_OSC"),
        ("Oscilate", "FAN_OSC"),
        ("Swing", "FAN_OSC"),
        ("Rotate", "FAN_OSC"),
        ("Rotation", "FAN_OSC"),
        ("Spin", "FAN_OSC"),
        ("Turn", "FAN_OSC"),
        ("Timer", "FAN_TIMER"),
        ("Timer+", "FAN_TIMER_UP"),
        ("Timerup", "FAN_TIMER_UP"),
        ("Time_up", "FAN_TIMER_UP"),
        ("Timer-", "FAN_TIMER_DOWN"),
        ("Timerdwn", "FAN_TIMER_DOWN"),
        ("Time_down", "FAN_TIMER_DOWN"),
        ("Mode", "FAN_MODE"),
        ("Breeze", "FAN_MODE"),
        ("Wind", "FAN_MODE"),
        ("Natural", "FAN_MODE"),
        ("Night", "FAN_SLEEP"),
        ("Sleep", "FAN_SLEEP"),
        ("Night_mode", "FAN_SLEEP"),
        ("Light", "FAN_LIGHT"),
        ("Lamp", "FAN_LIGHT"),
        ("Auto", None),
        ("Ionizer", None),
        ("Speed 1", None),
        ("Mute", None),
    ],
)
def test_fan_keys(raw, expected):
    assert canonical_key(raw, "fan") == expected


@pytest.mark.parametrize(
    "raw,expected",
    [
        ("Power", "POWER"),
        ("On/Off", "POWER"),
        ("Power_box", "POWER"),
        ("Vol+", "VOL_UP"),
        ("Ch-", "CH_DOWN"),
        ("Up Channel", "CH_UP"),
        ("V_down", "VOL_DOWN"),
        ("2/abc", "DIGIT_2"),
        ("Ok", "OK"),
        ("Guide", "GUIDE"),
        ("EPG", "GUIDE"),
        ("Play", "PLAY"),
        ("Pause", "PAUSE"),
        ("Play/Pause", "PLAY_PAUSE"),
        ("Play_pause", "PLAY_PAUSE"),
        ("Stop", "STOP"),
        ("Rec", "REC"),
        ("Record", "REC"),
        ("Rewind", "REWIND"),
        ("Rwd", "REWIND"),
        ("Rew", "REWIND"),
        ("Fwd", "FORWARD"),
        ("FF", "FORWARD"),
        ("Fast_forward", "FORWARD"),
        ("Fav", "FAV"),
        ("Favorite", "FAV"),
        ("Text", "TEXT"),
        ("Txt", "TEXT"),
        ("Ttx", "TEXT"),
        ("Audio", "AUDIO"),
        ("Subtitle", "SUBTITLE"),
        ("Sub", "SUBTITLE"),
        ("Red", "RED"),
        ("Next", "X:Next"),
        ("Tv/Radio", None),
    ],
)
def test_box_keys(raw, expected):
    assert canonical_key(raw, "box") == expected


@pytest.mark.parametrize("raw", ["Guide", "Play", "Stop", "Rec", "Fav", "Text", "On/Off", "2/abc", "Speed"])
def test_tv_mapping_unchanged_by_category_tables(raw):
    assert canonical_key(raw) == canonical_key(raw, "tv")
    assert canonical_key(raw) is None or canonical_key(raw).startswith("X:")
