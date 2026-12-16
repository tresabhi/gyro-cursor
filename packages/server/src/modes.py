# Turns raw pedal changes into what the watch should do. Which pedals do what
# comes from config.py, where every binding is one of:
#   "middle"                   one pedal
#   ("left", "right")          a chord: all of these held together
#   ["middle", ("left", "right")]  alternatives: any one of them
#   None or []                 unbound
# Three actions:
#   LEFT_CLICK_PEDAL / RIGHT_CLICK_PEDAL: hold the mouse button down, as
#     LEFT_CLICK_METHOD / RIGHT_CLICK_METHOD say
#   SCROLL_PEDAL:  scroll instead of moving the cursor, as SCROLL_METHOD says
#   DISABLE_PEDALS: turn the cursor off, as DISABLE_METHOD says
# where a method is one of:
#   "toggle"         flip on/off each time the binding becomes active
#   "when_holding"   on while the binding is active
#   "when_released"  on unless the binding is active
# Once a chord is complete, its pedals belong to it until all of them are
# back up, so a chord never leaks into a smaller binding sharing its pedals.

import src.config_loader

# Stream Deck Pedal: 0 = left, 1 = middle, 2 = right
PEDAL_INDICES = {"left": 0, "middle": 1, "right": 2}

# What the watch expects in "pedal <id> <0|1>": 1 = left click, 2 = right click.
LEFT_CLICK_ID = 1
RIGHT_CLICK_ID = 2

METHODS = src.config_loader.METHODS


def _pedal_index(name):
    if name not in PEDAL_INDICES:
        raise ValueError(
            f"Unknown pedal {name!r}; use one of {list(PEDAL_INDICES)}"
        )

    return PEDAL_INDICES[name]


def _combo(value):
    """A pedal name or a tuple of them -> tuple of pedal indices."""

    if isinstance(value, str):
        return (_pedal_index(value),)

    if isinstance(value, tuple) and len(value) > 0:
        return tuple(_pedal_index(name) for name in value)

    raise ValueError(
        f"Bad pedal binding {value!r}; use a name or a tuple of names"
    )


def _binding(value):
    """A config value -> list of combos, any of which triggers the action."""

    if value is None:
        return []

    if isinstance(value, list):
        return [_combo(item) for item in value]

    return [_combo(value)]


class _Switch:
    """An on/off state driven by a binding and a method."""

    def __init__(self, name, combos, method):
        if method not in METHODS:
            raise ValueError(
                f"Unknown {name} {method!r}; use one of {list(METHODS)}"
            )

        self.combos = combos
        self.method = method
        # Whether "toggle" has it on; the other methods ignore this.
        self.toggled_on = False
        # Whether each combo was active last time, to toggle on the edge.
        self.was = []

    def keep_state(self, old):
        """Carries the toggled state over from the switch this replaces, and
        treats pedals already held as old news so they don't toggle."""

        if old is not None:
            self.toggled_on = old.toggled_on

        self.was = [_active(c) for c in self.combos]

    def update(self):
        for n, combo in enumerate(self.combos):
            now = _active(combo)

            if now and not self.was[n] and self.method == "toggle":
                self.toggled_on = not self.toggled_on

            self.was[n] = now

    def on(self):
        if self.method == "when_holding":
            return _any_active(self.combos)

        if self.method == "when_released":
            return not _any_active(self.combos)

        return self.toggled_on


_scroll = None
_disable = None
# Wire id -> switch for each click.
_clicks = {}
# Every multi-pedal combo, so we can tell when one claims its pedals.
_chords = []


def _configure():
    """Rebuilds the bindings from src.config_loader. Raises ValueError, before
    changing anything, if a value is bad."""

    global _scroll, _disable, _clicks, _chords

    scroll = _Switch(
        "SCROLL_METHOD",
        _binding(src.config_loader.SCROLL_PEDAL),
        src.config_loader.SCROLL_METHOD,
    )
    disable = _Switch(
        "DISABLE_METHOD",
        _binding(src.config_loader.DISABLE_PEDALS),
        src.config_loader.DISABLE_METHOD,
    )
    clicks = {
        LEFT_CLICK_ID: _Switch(
            "LEFT_CLICK_METHOD",
            _binding(src.config_loader.LEFT_CLICK_PEDAL),
            src.config_loader.LEFT_CLICK_METHOD,
        ),
        RIGHT_CLICK_ID: _Switch(
            "RIGHT_CLICK_METHOD",
            _binding(src.config_loader.RIGHT_CLICK_PEDAL),
            src.config_loader.RIGHT_CLICK_METHOD,
        ),
    }
    chords = []

    for switch in [scroll, disable] + list(clicks.values()):
        for c in switch.combos:
            if len(c) > 1 and c not in chords:
                chords.append(c)

    _latched.clear()
    scroll.keep_state(_scroll)
    disable.keep_state(_disable)

    for click_id, switch in clicks.items():
        switch.keep_state(_clicks.get(click_id))

    _scroll, _disable, _clicks, _chords = scroll, disable, clicks, chords


_held = [False] * len(PEDAL_INDICES)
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
    if _disable.on():
        return "off"

    if _scroll.on():
        return "scroll"

    return "cursor"


_configure()

for _click_id, _switch in _clicks.items():
    _sent[_click_id] = _switch.on()


def _mode_message():
    return f"mode {current()}"


def _click_message(click_id, pressed):
    return f"pedal {click_id} {1 if pressed else 0}"


def sync_messages():
    """Everything a freshly connected watch needs to match our state."""

    messages = [
        f"click_freeze {round(src.config_loader.CLICK_FREEZE * 1000)}",
        _mode_message(),
    ]

    for click_id in _clicks:
        messages.append(_click_message(click_id, _sent[click_id]))

    return messages


def hold(index, pressed):
    """Tracks a pedal change without acting on it, for while the server is
    halted, so held pedals aren't mistaken for fresh presses later."""

    _held[index] = pressed


def halt_messages():
    """Lets go of every click and turns the cursor off."""

    messages = []

    for click_id in _clicks:
        if _sent[click_id]:
            _sent[click_id] = False
            messages.append(_click_message(click_id, False))

    messages.append("mode off")

    return messages


def handle(index, pressed):
    """Applies one pedal change and returns the messages to send."""

    before = current()
    messages = []

    _held[index] = pressed

    # Release chords once all their pedals are up, then latch new ones.
    _latched[:] = [c for c in _latched if any(_held[i] for i in c)]

    for chord in _chords:
        if chord not in _latched and all(_held[i] for i in chord):
            _latched.append(chord)

    _scroll.update()
    _disable.update()

    for click_id, switch in _clicks.items():
        switch.update()
        want = switch.on()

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

    for click_id, switch in _clicks.items():
        _sent[click_id] = switch.on()

    return sync_messages()
