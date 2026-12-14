# Copy this file to config.py and edit it. config.py is git-ignored.

SERVER_SSID = "Gyro Cursor"
SERVER_PASSWORD = "applesauce"  # must be at least 8 characters
SERVER_IP_TIMEOUT = 5  # seconds to wait for the access point's IP
SERVER_IP_POLL_INTERVAL = 0.1  # seconds between checks for the access point's IP
SERVER_PORT = 5000  # TCP port the app connects to

# Pedals are named "left", "middle" or "right". Each binding below can be:
#   "middle"                       one pedal
#   ("left", "right")              a chord: all of them held together
#   ["middle", ("left", "right")]  alternatives: any one of them
#   None                           unbound
# A complete chord owns its pedals until they're all back up, so it never also
# triggers a smaller binding that shares a pedal with it.
LEFT_CLICK_PEDAL = "middle"  # held down = left mouse button held down
RIGHT_CLICK_PEDAL = "right"  # held down = right mouse button held down
SCROLL_PEDAL = "left"  # hold to scroll instead of moving the cursor
TOGGLE_PEDALS = ("left", "right")  # turns the cursor on/off each time it goes down

CLICK_FREEZE = (
    0.25  # seconds the cursor stays still after a click, so it doesn't turn into a drag
)
