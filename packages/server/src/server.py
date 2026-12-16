import time

import supervisor

import src.config_loader
import src.modes
import src.pedals
import src.socket_server
import src.status_light
import src.usb_host
import src.wifi

# Seconds between checks for an edited config.py.
CONFIG_POLL_INTERVAL = 1

# Seconds between loops while waiting for a good config.py at startup.
STARTUP_LOOP_INTERVAL = 0.02


def _load_config():
    """Re-reads config.py and applies it to the pedals if it changed. Returns
    None if it hasn't changed, else whether it's good and in effect, and the
    messages that bring the watch up to date."""

    previous = src.config_loader.poll()

    if previous is None:
        return None

    if not src.config_loader.ok:
        return False, []

    changed = [
        key for key in src.config_loader.KEYS
        if previous[key] != getattr(src.config_loader, key)
    ]

    if changed:
        print(f"config.py changed: {', '.join(changed)}")

    try:
        messages = src.modes.reconfigure()

    except ValueError as error:
        print(f"ERROR: {error}")
        src.config_loader.apply(previous)
        src.config_loader.ok = False

        return False, []

    return True, messages


def _wait_for_config():
    """Blinks red, doing nothing else, until config.py is good."""

    next_poll = 0

    while True:
        if time.monotonic() >= next_poll:
            next_poll = time.monotonic() + CONFIG_POLL_INTERVAL
            result = _load_config()

            if result is not None:
                ok, _ = result

                if ok:
                    return

                src.status_light.config_loaded(False)

        src.status_light.update(False)
        time.sleep(STARTUP_LOOP_INTERVAL)


def _send_all(lines):
    for line in lines:
        src.socket_server.send(line)


def run():
    """Waits for a good config.py, starts everything, then serves forever.
    Whenever config.py goes bad, stops working until it's fixed."""

    ok, _ = _load_config()

    # Saving a file to CIRCUITPY restarts the board, so an edit to config.py
    # usually lands here rather than in the reload below.
    reloaded = supervisor.runtime.run_reason == supervisor.RunReason.AUTO_RELOAD

    if not ok:
        src.status_light.config_loaded(False)
        _wait_for_config()
        reloaded = True

    # Only read while starting up, so changing them needs a restart.
    started = {
        key: getattr(src.config_loader, key)
        for key in src.config_loader.RESTART_KEYS
    }

    src.wifi.init()
    src.socket_server.init()
    src.usb_host.init()

    # After starting up, which can take seconds, so the blink isn't missed.
    if reloaded:
        src.status_light.config_loaded(True)

    next_config_poll = time.monotonic() + CONFIG_POLL_INTERVAL

    while True:
        if time.monotonic() >= next_config_poll:
            next_config_poll = time.monotonic() + CONFIG_POLL_INTERVAL
            result = _load_config()

            if result is not None:
                ok, messages = result
                src.status_light.config_loaded(ok)

                if ok:
                    if any(
                        getattr(src.config_loader, key) != value
                        for key, value in started.items()
                    ):
                        print("Restarting to apply the new Wi-Fi settings")
                        supervisor.reload()

                    _send_all(messages)

                else:
                    print("Halted until config.py is fixed")
                    _send_all(src.modes.halt_messages())

        if src.socket_server.poll():
            # Bring a fresh client up to date.
            src.socket_server.send(src.wifi.credentials_message())

            if src.config_loader.ok:
                _send_all(src.modes.sync_messages())
            else:
                _send_all(src.modes.halt_messages())

        report = src.usb_host.poll()

        if report is not None:
            for index, pressed in src.pedals.update(report):
                if src.config_loader.ok:
                    _send_all(src.modes.handle(index, pressed))
                else:
                    src.modes.hold(index, pressed)

        src.status_light.update(src.socket_server.connected())
