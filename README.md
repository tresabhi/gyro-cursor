# Gyro Cursor <img src="icons/readme-icon.svg" width="90" height="90" align="right">

## Bill of Materials

Prices up to date as of Nov 4 2026

### Required Components

| Name                                             | Description                                                           | Price  |
| ------------------------------------------------ | --------------------------------------------------------------------- | ------ |
| Adafruit ESP32-S3 Feather (4MB Flash, 2MB PSRAM) | The main controller                                                   | $17.50 |
| Adafruit USB Host FeatherWing                    | Extends the controller with a USB port                                | $14.95 |
| FeatherWing Doubler                              | A breadboard like solution to conjoin the controller nad the USB host | $7.50  |
| Elgato Stream Deck Pedal                         | Foot switches to switch between cursor modes                          | $79.99 |

### Optional Accessories

| Name                           | Description                                                                                                                                                                 | Price |
| ------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----- |
| SUNGUY Right Angle USB C Cable | You may want to use the Elgato Stream Deck rotated 180° from what's advertised, in which case a right angle USB C cable would stop you from stepping on the cable too often | $9.59 |
| Adafruit USB C to USB C        | You will need a USB C to USB C cable to interface with the controller and you can get one directly from Adafruit's website                                                  | $9.95 |

## Setup

Gyro Cursor has two parts:

- **Server** (`packages/server`): CircuitPython code for the ESP32-S3. It reads the pedal over USB and hosts a Wi-Fi access point that sends pedal presses to the watch.
- **App** (`packages/app`): a Wear OS app. It turns the watch's gyroscope into mouse movement and acts as a Bluetooth mouse for your computer.

### 1. Assemble the hardware

1. Solder headers onto the ESP32-S3 Feather and the USB Host FeatherWing.
2. Plug both into the FeatherWing Doubler. Leave the USB Host FeatherWing's jumpers at their defaults (chip select on `D10`, IRQ on `D9`).
3. Plug the Stream Deck Pedal into the USB Host FeatherWing's USB port.

### 2. Flash CircuitPython

1. Install a recent [CircuitPython for the ESP32-S3 Feather (4MB Flash, 2MB PSRAM)](https://circuitpython.org/board/adafruit_feather_esp32s3_4mbflash_2mbpsram/) by following the instructions on that page.
2. Connect the Feather to your computer over USB C. It should mount as a drive named `CIRCUITPY`.

No extra libraries are needed: the server only uses modules built into CircuitPython.

### 3. Configure and upload the server

1. Make the scripts executable:

   ```sh
   sh scripts/setup.sh
   ```

2. Create your config from the template, then edit it. At the very least, change `SERVER_PASSWORD` (8 characters or more):

   ```sh
   cp packages/server/config.template.py packages/server/config.py
   ```

   The template explains every setting, including which pedal does what. `config.py` is git-ignored.

3. Upload the server to the board:

   ```sh
   ./scripts/upload.sh
   ```

   The script looks for `CIRCUITPY` in the usual mount points. If yours is somewhere else, pass its path: `./scripts/upload.sh /path/to/CIRCUITPY`.

4. Optionally, watch the board's serial output (needs [`tio`](https://github.com/tio/tio)):

   ```sh
   ./scripts/serial.sh
   ```

   You should see the access point start and `Listening to` followed by the pedal's name.

While the server runs, it picks up edits to `config.py` on the board within a second. Changing `SERVER_SSID` or `SERVER_PASSWORD` restarts the board.

### 4. Install the app on your watch

Either download the `debug` APK from the latest run of the [App workflow](../../actions/workflows/app.yaml), or build it yourself with Android Studio or the Android SDK.

1. Enable developer options and ADB debugging (wireless debugging works) on the watch, then connect to it with `adb`.
2. Build and install from `packages/app`:

   ```sh
   cd packages/app
   ./gradlew :app:installRelease
   ```

   Prefer the release build: the debug build is noticeably janky on watches. The release build is signed with the debug key, so it installs the same way. To install a downloaded APK instead, run `adb install app-debug.apk`.

### 5. Connect everything

1. On the watch, open Wi-Fi settings and join the board's access point (`Gyro Cursor` by default) with the password from `config.py`. Tapping the **Pedals** card in the app opens Wi-Fi settings. The watch may warn that the network has no internet; stay connected anyway.
2. Open the Gyro Cursor app and grant the Bluetooth permissions it asks for.
3. On your computer, open Bluetooth settings so the computer is discoverable.
4. In the app, scroll to **Devices** and tap your computer. Accept the pairing request on both sides.

Once **Bluetooth HID** and **Pedals** both show as connected, move your wrist to move the cursor. With the default config, the middle pedal left-clicks, the right pedal right-clicks, holding the left pedal scrolls, and pressing left and right together turns the cursor on or off.

If the cursor moves the wrong way for how you wear the watch, tap **Settings** in the app. It shows the watch's x, y and z axes and lets you pick which one drives cursor x, cursor y and scrolling, and reverse each direction. These settings are saved on the watch.

### Status light

The NeoPixel on the ESP32-S3 Feather shows what the server is doing:

| Light           | Meaning                                                             |
| --------------- | ------------------------------------------------------------------- |
| Blinking green  | The server is running and waiting for the watch to connect          |
| Solid green     | The watch is connected                                              |
| Solid yellow    | `config.py` was just reloaded without problems (lasts 2 seconds)    |
| Blinking red    | `config.py` has an error; check the serial output                   |
| Solid red       | The server crashed; check the serial output                         |
| Off             | The board is starting up, or the server isn't running               |

After the yellow, the light goes back to blinking or solid green.

The USB Host FeatherWing has a green light of its own. It only shows that the board has power, and stays on no matter what the server is doing, so it's safe to ignore.

Blinking red means `config.py` is missing, won't run, or has a missing or bad setting. None of it is applied, and the server stops working until you save a good `config.py`: the cursor turns off, held clicks are let go, and the pedals do nothing. If this happens at startup, the board doesn't even start its access point. Once `config.py` is fixed, the light turns yellow and everything picks up where it left off.

Solid red stays on until the board restarts. Fix the error, then save any file on `CIRCUITPY` (or run `./scripts/upload.sh`) to restart it.

### Reconnecting to Wi-Fi

You only join the board's access point by hand once. Wear OS won't auto-join it again on its own: because it has no internet, Android blocks auto-join for it, and apps can't tell Android to use a saved network. So the app remembers the network itself:

- **Saving:** whenever the app reaches the server, the server sends it the access point's SSID and password, and the app saves them on the watch. This happens on every connection to the server, and again each time the app is launched or brought back to the front while the server is connected.
- **Joining:** each time the app is launched or brought back to the front while the watch isn't on Wi-Fi, it asks Android to join the saved access point. The first time, the watch asks you to allow Gyro Cursor to connect to it. After that, it connects without asking. While the app is running, Android rejoins on its own if the connection drops.
- **Server connection:** as soon as the watch is on the access point, whether the app joined it or you did, the app connects to the server and retries every second until it gets through.

If you change `SERVER_SSID` or `SERVER_PASSWORD`, join the new network by hand once and the app saves the new credentials.
