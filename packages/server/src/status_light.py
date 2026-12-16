import time

import board
import digitalio
import neopixel_write

# Peak brightness of each channel, out of 255. The NeoPixel is blinding at
# full power.
BRIGHTNESS = 40

GREEN = (0, 1, 0)
YELLOW = (1, 0.6, 0)
RED = (1, 0, 0)

# Green blinks on and off this often while no watch is connected.
CONNECT_BLINK_PERIOD = 1

# Red blinks on and off this often for as long as config.py is bad.
ERROR_BLINK_PERIOD = 0.4

# Seconds yellow stays on after a good config.py.
CONFIG_LOADED_DURATION = 2

_pin = None
_power = None
_last_written = None
_blink_start = 0
_yellow_until = 0
_broken = False


def init():
    global _pin, _power

    # Some boards switch the NeoPixel's power separately; it starts off.
    if hasattr(board, "NEOPIXEL_POWER"):
        _power = digitalio.DigitalInOut(board.NEOPIXEL_POWER)
        _power.switch_to_output(value=True)

    _pin = digitalio.DigitalInOut(board.NEOPIXEL)
    _pin.switch_to_output()


def config_loaded(ok):
    """Solid yellow for a bit after a good config.py; blinking red from a bad
    one until the next good one."""

    global _blink_start, _yellow_until, _broken

    if not ok:
        if not _broken:
            _broken = True
            _blink_start = time.monotonic()

        return

    _broken = False
    _yellow_until = time.monotonic() + CONFIG_LOADED_DURATION


def crashed():
    """Solid red: the server died and is no longer running."""

    _write(RED, True)


def _write(color, on):
    global _last_written

    red, green, blue = (round(channel * BRIGHTNESS) if on else 0 for channel in color)
    grb = bytes((green, red, blue))

    if grb == _last_written:
        return

    _last_written = grb
    neopixel_write.neopixel_write(_pin, bytearray(grb))


def update(watch_connected):
    """Call often: animates the light from the current state."""

    now = time.monotonic()

    if _broken:
        _write(RED, _blink_on(now - _blink_start, ERROR_BLINK_PERIOD))

    elif now < _yellow_until:
        _write(YELLOW, True)

    elif watch_connected:
        _write(GREEN, True)

    else:
        _write(GREEN, _blink_on(now, CONNECT_BLINK_PERIOD))


def _blink_on(elapsed, period):
    return elapsed % period < period / 2
