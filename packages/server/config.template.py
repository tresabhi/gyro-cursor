# Copy this file to config.py and edit it. config.py is git-ignored.
# Edits to config.py are picked up within a second while the server is running,
# no restart needed. SERVER_SSID, SERVER_PASSWORD and SERVER_PORT restart the
# board when they change; the IP timeout settings only matter at startup.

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

# seconds the cursor stays still after a click, so it doesn't turn into a drag
CLICK_FREEZE = 0.125

# Which of the watch's rotation axes drives each motion: "+x", "-x", "+y",
# "-y", "+z" or "-z". Rotating the positive way (counterclockwise looking down
# that axis) moves the cursor right / down, or scrolls up. Flip the sign to
# invert a direction.
# See standard coordinate axis on StackOverflow:
# https://stackoverflow.com/q/32987348/12294756
CURSOR_X_AXIS = "-z"
CURSOR_Y_AXIS = "-x"
SCROLL_AXIS = "+x"
