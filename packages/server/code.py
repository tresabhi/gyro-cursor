import time
import traceback

import src.status_light

src.status_light.init()

try:
    # Imported here so a crash while loading config.py also lights up red.
    import src.server

    src.server.run()

except Exception as error:
    traceback.print_exception(error)
    print("Server crashed; fix the error and save a file to restart")
    src.status_light.crashed()

    while True:
        time.sleep(1)
