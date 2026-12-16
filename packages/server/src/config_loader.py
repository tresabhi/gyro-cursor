KEYS = [
    "SERVER_SSID",
    "SERVER_PASSWORD",
    "SERVER_IP_TIMEOUT",
    "SERVER_IP_POLL_INTERVAL",
    "LEFT_CLICK_PEDAL",
    "LEFT_CLICK_METHOD",
    "RIGHT_CLICK_PEDAL",
    "RIGHT_CLICK_METHOD",
    "SCROLL_PEDAL",
    "SCROLL_METHOD",
    "DISABLE_PEDALS",
    "DISABLE_METHOD",
    "CLICK_FREEZE",
]

# Only read while starting up, so changing them needs a restart.
RESTART_KEYS = {"SERVER_SSID", "SERVER_PASSWORD"}

CONFIG_PATH = "/config.py"

PEDAL_NAMES = ("left", "middle", "right")
METHODS = ("toggle", "when_holding", "when_released")

PEDAL_KEYS = {
    "LEFT_CLICK_PEDAL",
    "RIGHT_CLICK_PEDAL",
    "SCROLL_PEDAL",
    "DISABLE_PEDALS",
}
METHOD_KEYS = {
    "LEFT_CLICK_METHOD",
    "RIGHT_CLICK_METHOD",
    "SCROLL_METHOD",
    "DISABLE_METHOD",
}

_defaults = {}

with open("/config.template.py") as f:
    exec(f.read(), _defaults)


def _read_source():
    try:
        with open(CONFIG_PATH) as f:
            return f.read()

    except OSError:
        return None


def _clean(value):
    """Strips stray whitespace and case off every string, so "When_Holding "
    still means "when_holding"."""

    if isinstance(value, str):
        return value.strip().lower()

    if isinstance(value, tuple):
        return tuple(_clean(item) for item in value)

    if isinstance(value, list):
        return [_clean(item) for item in value]

    return value


def _check_combo(value):
    if isinstance(value, str):
        names = (value,)

    elif isinstance(value, tuple) and len(value) > 0:
        names = value

    else:
        raise ValueError("use a pedal name or a tuple of them")

    for name in names:
        if name not in PEDAL_NAMES:
            raise ValueError(
                f"unknown pedal {name!r}; use one of {list(PEDAL_NAMES)}"
            )


def _check_binding(value):
    if value is None:
        return

    if isinstance(value, list):
        for item in value:
            _check_combo(item)

        return

    _check_combo(value)


def _check_number(value, minimum, inclusive):
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        raise ValueError("use a number")

    if value < minimum or (value == minimum and not inclusive):
        sign = ">=" if inclusive else ">"
        raise ValueError(f"use a number {sign} {minimum}")


def _check(key, value):
    """Raises ValueError, saying what is wrong, if value can't go in key."""

    if key in PEDAL_KEYS:
        _check_binding(value)

    elif key in METHOD_KEYS:
        if value not in METHODS:
            raise ValueError(f"use one of {list(METHODS)}")

    elif key == "SERVER_SSID":
        if not isinstance(value, str) or not 1 <= len(value) <= 32:
            raise ValueError("use text of 1 to 32 characters")

    elif key == "SERVER_PASSWORD":
        if not isinstance(value, str) or not 8 <= len(value) <= 63:
            raise ValueError("use text of 8 to 63 characters")

    elif key == "CLICK_FREEZE":
        _check_number(value, 0, True)

    else:
        _check_number(value, 0, False)


def _parse(source):
    """config.py's text -> every key's value. Raises ValueError, listing every
    problem, if the file is missing, won't run, or has a missing or bad key."""

    if source is None:
        raise ValueError(
            "config.py not found; copy config.template.py to config.py"
        )

    loaded = {}

    try:
        exec(source, loaded)

    except Exception as error:
        raise ValueError(f"config.py won't run: {error!r}")

    values = {}
    problems = []

    for key in KEYS:
        if key not in loaded:
            problems.append(f"{key} is missing")
            continue

        value = loaded[key]

        # Names are matched loosely; Wi-Fi credentials are taken as written.
        if key in PEDAL_KEYS or key in METHOD_KEYS:
            value = _clean(value)

        try:
            _check(key, value)

        except ValueError as error:
            problems.append(f"bad {key} {loaded[key]!r}: {error}")
            continue

        values[key] = value

    if problems:
        raise ValueError("; ".join(problems))

    return values


def current():
    return {key: globals()[key] for key in KEYS}


def apply(values):
    for key in KEYS:
        globals()[key] = values[key]


# Placeholders until config.py loads, so importers can see every key.
apply({key: _defaults[key] for key in KEYS})
del _defaults

# Whether the last read of config.py was good and is in effect.
ok = False

# Nothing read yet, so the first poll always reports a change.
_source = object()


def poll():
    """Re-reads config.py. Returns None if it hasn't changed. Otherwise sets
    ok, applies the new values if they're good, and returns the values that
    were in effect before, so a caller that rejects the new ones can put them
    back with apply() and set ok to False."""

    global _source, ok

    source = _read_source()

    if source == _source:
        return None

    _source = source
    previous = current()

    try:
        values = _parse(source)

    except ValueError as error:
        print(f"ERROR: {error}")
        ok = False

        return previous

    apply(values)
    ok = True

    return previous
