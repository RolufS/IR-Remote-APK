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
        ("Start", "POWER"),
        ("POWER POWER", "POWER"),
        ("fan_OFF", "POWER_OFF"),
        ("FAN OFF", "POWER_OFF"),
        ("Speed_cycle", "FAN_SPEED"),
        ("Speed_Step", "FAN_SPEED"),
        ("SPD", "FAN_SPEED"),
        ("SPPED", "FAN_SPEED"),
        ("FAN LEVEL", "FAN_SPEED"),
        ("Increase fan speed", "FAN_SPEED_UP"),
        ("Decrease fan speed", "FAN_SPEED_DOWN"),
        ("Ocilate", "FAN_OSC"),
        ("Osc_Hor", "FAN_OSC"),
        ("Osc_horiz", "FAN_OSC"),
        ("Rotate_Toggle", "FAN_OSC"),
        ("ROTATE <->", "FAN_OSC"),
        ("Natural Breeze", "FAN_MODE"),
        ("Natural_breeze", "FAN_MODE"),
        ("BRZ_MODE", "FAN_MODE"),
        ("Sleep timer", "FAN_SLEEP"),
        ("SILENT NIGHT", "FAN_SLEEP"),
        ("Light_on_off", "FAN_LIGHT"),
        ("Light_POWER", "FAN_LIGHT"),
        ("Speed 1", "FAN_SPEED_LOW"),
        ("Speed1", "FAN_SPEED_LOW"),
        ("Speed_Low", "FAN_SPEED_LOW"),
        ("Fan_low", "FAN_SPEED_LOW"),
        ("Low", "FAN_SPEED_LOW"),
        ("1", "FAN_SPEED_LOW"),
        ("Speed 2", "FAN_SPEED_MID"),
        ("Speed_Med", "FAN_SPEED_MID"),
        ("Speed_Medium", "FAN_SPEED_MID"),
        ("Mid", "FAN_SPEED_MID"),
        ("2", "FAN_SPEED_MID"),
        ("Speed 3", "FAN_SPEED_HIGH"),
        ("Speed_High", "FAN_SPEED_HIGH"),
        ("Fan_high", "FAN_SPEED_HIGH"),
        ("High", "FAN_SPEED_HIGH"),
        ("3", "FAN_SPEED_HIGH"),
        ("Auto", None),
        ("Ionizer", None),
        ("Speed 4", None),
        ("Speed0", None),
        ("Low_mode", None),
        ("Timer_1", None),
        ("Mute", None),
    ],
)
def test_fan_keys(raw, expected):
    assert canonical_key(raw, "fan") == expected


@pytest.mark.parametrize(
    "raw,brand,expected",
    [
        ("Lasko_power", "Lasko", "POWER"),
        ("Lasko_osc", "Lasko", "FAN_OSC"),
        ("Seville Classics speed", "Seville Classics", "FAN_SPEED"),
        ("Lasko_therm", "Lasko", None),
        ("Lasko_power", "Dyson", None),
    ],
)
def test_fan_keys_strip_leading_brand(raw, brand, expected):
    assert canonical_key(raw, "fan", brand) == expected


def test_brand_is_not_stripped_for_tv():
    assert canonical_key("Samsung_power", "tv", "Samsung") == "X:Samsung Power"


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


@pytest.mark.parametrize(
    "raw,expected",
    [
        ("Guide", "X:Guide"),
        ("Play", "X:Play"),
        ("Stop", "X:Stop"),
        ("Rec", "X:Rec"),
        ("Fav", "X:Fav"),
        ("Text", "X:Text"),
        ("On/Off", None),
        ("2/abc", None),
        ("Speed", "X:Speed"),
        ("Fan", "X:Fan"),
        ("Low", "X:Low"),
    ],
)
def test_tv_table_has_no_box_or_fan_rules(raw, expected):
    assert canonical_key(raw, "tv") == expected
