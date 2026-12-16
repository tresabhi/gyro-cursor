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

_defaults = {}

with open("/config.template.py") as f:
    exec(f.read(), _defaults)


def _read_source():
    try:
        with open(CONFIG_PATH) as f:
            return f.read()

    except OSError:
        return None


def _parse(source):
    """config.py's text -> every key's value, falling back to the defaults."""

    if source is None:
        print(
            "WARNING: config.py not found; using defaults. "
            "Copy config.template.py to config.py."
        )

        return {key: _defaults[key] for key in KEYS}

    loaded = {}
    exec(source, loaded)
    values = {}

    for key in KEYS:
        if key in loaded:
            values[key] = loaded[key]

        else:
            print(f"WARNING: {key} missing from config.py; using default.")

            values[key] = _defaults[key]

    return values


def current():
    return {key: globals()[key] for key in KEYS}


def apply(values):
    for key in KEYS:
        globals()[key] = values[key]


_source = _read_source()
apply(_parse(_source))


def poll():
    """Re-reads config.py. Returns None if it hasn't changed, else the values
    that were in effect before, so a caller that rejects the new ones can put
    them back with apply()."""

    global _source

    source = _read_source()

    if source == _source:
        return None

    _source = source

    try:
        values = _parse(source)

    except Exception as error:
        print(f"WARNING: config.py not reloaded: {error!r}")

        return None

    previous = current()
    apply(values)

    return previous
