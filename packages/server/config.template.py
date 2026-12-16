# Copy this file to config.py and edit it. config.py is git-ignored.
#
# Edits to config.py are picked up within a second while the server is
# running, no restart needed. The exceptions:
#   SERVER_SSID and SERVER_PASSWORD restart the board when they change.
#   SERVER_IP_TIMEOUT and SERVER_IP_POLL_INTERVAL only matter at startup.


# ─── Wi-Fi ───────────────────────────────────────────────────────────────────

SERVER_SSID = "Gyro Cursor"
SERVER_PASSWORD = "applesauce"  # at least 8 characters

SERVER_IP_TIMEOUT = 5  # seconds to wait for the access point's IP
SERVER_IP_POLL_INTERVAL = 0.1  # seconds between checks for that IP


# ─── Pedals ──────────────────────────────────────────────────────────────────
#
# Pedals are named "left", "middle" or "right". Every *_PEDAL(S) setting is
# one of:
#
#   "middle"                       one pedal
#   ("left", "right")              a chord: all of them held together
#   ["middle", ("left", "right")]  alternatives: any one of them
#   None                           unbound
#
# A complete chord owns its pedals until they're all back up, so it never
# also triggers a smaller binding that shares a pedal with it.
#
# Every *_METHOD setting decides how its pedals switch the feature on:
#
#   "toggle"         flips it on/off each time the pedals go down
#   "when_holding"   on while the pedals are held
#   "when_released"  on unless the pedals are held


# Clicking: the mouse button stays down for as long as it is on.

LEFT_CLICK_PEDAL = "middle"
LEFT_CLICK_METHOD = "when_holding"

RIGHT_CLICK_PEDAL = "right"
RIGHT_CLICK_METHOD = "when_holding"


# Scrolling: the watch scrolls instead of moving the cursor.

SCROLL_PEDAL = "left"
SCROLL_METHOD = "when_holding"


# Disabling: the cursor stops moving entirely.

DISABLE_PEDALS = ("left", "right")
DISABLE_METHOD = "when_holding"


# ─── Feel ────────────────────────────────────────────────────────────────────
#
# Seconds the cursor stays still after a click, so it doesn't become a drag

CLICK_FREEZE = 0.125
