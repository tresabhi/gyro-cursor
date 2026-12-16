import time

import supervisor

import src.config_loader
import src.modes
import src.pedals
import src.socket_server
import src.usb_host
import src.wifi

# Seconds between checks for an edited config.py.
CONFIG_POLL_INTERVAL = 1

src.wifi.init()
src.socket_server.init()
src.usb_host.init()

next_config_poll = time.monotonic() + CONFIG_POLL_INTERVAL


def reload_config():
    previous = src.config_loader.poll()

    if previous is None:
        return

    changed = [
        key for key in src.config_loader.KEYS
        if previous[key] != getattr(src.config_loader, key)
    ]

    if not changed:
        return

    print(f"config.py changed: {', '.join(changed)}")

    if any(key in src.config_loader.RESTART_KEYS for key in changed):
        print("Restarting to apply the new Wi-Fi settings")
        supervisor.reload()

    try:
        messages = src.modes.reconfigure()
    except ValueError as error:
        print(f"WARNING: config.py not applied: {error}")
        src.config_loader.apply(previous)
        return

    for line in messages:
        src.socket_server.send(line)


while True:
    if time.monotonic() >= next_config_poll:
        next_config_poll = time.monotonic() + CONFIG_POLL_INTERVAL
        reload_config()

    if src.socket_server.poll():
        # Bring a fresh client up to date.
        src.socket_server.send(src.wifi.credentials_message())

        for line in src.modes.sync_messages():
            src.socket_server.send(line)

    report = src.usb_host.poll()

    if report is not None:
        for index, pressed in src.pedals.update(report):
            for line in src.modes.handle(index, pressed):
                src.socket_server.send(line)
