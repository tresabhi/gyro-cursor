# Turns raw pedal changes into what the watch should do. Which pedals do what
# comes from config.py, where every binding is one of:
#   "middle"                   one pedal
#   ("left", "right")          a chord: all of these held together
#   ["middle", ("left", "right")]  alternatives: any one of them
#   None or []                 unbound
# Three actions:
#   LEFT_CLICK_PEDAL / RIGHT_CLICK_PEDAL: mouse button held while active
#   SCROLL_PEDAL:  scroll instead of moving the cursor while active
#   TOGGLE_PEDALS: turn the cursor on/off each time it becomes active
# Once a chord is complete, its pedals belong to it until all of them are
# back up, so a chord never leaks into a smaller binding sharing its pedals.

import src.config_loader

# Stream Deck Pedal: 0 = left, 1 = middle, 2 = right
PEDAL_INDICES = {"left": 0, "middle": 1, "right": 2}

# What the watch expects in "pedal <id> <0|1>": 1 = left click, 2 = right click.
LEFT_CLICK_ID = 1
RIGHT_CLICK_ID = 2


def _pedal_index(name):
    if name not in PEDAL_INDICES:
        raise ValueError(f"Unknown pedal {name!r}; use one of {list(PEDAL_INDICES)}")

    return PEDAL_INDICES[name]


def _combo(value):
    """A pedal name or a tuple of them -> tuple of pedal indices."""

    if isinstance(value, str):
        return (_pedal_index(value),)

    if isinstance(value, tuple) and len(value) > 0:
        return tuple(_pedal_index(name) for name in value)

    raise ValueError(f"Bad pedal binding {value!r}; use a name or a tuple of names")


def _binding(value):
    """A config value -> list of combos, any of which triggers the action."""

    if value is None:
        return []

    if isinstance(value, list):
        return [_combo(item) for item in value]

    return [_combo(value)]


AXES = ("+x", "-x", "+y", "-y", "+z", "-z")


def _axis(name):
    value = getattr(src.config_loader, name)

    if value not in AXES:
        raise ValueError(f"Bad {name} {value!r}; use one of {list(AXES)}")

    return value


_scroll = []
_toggle = []
# Wire id -> combos for each click.
_clicks = {}
_axes = ()
# Every multi-pedal combo, so we can tell when one claims its pedals.
_chords = []
# Whether each toggle combo was active last time, to toggle on the edge.
_toggle_was = []


def _configure():
    """Rebuilds the bindings from src.config_loader. Raises ValueError, before
    changing anything, if a value is bad."""

    global _scroll, _toggle, _clicks, _axes, _chords, _toggle_was

    scroll = _binding(src.config_loader.SCROLL_PEDAL)
    toggle = _binding(src.config_loader.TOGGLE_PEDALS)
    clicks = {
        LEFT_CLICK_ID: _binding(src.config_loader.LEFT_CLICK_PEDAL),
        RIGHT_CLICK_ID: _binding(src.config_loader.RIGHT_CLICK_PEDAL),
    }
    axes = (_axis("CURSOR_X_AXIS"), _axis("CURSOR_Y_AXIS"), _axis("SCROLL_AXIS"))
    chords = []

    for combos in [scroll, toggle] + list(clicks.values()):
        for c in combos:
            if len(c) > 1 and c not in chords:
                chords.append(c)

    _scroll, _toggle, _clicks, _axes, _chords = scroll, toggle, clicks, axes, chords
    _latched.clear()
    # Pedals already held shouldn't toggle just because the binding changed.
    _toggle_was = [_active(c) for c in _toggle]


_held = [False] * len(PEDAL_INDICES)
_enabled = True
# Chords that went down together and still have a pedal held.
_latched = []
# Wire id -> whether the watch was told that click is down.
_sent = {LEFT_CLICK_ID: False, RIGHT_CLICK_ID: False}


def _active(combo):
    if not all(_held[i] for i in combo):
        return False

    # A latched chord overlapping this combo but not inside it owns the pedals.
    for chord in _latched:
        overlaps = any(i in combo for i in chord)
        inside = all(i in combo for i in chord)

        if overlaps and not inside:
            return False

    return True


def _any_active(combos):
    return any(_active(c) for c in combos)


def current():
    if not _enabled:
        return "off"

    if _any_active(_scroll):
        return "scroll"

    return "cursor"


_configure()


def _mode_message():
    return f"mode {current()}"


def _click_message(click_id, pressed):
    return f"pedal {click_id} {1 if pressed else 0}"


def sync_messages():
    """Everything a freshly connected watch needs to match our state."""

    messages = [
        f"click_freeze {round(src.config_loader.CLICK_FREEZE * 1000)}",
        "axes " + " ".join(_axes),
        _mode_message(),
    ]

    for click_id in _clicks:
        messages.append(_click_message(click_id, _sent[click_id]))

    return messages


def handle(index, pressed):
    """Applies one pedal change and returns the messages to send."""

    global _enabled

    before = current()
    messages = []

    _held[index] = pressed

    # Release chords once all their pedals are up, then latch new ones.
    _latched[:] = [c for c in _latched if any(_held[i] for i in c)]

    for chord in _chords:
        if chord not in _latched and all(_held[i] for i in chord):
            _latched.append(chord)

    for n, combo in enumerate(_toggle):
        now = _active(combo)

        if now and not _toggle_was[n]:
            _enabled = not _enabled

        _toggle_was[n] = now

    for click_id, combos in _clicks.items():
        want = _any_active(combos)

        if want != _sent[click_id]:
            _sent[click_id] = want
            messages.append(_click_message(click_id, want))

    if current() != before:
        print(f"Mode: {current()}")
        messages.append(_mode_message())

    return messages


def reconfigure():
    """Picks up changed bindings from src.config_loader and returns the
    messages that bring the watch up to date. Raises ValueError, keeping the
    old bindings, if a value is bad."""

    _configure()

    for click_id, combos in _clicks.items():
        _sent[click_id] = _any_active(combos)

    return sync_messages()
