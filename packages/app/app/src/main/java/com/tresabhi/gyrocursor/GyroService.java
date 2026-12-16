package com.tresabhi.gyrocursor;

import static android.bluetooth.BluetoothHidDevice.SUBCLASS1_KEYBOARD;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.annotation.RequiresPermission;
import androidx.core.content.ContextCompat;

import com.tresabhi.gyrocursor.ui.MainUiState;
import com.tresabhi.gyrocursor.ui.Status;
import com.tresabhi.gyrocursor.ui.Tone;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

// Owns the HID registration, gyroscope and pedal link as a foreground
// service, so they keep running with the app in the background or the screen
// off. Android unregisters HID apps less important than a foreground service.
public class GyroService extends Service implements SensorEventListener {

    private static final String TAG = "GyroCursor";

    private static final String CHANNEL_ID = "gyro_service";
    private static final int NOTIFICATION_ID = 1;

    // process-wide so the activity can show it whether or not the service is up
    public static final MainUiState ui = new MainUiState();

    // the running service, or null; main thread only
    private static GyroService instance;

    public static GyroService getInstance() {
        return instance;
    }

    public static void start(Context context) {
        ContextCompat.startForegroundService(context, new Intent(context, GyroService.class));
    }

    private static final int CONNECT_RETRIES_AFTER_BOND = 3;
    private static final long CONNECT_AFTER_BOND_DELAY_MS = 1000;
    private static final long CONNECT_RETRY_DELAY_MS = 2000;

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    // keeps the CPU, and with it the sensor and report loop, running with the
    // screen off while a host is connected
    private PowerManager.WakeLock wakeLock;

    // scroll: tilt (degrees, relative to where scroll started) inside which nothing scrolls

    // click: roll (degrees, relative to where click started) that presses a button, and the
    // smaller roll it must come back inside before the button releases
    private static final double CLICK_PRESS_DEG = 20;
    private static final double CLICK_RELEASE_DEG = 12;

    // Stream Deck Pedal: 0 = left, 1 = middle, 2 = right
    private static final int LEFT_CLICK_PEDAL = 1;
    private static final int RIGHT_CLICK_PEDAL = 2;

    // cursor stays still this long after a button goes down, so a click
    // doesn't turn into an accidental drag; the server overrides it on connect
    private volatile long clickFreezeNs = 250_000_000L;

    // scroll: tilt (degrees, relative to the angle when scroll mode started)
    // inside which nothing scrolls, and how fast it scrolls past that
    private static final double SCROLL_DEADZONE_DEG = 5;

    private enum Mode { OFF, CURSOR, SCROLL }

