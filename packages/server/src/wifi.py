import time

import wifi

import src.config_loader


def init():
    wifi.radio.start_ap(
        src.config_loader.SERVER_SSID, src.config_loader.SERVER_PASSWORD
    )

    print(f"Access point {src.config_loader.SERVER_SSID!r} started")

    deadline = time.monotonic() + src.config_loader.SERVER_IP_TIMEOUT

    while wifi.radio.ipv4_address_ap is None and time.monotonic() < deadline:
        time.sleep(src.config_loader.SERVER_IP_POLL_INTERVAL)

    print(f"IP: {wifi.radio.ipv4_address_ap}")


def _hex(text):
    return "".join("{:02x}".format(byte) for byte in text.encode())


def credentials_message():
    """Tells the app how to rejoin this access point on its own next time.
    Hex keeps spaces in the SSID or password from breaking the line format."""

    return (
        f"wifi {_hex(src.config_loader.SERVER_SSID)} "
        f"{_hex(src.config_loader.SERVER_PASSWORD)}"
    )