    private static final byte[] HID_DESCRIPTOR = new byte[]{

            // Report 1 (mouse)

            (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
            (byte) 0x09, (byte) 0x02,       // Usage (Mouse)
            (byte) 0xA1, (byte) 0x01,       // Collection (Application)

            (byte) 0x85, (byte) 0x01,       // Report ID (1)

            (byte) 0x09, (byte) 0x01,       // Usage (Pointer)
            (byte) 0xA1, (byte) 0x00,       // Collection (Physical)

            (byte) 0x05, (byte) 0x09,       // Usage Page (Button)
            (byte) 0x19, (byte) 0x01,       // Usage Minimum (Button 1)
            (byte) 0x29, (byte) 0x03,       // Usage Maximum (Button 3)

            (byte) 0x15, (byte) 0x00,       // Logical Minimum (0)
            (byte) 0x25, (byte) 0x01,       // Logical Maximum (1)

            (byte) 0x95, (byte) 0x03,       // Report Count (3)
            (byte) 0x75, (byte) 0x01,       // Report Size (1)

            (byte) 0x81, (byte) 0x02,       // Input (Data, Variable, Absolute)

            (byte) 0x95, (byte) 0x01,       // Report Count (1)
            (byte) 0x75, (byte) 0x05,       // Report Size (5)

            (byte) 0x81, (byte) 0x03,       // Input (Constant)

            (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)

            (byte) 0x09, (byte) 0x30,       // Usage (X)
            (byte) 0x09, (byte) 0x31,       // Usage (Y)
            (byte) 0x09, (byte) 0x38,       // Usage (Wheel)

            (byte) 0x15, (byte) 0x81,       // Logical Minimum (-127)
            (byte) 0x25, (byte) 0x7F,       // Logical Maximum (127)

            (byte) 0x75, (byte) 0x08,       // Report Size (8)
            (byte) 0x95, (byte) 0x03,       // Report Count (3)

            (byte) 0x81, (byte) 0x06,       // Input (Data, Variable, Relative)

            (byte) 0xC0,                    // End Physical Collection
            (byte) 0xC0,                    // End Mouse Collection


            // Report 2 (keyboard, unused, reserved for legacy keyboard app)

            (byte) 0x05, (byte) 0x01,       // Usage Page (Generic Desktop)
            (byte) 0x09, (byte) 0x06,       // Usage (Keyboard)
            (byte) 0xA1, (byte) 0x01,       // Collection (Application)
            (byte) 0x85, SUBCLASS1_KEYBOARD,// Report ID (SUBCLASS1_KEYBOARD)

            (byte) 0x05, (byte) 0x07,       // Usage Page (Keyboard)

            // Modifier keys
            (byte) 0x19, (byte) 0xE0,
            (byte) 0x29, (byte) 0xE7,

            (byte) 0x15, (byte) 0x00,
            (byte) 0x25, (byte) 0x01,

            (byte) 0x75, (byte) 0x01,
            (byte) 0x95, (byte) 0x08,

            (byte) 0x81, (byte) 0x02,

            // Reserved byte
            (byte) 0x75, (byte) 0x08,
            (byte) 0x95, (byte) 0x01,

            (byte) 0x81, (byte) 0x01,

            // Six keyboard keys
            (byte) 0x19, (byte) 0x00,
            (byte) 0x29, (byte) 0x65,

            (byte) 0x15, (byte) 0x00,
            (byte) 0x25, (byte) 0x65,

            (byte) 0x75, (byte) 0x08,
            (byte) 0x95, (byte) 0x06,

            (byte) 0x81, (byte) 0x00,

            (byte) 0xC0                    // End Keyboard Collection
    };

    // address -> device, for the entries listed in the UI
    private final Map<String, BluetoothDevice> devices = new HashMap<>();
    private boolean bluetoothStarted = false;
    private boolean restartDiscoveryPending = false;
    // main thread: a single inquiry only lasts ~12s, so keep rescanning until
    // the user picks a device, otherwise hosts that turn discoverable later
    // (e.g. GNOME only while its Bluetooth panel is open) are never seen
    private boolean keepScanning = true;
    private BluetoothDevice pendingBondDevice;
    // main thread: the device being paired with or connected to
    private BluetoothDevice connectingDevice;
    // main thread: right after bonding the host is still reading the new
    // device's services and refuses HID until it's done, so retry a few times
    private int connectRetriesLeft = 0;
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothHidDevice hidDeviceProfile;
    private BluetoothDevice targetDevice;
    private volatile boolean hidRegistered = false;
    // device waiting on HID registration before it can connect
    private BluetoothDevice pendingConnectDevice;
    // disconnected by the user; hosts reconnect to bonded HID devices on their
    // own, so refuse it until the user taps it again
    private volatile BluetoothDevice declinedDevice;

    // the host to reconnect to on startup: the last one connected, until the
    // user disconnects from it
    private static final String CONNECTION_PREFS = "connection";
    private static final String LAST_DEVICE_KEY = "last_device";

    private PedalSocketClient pedalSocketClient;

    private SensorManager sensorManager;
    private Sensor gyroscopeSensor;
    private HandlerThread hidThread;
    private Handler hidHandler;

    private long lastMouseUpdateNs = 0L;

    private Vector3 smooth = new Vector3();

    // matches a 165Hz monitor; not a whole number of ms, so the loop schedules
    // against a running deadline instead of a fixed delay
    private static final double MOUSE_INTERVAL_MS = 1000.0 / 165.0;
    private double nextMouseUpdateMs = 0;

    private boolean mouseLoopRunning = false;

    private volatile boolean isLeftDown = false;
    private volatile boolean isRightDown = false;
    // System.nanoTime() of the last button press; 0 when none yet
    private volatile long lastPressNs = 0L;

    // set by the server; only changed on the HID thread
    private volatile Mode mode = Mode.CURSOR;
    // HID thread only: what tapping the mode card returns to from off
    private Mode resumeMode = Mode.CURSOR;
    // HID thread only: tilt since scroll mode started, and leftover
    // fractional wheel ticks
    private double scrollAngleDeg = 0;
    private double scrollTicks = 0;

    // the magnitude matters for this one
    private volatile Vector3 gyroscope_vec = new Vector3();

    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            Log.d(TAG, "HID registration status changed. Registered: " + registered);
            hidRegistered = registered;
            runOnUiThread(() -> {
                showHid(registered ? "registered" : "unregistered", registered ? Tone.GOOD : Tone.BAD);

                if (registered && pendingConnectDevice != null) {
                    BluetoothDevice device = pendingConnectDevice;
                    pendingConnectDevice = null;
                    connectHid(device);
                }
            });
        }

        @Override
        public void onConnectionStateChanged(BluetoothDevice device, int state) {
            Log.d(TAG, "Connection state changed: " + state);
            if (state == BluetoothProfile.STATE_CONNECTED) {
                if (device.equals(declinedDevice)) {
                    Log.d(TAG, "Refusing host-initiated reconnect from " + device.getAddress());
                    hidDeviceProfile.disconnect(device);
                    return;
                }

                targetDevice = device;
                rememberLastDevice(device.getAddress());
                runOnUiThread(() -> {
                    stopScanning();
                    setConnecting(null);
                    ui.setConnectedAddress(device.getAddress());
                    showHid("connected to " + displayName(device), Tone.GOOD);
                });
                startSensors();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (targetDevice != null && targetDevice.equals(device)) {
                    targetDevice = null;
                    stopSensors();
                    runOnUiThread(() -> {
                        ui.setConnectedAddress(null);
                        showHid("disconnected, standby", Tone.BAD);
                        resumeScanning();
                    });
                } else if (targetDevice == null) {
                    // a connection attempt that never got through
                    runOnUiThread(() -> {
                        if (device.equals(connectingDevice) && connectRetriesLeft > 0) {
                            connectRetriesLeft--;
                            showHid("waiting for " + displayName(device) + "...", Tone.PENDING);
                            connectSoon(device, CONNECT_RETRY_DELAY_MS);
                            return;
                        }

                        setConnecting(null);
                        resumeScanning();
                    });
                }
            }
        }
    };

    private final BroadcastReceiver discoveryReceiver = new BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();

            if (action == null) {
                return;
            }

            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);

            switch (action) {
                case BluetoothAdapter.ACTION_DISCOVERY_STARTED:
                    Log.d(TAG, "Discovery started");

                    if (targetDevice == null) {
                        showHid("scanning for devices...", Tone.PENDING);
                    }
                    break;

                case BluetoothAdapter.ACTION_DISCOVERY_FINISHED:
                    Log.d(TAG, "Discovery finished");

                    // cancelDiscovery() is asynchronous, so a rescan requested
                    // mid-scan waits until the old one has actually stopped
                    if (restartDiscoveryPending || (keepScanning && targetDevice == null)) {
                        restartDiscoveryPending = false;
                        startDeviceDiscovery();
                    } else if (targetDevice == null && pendingBondDevice == null) {
                        showHid("scan finished, tap a device to connect", Tone.PENDING);
                    }
                    break;

                case BluetoothDevice.ACTION_FOUND:
                    if (device != null) {
                        // Classic inquiry often reports the device before its
                        // friendly name is known, so the name may be null here
                        // and arrive later through ACTION_NAME_CHANGED
                        Log.d(TAG, "Found: " + device.getAddress() + " name=" + device.getName());
                        addOrUpdateDevice(device);
                    }
                    break;

                case BluetoothDevice.ACTION_NAME_CHANGED:
                    if (device != null) {
                        Log.d(TAG, "Name resolved: " + device.getAddress() + " -> " + device.getName());
                        addOrUpdateDevice(device);
                    }
                    break;

                case BluetoothDevice.ACTION_BOND_STATE_CHANGED:
                    onBondStateChanged(device, intent.getIntExtra(
                            BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.ERROR));
                    break;
            }
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();

        instance = this;

        AxisSettings.load(this);

        getSystemService(NotificationManager.class).createNotificationChannel(new NotificationChannel(
                CHANNEL_ID, "Running in background", NotificationManager.IMPORTANCE_LOW));

        // must be foreground before anything else; the connectedDevice type
        // needs the Bluetooth permissions, which the activity checks first.
        // Android requires a notification, but without POST_NOTIFICATIONS it
        // never shows in the shade
        startForeground(NOTIFICATION_ID, buildNotification(),
                ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);

        PowerManager powerManager = getSystemService(PowerManager.class);
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GyroCursor:hid");
        wakeLock.setReferenceCounted(false);

        sensorManager = (SensorManager) getSystemService(Context.SENSOR_SERVICE);

        gyroscopeSensor = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE);

        hidThread = new HandlerThread("hid-report-thread");
        hidThread.start();
        hidHandler = new Handler(hidThread.getLooper());

        pedalSocketClient = new PedalSocketClient(this, new PedalSocketClient.Listener() {
            @SuppressLint("MissingPermission")
            @Override
            public void onPedalChanged(int index, boolean pressed) {
                Log.d(TAG, "Pedal " + index + (pressed ? " down" : " up"));

                // clicks work in every mode; off only stops the gyro
                if (index == LEFT_CLICK_PEDAL) {
                    if (pressed && !isLeftDown) {
                        lastPressNs = System.nanoTime();
                    }
                    isLeftDown = pressed;
                    hidHandler.post(() -> sendHidReport((byte) 0, (byte) 0));
                } else if (index == RIGHT_CLICK_PEDAL) {
                    if (pressed && !isRightDown) {
                        lastPressNs = System.nanoTime();
                    }
                    isRightDown = pressed;
                    hidHandler.post(() -> sendHidReport((byte) 0, (byte) 0));
                }
            }

            @SuppressLint("MissingPermission")
            @Override
            public void onModeChanged(String name) {
                Mode newMode;

                try {
                    newMode = Mode.valueOf(name.toUpperCase());
                } catch (IllegalArgumentException e) {
                    Log.w(TAG, "Unknown mode: " + name);
                    return;
                }

                hidHandler.post(() -> setMode(newMode));
            }

            @Override
            public void onClickFreezeChanged(long ms) {
                clickFreezeNs = ms * 1_000_000L;
            }

            @SuppressLint("MissingPermission")
            @Override
            public void onConnectionChanged(boolean connected) {
                Log.d(TAG, "Pedal server " + (connected ? "connected" : "disconnected"));

                if (connected) {
                    return;
                }

                // don't leave the button stuck down if the link drops mid-press
                if (isLeftDown || isRightDown) {
                    isLeftDown = false;
                    isRightDown = false;
                    hidHandler.post(() -> sendHidReport((byte) 0, (byte) 0));
                }

                // without the server nothing can leave off or scroll, so fall
                // back to a plain cursor; the server resyncs on reconnect
                hidHandler.post(() -> setMode(Mode.CURSOR));
            }

            @Override
            public void onStatusChanged(PedalSocketClient.Status status) {
                runOnUiThread(() -> showPedalStatus(status));
            }
        });
        pedalSocketClient.start();

        bluetoothAdapter = BluetoothAdapter.getDefaultAdapter();

        if (bluetoothAdapter == null) {
            showHid("Bluetooth not supported", Tone.BAD);
            return;
        }

        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        ContextCompat.registerReceiver(this, discoveryReceiver, filter, ContextCompat.RECEIVER_EXPORTED);

        startBluetooth();
    }

    // runs on every GyroService.start(), which the activity calls each time it
    // comes to the front
    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (hidDeviceProfile != null && !hidRegistered) {
            registerHidApp();
        }

        if (pedalSocketClient != null) {
            pedalSocketClient.onForeground();
        }

        return START_NOT_STICKY;
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void runOnUiThread(Runnable action) {
        mainHandler.post(action);
    }

    private Notification buildNotification() {
        return new Notification.Builder(this, CHANNEL_ID)
                .setSmallIcon(R.drawable.bluetooth_icon)
                .setContentTitle(getString(R.string.app_name))
                .build();
    }

    @SuppressLint("MissingPermission")
    private void startBluetooth() {
        if (bluetoothStarted) {
            return;
        }

        bluetoothStarted = true;

        setupHidProfile();
        loadPairedDevices();

        if (!reconnectLastDevice()) {
            startDeviceDiscovery();
        }
    }

    private void rememberLastDevice(String address) {
        getSharedPreferences(CONNECTION_PREFS, MODE_PRIVATE).edit().putString(LAST_DEVICE_KEY, address).apply();
    }

    // main thread: connects to the remembered host once the HID app registers,
    // instead of scanning; false if there's none or it's no longer paired
    @SuppressLint("MissingPermission")
    private boolean reconnectLastDevice() {
        String address = getSharedPreferences(CONNECTION_PREFS, MODE_PRIVATE).getString(LAST_DEVICE_KEY, null);
        Log.d(TAG, "Last device: " + address);

        if (address == null || bluetoothAdapter == null || !BluetoothAdapter.checkBluetoothAddress(address)) {
            return false;
        }

        BluetoothDevice device = bluetoothAdapter.getRemoteDevice(address);

        if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
            Log.d(TAG, "Last device is no longer paired");
            return false;
        }

        Log.d(TAG, "Reconnecting to last device");
        stopScanning();
        setConnecting(device);

        if (hidRegistered) {
            connectHid(device);
        } else {
            // the profile proxy and registration are still on their way;
            // onAppStatusChanged connects once they land
            pendingConnectDevice = device;
            showHid("reconnecting to " + displayName(device) + "...", Tone.PENDING);
        }

        return true;
    }

    // main thread
    public void onModeClick() {
        hidHandler.post(this::toggleMode);
    }

    // main thread: while connected this disconnects, otherwise it starts the
    // continuous scan over
    public void onSearchClick() {
        BluetoothDevice device = targetDevice;

        if (device != null) {
            disconnectHid(device);
            return;
        }

        keepScanning = true;
        startDeviceDiscovery();
    }

    // main thread
    public void onDeviceClick(String address) {
        BluetoothDevice device = devices.get(address);

        if (device == null) {
            return;
        }

        if (device.equals(targetDevice)) {
            disconnectHid(device);
        } else {
            proceedWithDevice(device);
        }
    }

    @SuppressLint("MissingPermission")
    private void disconnectHid(BluetoothDevice device) {
        if (hidDeviceProfile == null) {
            return;
        }

        declinedDevice = device;
        rememberLastDevice(null);
        showHid("disconnecting from " + displayName(device) + "...", Tone.PENDING);

        if (!hidDeviceProfile.disconnect(device)) {
            Log.w(TAG, "disconnect() returned false for " + device.getAddress());
            showHid("could not disconnect from " + displayName(device), Tone.BAD);
        }
    }

    private void showHid(String value, Tone tone) {
        ui.setHid(new Status(value, tone));
    }

    private void showMode(Mode m) {
        Tone tone = m == Mode.OFF ? Tone.BAD : m == Mode.CURSOR ? Tone.GOOD : Tone.PENDING;
        ui.setMode(new Status(m.name().toLowerCase(), tone));
    }

    private void showPedalStatus(PedalSocketClient.Status status) {
        switch (status) {
            case WAITING_FOR_WIFI:
                ui.setPedals(new Status("not connected to Wi-Fi", Tone.BAD));
                break;

            case CONNECTING:
                ui.setPedals(new Status("on Wi-Fi, connecting to server...", Tone.PENDING));
                break;

            case CONNECTED:
                ui.setPedals(new Status("connected", Tone.GOOD));
                break;
        }
    }

    @SuppressLint("MissingPermission")
    private static String getDeviceName(BluetoothDevice device) {
        String name = device.getName();

        if (name == null || name.trim().isEmpty()) {
            return null;
        }

        return name.trim();
    }

    // the name for status text, or the address when it has none yet
    private static String displayName(BluetoothDevice device) {
        String name = getDeviceName(device);

        return name == null ? device.getAddress() : name;
    }

    // the name often only arrives later through ACTION_NAME_CHANGED
    private void addOrUpdateDevice(BluetoothDevice device) {
        String name = getDeviceName(device);

        if (name == null) {
            name = "Unnamed device";
        }

        BluetoothClass bluetoothClass = device.getBluetoothClass();
        int deviceClass = bluetoothClass == null ? 0 : bluetoothClass.getDeviceClass();

        devices.put(device.getAddress(), device);
        ui.putDevice(device.getAddress(), name, deviceClass);
    }

    @SuppressLint("MissingPermission")
    private void proceedWithDevice(BluetoothDevice device) {
        // scanning while pairing or connecting slows both down
        stopScanning();
        setConnecting(device);

        // the HID Device profile won't bond on its own, so pair first and
        // connect once the bond completes
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
            pendingBondDevice = device;
            showHid("pairing with " + displayName(device) + "...", Tone.PENDING);

            if (device.getBondState() == BluetoothDevice.BOND_NONE && !device.createBond()) {
                Log.w(TAG, "createBond() returned false for " + device.getAddress());
                pendingBondDevice = null;
                setConnecting(null);
                showHid("could not start pairing", Tone.BAD);
            }
            return;
        }

        connectHid(device);
    }

    @SuppressLint("MissingPermission")
    private void onBondStateChanged(BluetoothDevice device, int bondState) {
        if (device == null) {
            return;
        }

        Log.d(TAG, "Bond state for " + device.getAddress() + ": " + bondState);

        if (pendingBondDevice == null || !pendingBondDevice.equals(device)) {
            return;
        }

        if (bondState == BluetoothDevice.BOND_BONDED) {
            pendingBondDevice = null;
            connectRetriesLeft = CONNECT_RETRIES_AFTER_BOND;
            showHid("paired, connecting to " + displayName(device) + "...", Tone.PENDING);
            connectSoon(device, CONNECT_AFTER_BOND_DELAY_MS);
        } else if (bondState == BluetoothDevice.BOND_NONE) {
            pendingBondDevice = null;
            setConnecting(null);
            showHid("pairing failed or was rejected", Tone.BAD);
            resumeScanning();
        }
    }

    private void setConnecting(BluetoothDevice device) {
        connectingDevice = device;
        connectRetriesLeft = 0;

        ui.setConnectingAddress(device == null ? null : device.getAddress());
    }

    // main thread; dropped if the user has moved on to something else by then
    private void connectSoon(BluetoothDevice device, long delayMs) {
        mainHandler.postDelayed(() -> {
            if (device.equals(connectingDevice) && targetDevice == null) {
                connectHid(device);
            }
        }, delayMs);
    }

    @SuppressLint("MissingPermission")
    private void connectHid(BluetoothDevice device) {
        declinedDevice = null;
        showHid("connecting to " + displayName(device) + "...", Tone.PENDING);

        if (hidDeviceProfile == null) {
            setConnecting(null);
            showHid("profile not ready yet", Tone.BAD);
            resumeScanning();
            return;
        }

        // Android unregisters HID apps that leave the foreground (e.g. behind
        // the pairing dialog); re-register and connect once that lands
        if (!hidRegistered) {
            pendingConnectDevice = device;
            showHid("re-registering, then connecting...", Tone.PENDING);
            registerHidApp();
            return;
        }

        if (!hidDeviceProfile.connect(device)) {
            Log.w(TAG, "connect() returned false for " + device.getAddress());
            setConnecting(null);
            showHid("could not connect to " + displayName(device), Tone.BAD);
            resumeScanning();
        }
    }

    @SuppressLint("MissingPermission")
    private void setupHidProfile() {
        bluetoothAdapter.getProfileProxy(this, new BluetoothProfile.ServiceListener() {
            @Override
            public void onServiceConnected(int profile, BluetoothProfile proxy) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDeviceProfile = (BluetoothHidDevice) proxy;
                    registerHidApp();
                }
            }

            @Override
            public void onServiceDisconnected(int profile) {
                if (profile == BluetoothProfile.HID_DEVICE) {
                    hidDeviceProfile = null;
                    hidRegistered = false;
                    stopSensors();
                    runOnUiThread(() -> showHid("disconnected", Tone.BAD));
                }
            }
        }, BluetoothProfile.HID_DEVICE);
    }

    @SuppressLint("MissingPermission")
    private void registerHidApp() {
        if (hidDeviceProfile == null) {
            return;
        }

        BluetoothHidDeviceAppSdpSettings sdpSettings = new BluetoothHidDeviceAppSdpSettings(
                "GyroCursorMouse", "Android Gyro Mouse", "Android",
                BluetoothHidDevice.SUBCLASS1_MOUSE, HID_DESCRIPTOR
        );

        boolean started = hidDeviceProfile.registerApp(sdpSettings, null, null,
                Executors.newSingleThreadExecutor(), callback);
        Log.d(TAG, "registerApp() returned " + started);
    }

    @SuppressLint("MissingPermission")
    private void startDeviceDiscovery() {
        if (bluetoothAdapter == null || !bluetoothStarted) {
            return;
        }

        if (bluetoothAdapter.isDiscovering()) {
            // restarted from ACTION_DISCOVERY_FINISHED
            restartDiscoveryPending = true;
            bluetoothAdapter.cancelDiscovery();
            return;
        }

        boolean started = bluetoothAdapter.startDiscovery();
        Log.d(TAG, "startDiscovery() returned " + started);

        if (!started) {
            showHid("could not start scan, is Bluetooth on?", Tone.BAD);
        }
    }

    // main thread
    @SuppressLint("MissingPermission")
    private void stopScanning() {
        keepScanning = false;
        restartDiscoveryPending = false;

        if (bluetoothAdapter != null && bluetoothAdapter.isDiscovering()) {
            bluetoothAdapter.cancelDiscovery();
        }
    }

    // main thread
    private void resumeScanning() {
        if (keepScanning) {
            return;
        }

        keepScanning = true;
        startDeviceDiscovery();
    }

    @SuppressLint("WakelockTimeout")
    private void startSensors() {
        wakeLock.acquire();

        if (gyroscopeSensor != null) {
            sensorManager.registerListener(this, gyroscopeSensor, SensorManager.SENSOR_DELAY_GAME);
        }

        if (!mouseLoopRunning) {
            mouseLoopRunning = true;
            lastMouseUpdateNs = 0L;
            nextMouseUpdateMs = SystemClock.uptimeMillis();

            hidHandler.post(mouseRunnable);
        }
    }

    private void stopSensors() {
        sensorManager.unregisterListener(this);

        if (wakeLock.isHeld()) {
            wakeLock.release();
        }

        mouseLoopRunning = false;
        hidHandler.removeCallbacks(mouseRunnable);

        lastMouseUpdateNs = 0L;
        smooth.set(0, 0, 0);
    }

    @Override
    public void onSensorChanged(SensorEvent event) {
        if (event.sensor.getType() == Sensor.TYPE_GYROSCOPE) {
            gyroscope_vec.set(event.values);
        }
    }

    // angular velocity (rad/s) about the given signed axis
    private static double axisRate(Vector3 v, int axis) {
        double value;

        switch (Math.abs(axis)) {
            case 1: value = v.x; break;
            case 2: value = v.y; break;
            case 3: value = v.z; break;
            default: return 0;
        }

        return Math.signum(axis) * value;
    }

    private final Runnable mouseRunnable = new Runnable() {
        @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
        @Override
        public void run() {

            if (!mouseLoopRunning) {
                return;
            }

            long now = System.nanoTime();

            if (lastMouseUpdateNs == 0L) {
                lastMouseUpdateNs = now;
            }

            float deltaTime = (now - lastMouseUpdateNs) / 1_000_000_000f;

            lastMouseUpdateNs = now;

            processSmoothMouseMovement(deltaTime);

            double uptimeMs = SystemClock.uptimeMillis();
            nextMouseUpdateMs += MOUSE_INTERVAL_MS;

            // fell behind (thread was starved); resync instead of bursting
            if (nextMouseUpdateMs < uptimeMs) {
                nextMouseUpdateMs = uptimeMs + MOUSE_INTERVAL_MS;
            }

            hidHandler.postAtTime(this, (long) nextMouseUpdateMs);
        }
    };

    @SuppressLint("MissingPermission")
    // HID thread only
    private void toggleMode() {
        if (mode == Mode.OFF) {
            setMode(resumeMode);
        } else {
            resumeMode = mode;
            setMode(Mode.OFF);
        }
    }

    // HID thread only
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void setMode(Mode newMode) {
        if (newMode == mode) {
            return;
        }

        Log.d(TAG, "Mode: " + newMode);

        mode = newMode;
        smooth.set(0, 0, 0);
        // the current angle becomes the scroll origin
        scrollAngleDeg = 0;
        scrollTicks = 0;

        runOnUiThread(() -> showMode(newMode));
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void processSmoothMouseMovement(float deltaTime) {
        switch (mode) {
            case OFF:
                // keep sending empty reports: an idle HID link drops into sniff
                // mode, which disrupts other Bluetooth audio on the host
                sendHidReport((byte) 0, (byte) 0);
                return;

            case SCROLL:
                processScroll(deltaTime);
                return;
        }

        long pressNs = lastPressNs;

        if (pressNs != 0L && System.nanoTime() - pressNs < clickFreezeNs) {
            // drop the motion entirely so it doesn't jump once the freeze ends
            smooth.set(0, 0, 0);
            sendHidReport((byte) 0, (byte) 0);
            return;
        }

        Vector3 gyro = gyroscope_vec;
        double xRate = Math.toDegrees(axisRate(gyro, AxisSettings.get(Motion.CURSOR_X)));
        double yRate = Math.toDegrees(axisRate(gyro, AxisSettings.get(Motion.CURSOR_Y)));
        // gains from the combined turn rate, so a diagonal doesn't bend
        double turnRate = Math.hypot(xRate, yRate);
        // degrees turned this frame times notches per degree
        Vector3 displacement = new Vector3(
                xRate * AxisSettings.speed(Motion.CURSOR_X) * AxisSettings.gain(Acceleration.CURSOR_X, turnRate),
                yRate * AxisSettings.speed(Motion.CURSOR_Y) * AxisSettings.gain(Acceleration.CURSOR_Y, turnRate),
                0
        ).multiply(deltaTime);
        smooth.add(displacement);

        Vector3 quantized = smooth.clone().__cursorQuantize();

        smooth.subtract(quantized);
        quantized.__cursorClamp();

        sendHidReport((byte) quantized.x, (byte) quantized.y);
    }

    // rotation about the scroll axis, integrated into an angle; scroll speed grows
    // with how far past the deadzone it is
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void processScroll(float deltaTime) {
        scrollAngleDeg += Math.toDegrees(axisRate(gyroscope_vec, AxisSettings.get(Motion.SCROLL))) * deltaTime;

        double excessDeg = Math.abs(scrollAngleDeg) - SCROLL_DEADZONE_DEG;

        if (excessDeg <= 0) {
            scrollTicks = 0;
            sendHidReport((byte) 0, (byte) 0);
            return;
        }

        // positive wheel ticks scroll up
        scrollTicks += Math.signum(scrollAngleDeg) * excessDeg
                * AxisSettings.speed(Motion.SCROLL) * deltaTime;

        int ticks = (int) scrollTicks;
        scrollTicks -= ticks;
        ticks = Math.max(-127, Math.min(127, ticks));

        sendHidReport((byte) 0, (byte) 0, (byte) ticks);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void sendHidReport(byte du, byte dv) {
        sendHidReport(du, dv, (byte) 0);
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void sendHidReport(byte du, byte dv, byte wheel) {
        if (hidDeviceProfile == null || targetDevice == null) {
            return;
        }

        byte buttonState = 0;

        if (isLeftDown) {
            buttonState |= 0b00000001;
        }

        if (isRightDown) {
            buttonState |= 0b00000010;
        }

        byte[] mouseReport = new byte[]{ buttonState, du, dv, wheel };

        hidDeviceProfile.sendReport(targetDevice, (byte) 0x01, mouseReport);
        // hidDeviceProfile.sendReport(targetDevice, (byte) 0x02, keyboardReport);
    }

    @SuppressLint("MissingPermission")
    @Override
    public void onDestroy() {
        super.onDestroy();
        instance = null;
        stopSensors();
        if (pedalSocketClient != null) {
            pedalSocketClient.stop();
        }
        try {
            unregisterReceiver(discoveryReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        if (bluetoothAdapter != null && bluetoothAdapter.isDiscovering()) {
            bluetoothAdapter.cancelDiscovery();
        }
        if (hidThread != null) {
            hidThread.quitSafely();
        }
        if (bluetoothAdapter != null && hidDeviceProfile != null) {
            // drops the host connection, which closing the proxy alone may not
            hidDeviceProfile.unregisterApp();
            bluetoothAdapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDeviceProfile);
        }

        mainHandler.removeCallbacksAndMessages(null);
        ui.setConnectedAddress(null);
        setConnecting(null);
        ui.setHid(new Status("stopped", Tone.BAD));
        ui.setPedals(new Status("stopped", Tone.BAD));
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void loadPairedDevices() {
        if (bluetoothAdapter == null) {
            return;
        }

        Set<BluetoothDevice> pairedDevices = bluetoothAdapter.getBondedDevices();

        for (BluetoothDevice device : pairedDevices) {
            addOrUpdateDevice(device);
        }
    }
}