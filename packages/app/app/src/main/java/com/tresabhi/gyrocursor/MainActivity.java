package com.tresabhi.gyrocursor;

import static android.bluetooth.BluetoothHidDevice.SUBCLASS1_KEYBOARD;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothHidDevice;
import android.bluetooth.BluetoothHidDeviceAppSdpSettings;
import android.bluetooth.BluetoothProfile;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Color;
import android.hardware.Sensor;
import android.hardware.SensorEvent;
import android.hardware.SensorEventListener;
import android.hardware.SensorManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.SystemClock;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.util.Log;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.annotation.RequiresPermission;
import androidx.appcompat.widget.AppCompatButton;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.ViewConfigurationCompat;
import androidx.core.view.WindowInsetsCompat;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements SensorEventListener {

    private static final String TAG = "GyroCursor";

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
    private static final double SCROLL_TICKS_PER_SEC_PER_DEG = 0.4;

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

    private final Map<String, Button> deviceButtons = new HashMap<>();
    private boolean bluetoothStarted = false;
    private boolean restartDiscoveryPending = false;
    private BluetoothDevice pendingBondDevice;
    private BluetoothAdapter bluetoothAdapter;
    private BluetoothHidDevice hidDeviceProfile;
    private BluetoothDevice targetDevice;
    private volatile boolean hidRegistered = false;
    // device waiting on HID registration before it can connect
    private BluetoothDevice pendingConnectDevice;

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
    private static float sensitivity = 900f;

    private boolean mouseLoopRunning = false;

    private volatile boolean isLeftDown = false;
    private volatile boolean isRightDown = false;
    // System.nanoTime() of the last button press; 0 when none yet
    private volatile long lastPressNs = 0L;

    // set by the server; only changed on the HID thread
    private volatile Mode mode = Mode.CURSOR;
    // HID thread only: tilt since scroll mode started, and leftover
    // fractional wheel ticks
    private double scrollAngleDeg = 0;
    private double scrollTicks = 0;
    private TextView modeTextView;
    private TextView pedalStatusTextView;

    // the magnitude matters for this one
    private volatile Vector3 gyroscope_vec = new Vector3();

    // which gyroscope axis drives cursor x, cursor y and the scroll wheel,
    // as sign * (1 + axis index); the server overrides these on connect
    private volatile int cursorXAxis = -3;
    private volatile int cursorYAxis = -1;
    private volatile int scrollAxis = 1;

    private TextView statusTextView;
    private LinearLayout rootLayoutView;
    private ScrollView scrollView;
    private final BluetoothHidDevice.Callback callback = new BluetoothHidDevice.Callback() {
        @Override
        public void onAppStatusChanged(BluetoothDevice pluggedDevice, boolean registered) {
            Log.d(TAG, "HID registration status changed. Registered: " + registered);
            hidRegistered = registered;
            runOnUiThread(() -> {
                showHid(registered ? "registered" : "unregistered", registered ? STATUS_GREEN : STATUS_RED);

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
                targetDevice = device;
                runOnUiThread(() -> showHid("connected to " + device.getAddress(), STATUS_GREEN));
                startSensors();
            } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                if (targetDevice != null && targetDevice.equals(device)) {
                    targetDevice = null;
                    stopSensors();
                    runOnUiThread(() -> showHid("disconnected, standby", STATUS_RED));
                }
            }
        }
    };

    private LinearLayout deviceContainerLayout;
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
                    showHid("scanning for devices...", STATUS_YELLOW);
                    break;

                case BluetoothAdapter.ACTION_DISCOVERY_FINISHED:
                    Log.d(TAG, "Discovery finished");

                    // cancelDiscovery() is asynchronous, so a rescan requested
                    // mid-scan waits until the old one has actually stopped
                    if (restartDiscoveryPending) {
                        restartDiscoveryPending = false;
                        startDeviceDiscovery();
                    } else if (targetDevice == null && pendingBondDevice == null) {
                        showHid("scan finished, tap a device to connect", STATUS_YELLOW);
                    }
                    break;

                case BluetoothDevice.ACTION_FOUND:
                    if (device != null) {
                        // Classic inquiry often reports the device before its
                        // friendly name is known, so the name may be null here
                        // and arrive later through ACTION_NAME_CHANGED
                        Log.d(TAG, "Found: " + device.getAddress() + " name=" + device.getName());
                        addOrUpdateDeviceButton(device);
                    }
                    break;

                case BluetoothDevice.ACTION_NAME_CHANGED:
                    if (device != null) {
                        Log.d(TAG, "Name resolved: " + device.getAddress() + " -> " + device.getName());
                        addOrUpdateDeviceButton(device);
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
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // the watch dimming/sleeping backgrounds the app, which unregisters HID
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        createSimpleUI();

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

                if (mode == Mode.OFF) {
                    return;
                }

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

            @Override
            public void onAxesChanged(String cursorX, String cursorY, String scroll) {
                int x = parseAxis(cursorX);
                int y = parseAxis(cursorY);
                int sc = parseAxis(scroll);

                if (x == 0 || y == 0 || sc == 0) {
                    Log.w(TAG, "Bad axes: " + cursorX + " " + cursorY + " " + scroll);
                    return;
                }

                cursorXAxis = x;
                cursorYAxis = y;
                scrollAxis = sc;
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
            showHid("Bluetooth not supported", STATUS_RED);
            return;
        }

        IntentFilter filter = new IntentFilter(BluetoothDevice.ACTION_FOUND);
        filter.addAction(BluetoothDevice.ACTION_NAME_CHANGED);
        filter.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_STARTED);
        filter.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED);
        ContextCompat.registerReceiver(this, discoveryReceiver, filter, ContextCompat.RECEIVER_EXPORTED);

        BluetoothPermissionManager manager = new BluetoothPermissionManager(this);

        // requesting is asynchronous; if anything is missing, startBluetooth()
        // runs from onRequestPermissionsResult once the user responds
        if (manager.checkAndRequestPermissions()) {
            startBluetooth();
        } else {
            showHid("waiting for Bluetooth permissions...", STATUS_YELLOW);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode != BluetoothPermissionManager.REQUEST_BLUETOOTH_PERMISSIONS) {
            return;
        }

        if (BluetoothPermissionManager.allGranted(grantResults)) {
            startBluetooth();
        } else {
            showHid("Bluetooth permissions denied", STATUS_RED);
        }
    }

    @SuppressLint("MissingPermission")
    private void startBluetooth() {
        if (bluetoothStarted) {
            return;
        }

        bluetoothStarted = true;

        setupHidProfile();
        loadPairedDevices();
        startDeviceDiscovery();
    }

    @SuppressLint("ClickableViewAccessibility")
    private void createSimpleUI() {
        LinearLayout rootLayout = new LinearLayout(this);
        rootLayout.setOrientation(LinearLayout.VERTICAL);
        // a third of the screen above the page, so the first line clears the round bezel
        int topPad = getResources().getDisplayMetrics().heightPixels / 3;
        rootLayout.setPadding(32, topPad, 32, 32);
        rootLayout.setBackgroundColor(Color.parseColor("#121113"));
        // edge-to-edge: the window doesn't resize for the keyboard, so pad by the insets ourselves
        ViewCompat.setOnApplyWindowInsetsListener(rootLayout, (v, windowInsets) -> {
            Insets bars = windowInsets.getInsets(
                    WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.ime());
            v.setPadding(32 + bars.left, topPad + bars.top, 32 + bars.right, 32 + bars.bottom);
            return WindowInsetsCompat.CONSUMED;
        });

        statusTextView = new TextView(this);
        showHid("initializing...", STATUS_YELLOW);
        statusTextView.setTextSize(16);
        statusTextView.setPadding(0, 0, 0, 16);
        statusTextView.setTextColor(LABEL_GRAY);
        rootLayout.addView(statusTextView);

        modeTextView = new TextView(this);
        showMode(mode);
        modeTextView.setTextSize(16);
        modeTextView.setTextColor(LABEL_GRAY);
        rootLayout.addView(modeTextView);

        pedalStatusTextView = new TextView(this);
        pedalStatusTextView.setTextSize(16);
        pedalStatusTextView.setPadding(0, 16, 0, 0);
        pedalStatusTextView.setTextColor(LABEL_GRAY);
        rootLayout.addView(pedalStatusTextView);
        showPedalStatus(PedalSocketClient.Status.WAITING_FOR_WIFI);

        Button scanButton = new Button(this);
        scanButton.setText("Scan for Devices");
        scanButton.setOnClickListener(v -> startDeviceDiscovery());
        scanButton.setVisibility(android.view.View.GONE); // hidden for now
        rootLayout.addView(scanButton);

        deviceContainerLayout = new LinearLayout(this);
        deviceContainerLayout.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams deviceParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        deviceParams.setMargins(0, 24, 0, 24);
        deviceContainerLayout.setLayoutParams(deviceParams);
        rootLayout.addView(deviceContainerLayout);

        LinearLayout clickContainer = new LinearLayout(this);
        clickContainer.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams containerParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        clickContainer.setLayoutParams(containerParams);

        LinearLayout.LayoutParams leftButtonParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        leftButtonParams.setMargins(0, 0, 8, 0);

        Button leftClickButton = new AppCompatButton(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                int width = getMeasuredWidth();
                setMeasuredDimension(width, width);
            }
        };
        leftClickButton.setText("Left Click");
        leftClickButton.setLayoutParams(leftButtonParams);
        leftClickButton.setOnTouchListener((v, event) -> {
            handleButtonTouch(event, true);
            return true;
        });

        LinearLayout.LayoutParams rightButtonParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.0f);
        rightButtonParams.setMargins(8, 0, 0, 0);

        Button rightClickButton = new AppCompatButton(this) {
            @Override
            protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
                super.onMeasure(widthMeasureSpec, heightMeasureSpec);
                int width = getMeasuredWidth();
                setMeasuredDimension(width, width);
            }
        };
        rightClickButton.setText("Right Click");
        rightClickButton.setLayoutParams(rightButtonParams);
        rightClickButton.setOnTouchListener((v, event) -> {
            handleButtonTouch(event, false);
            return true;
        });

        clickContainer.addView(leftClickButton);
        clickContainer.addView(rightClickButton);
        clickContainer.setVisibility(android.view.View.GONE); // hidden for now
        rootLayout.addView(clickContainer);

        // the whole page scrolls, status text and device list together
        scrollView = new ScrollView(this);
        scrollView.setFillViewport(true);
        scrollView.setBackgroundColor(Color.parseColor("#121113"));
        scrollView.addView(rootLayout, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        rootLayoutView = rootLayout;
        setContentView(scrollView);
    }

    // the watch's rotating crown sends rotary events to the focused view, which
    // is rarely the scroll view, so route them to the page here
    @Override
    public boolean dispatchGenericMotionEvent(MotionEvent event) {
        if (scrollView != null
                && event.getAction() == MotionEvent.ACTION_SCROLL
                && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            float delta = -event.getAxisValue(MotionEvent.AXIS_SCROLL)
                    * ViewConfigurationCompat.getScaledVerticalScrollFactor(
                            ViewConfiguration.get(this), this);
            scrollView.smoothScrollBy(0, Math.round(delta));
            return true;
        }

        return super.dispatchGenericMotionEvent(event);
    }

    private static final int LABEL_GRAY = Color.parseColor("#B5B2BC");
    private static final int STATUS_GREEN = Color.parseColor("#66BB6A");
    private static final int STATUS_YELLOW = Color.parseColor("#FFEE58");
    private static final int STATUS_RED = Color.parseColor("#EF5350");

    // "Label: value", the label in the view's gray and the value in color
    private static void showStatus(TextView view, String label, String value, int color) {
        SpannableString text = new SpannableString(label + ": " + value);
        text.setSpan(new ForegroundColorSpan(color), label.length() + 2, text.length(),
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        view.setText(text);
    }

    private void showHid(String value, int color) {
        showStatus(statusTextView, "HID", value, color);
    }

    private void showMode(Mode m) {
        int color = m == Mode.OFF ? STATUS_RED : m == Mode.CURSOR ? STATUS_GREEN : STATUS_YELLOW;
        showStatus(modeTextView, "Mode", m.name().toLowerCase(), color);
    }

    private void showPedalStatus(PedalSocketClient.Status status) {
        switch (status) {
            case WAITING_FOR_WIFI:
                showStatus(pedalStatusTextView, "Pedals", "not connected to Wi-Fi", STATUS_RED);
                break;

            case CONNECTING:
                showStatus(pedalStatusTextView, "Pedals", "on Wi-Fi, connecting to server...", STATUS_YELLOW);
                break;

            case CONNECTED:
                showStatus(pedalStatusTextView, "Pedals", "connected", STATUS_GREEN);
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

    // unnamed devices stay hidden until ACTION_NAME_CHANGED gives them a name
    private void addOrUpdateDeviceButton(BluetoothDevice device) {
        String name = getDeviceName(device);

        if (name == null) {
            return;
        }

        String displayName = name + "\n[" + device.getAddress() + "]";
        Button existing = deviceButtons.get(device.getAddress());

        if (existing != null) {
            existing.setText(displayName);
            return;
        }

        Button deviceButton = new Button(this);
        deviceButton.setText(displayName);
        deviceButton.setTransformationMethod(null);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        params.setMargins(0, 0, 0, 16);
        deviceButton.setLayoutParams(params);

        deviceButton.setOnClickListener(v -> proceedWithDevice(device));

        deviceButtons.put(device.getAddress(), deviceButton);
        deviceContainerLayout.addView(deviceButton);
    }

    @SuppressLint("MissingPermission")
    private void proceedWithDevice(BluetoothDevice device) {
        if (bluetoothAdapter != null && bluetoothAdapter.isDiscovering()) {
            restartDiscoveryPending = false;
            bluetoothAdapter.cancelDiscovery();
        }

        // the HID Device profile won't bond on its own, so pair first and
        // connect once the bond completes
        if (device.getBondState() != BluetoothDevice.BOND_BONDED) {
            pendingBondDevice = device;
            showHid("pairing with " + device.getAddress() + "...", STATUS_YELLOW);

            if (device.getBondState() == BluetoothDevice.BOND_NONE && !device.createBond()) {
                Log.w(TAG, "createBond() returned false for " + device.getAddress());
                pendingBondDevice = null;
                showHid("could not start pairing", STATUS_RED);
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
            connectHid(device);
        } else if (bondState == BluetoothDevice.BOND_NONE) {
            pendingBondDevice = null;
            showHid("pairing failed or was rejected", STATUS_RED);
        }
    }

    @SuppressLint("MissingPermission")
    private void connectHid(BluetoothDevice device) {
        showHid("connecting to " + device.getAddress() + "...", STATUS_YELLOW);

        if (hidDeviceProfile == null) {
            showHid("profile not ready yet", STATUS_RED);
            return;
        }

        // Android unregisters HID apps that leave the foreground (e.g. behind
        // the pairing dialog); re-register and connect once that lands
        if (!hidRegistered) {
            pendingConnectDevice = device;
            showHid("re-registering, then connecting...", STATUS_YELLOW);
            registerHidApp();
            return;
        }

        if (!hidDeviceProfile.connect(device)) {
            Log.w(TAG, "connect() returned false for " + device.getAddress());
            showHid("could not connect to " + device.getAddress(), STATUS_RED);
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
                    runOnUiThread(() -> showHid("disconnected", STATUS_RED));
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

        stopSensors();

        if (bluetoothAdapter.isDiscovering()) {
            // restarted from ACTION_DISCOVERY_FINISHED
            restartDiscoveryPending = true;
            bluetoothAdapter.cancelDiscovery();
            return;
        }

        boolean started = bluetoothAdapter.startDiscovery();
        Log.d(TAG, "startDiscovery() returned " + started);

        if (!started) {
            showHid("could not start scan, is Bluetooth on?", STATUS_RED);
        }
    }

    private void startSensors() {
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

    // "+x" -> 1, "-z" -> -3, etc.; 0 if malformed
    static int parseAxis(String axis) {
        if (axis.length() != 2) {
            return 0;
        }

        int sign = axis.charAt(0) == '+' ? 1 : axis.charAt(0) == '-' ? -1 : 0;
        int index = "xyz".indexOf(axis.charAt(1));

        return index < 0 ? 0 : sign * (index + 1);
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

        if (newMode == Mode.OFF && (isLeftDown || isRightDown)) {
            isLeftDown = false;
            isRightDown = false;
            sendHidReport((byte) 0, (byte) 0);
        }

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
        Vector3 displacement = new Vector3(axisRate(gyro, cursorXAxis), axisRate(gyro, cursorYAxis), 0)
                .multiply(sensitivity)
                .multiply(deltaTime);
        smooth.add(displacement);

        Vector3 quantized = smooth.clone().__cursorQuantize();

        smooth.subtract(quantized);
        quantized.__cursorClamp();

        sendHidReport((byte) quantized.x, (byte) quantized.y);
    }

    // rotation about scrollAxis, integrated into an angle; scroll speed grows
    // with how far past the deadzone it is
    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void processScroll(float deltaTime) {
        scrollAngleDeg += Math.toDegrees(axisRate(gyroscope_vec, scrollAxis)) * deltaTime;

        double excessDeg = Math.abs(scrollAngleDeg) - SCROLL_DEADZONE_DEG;

        if (excessDeg <= 0) {
            scrollTicks = 0;
            sendHidReport((byte) 0, (byte) 0);
            return;
        }

        // positive wheel ticks scroll up
        scrollTicks += Math.signum(scrollAngleDeg) * excessDeg
                * SCROLL_TICKS_PER_SEC_PER_DEG * deltaTime;

        int ticks = (int) scrollTicks;
        scrollTicks -= ticks;
        ticks = Math.max(-127, Math.min(127, ticks));

        sendHidReport((byte) 0, (byte) 0, (byte) ticks);
    }

    @Override
    public void onAccuracyChanged(Sensor sensor, int accuracy) {
    }

    @SuppressLint("MissingPermission")
    private void handleButtonTouch(MotionEvent event, boolean isSideLeft) {
        int action = event.getActionMasked();

        if (action == MotionEvent.ACTION_DOWN) {
            lastPressNs = System.nanoTime();

            if (isSideLeft) {
                isLeftDown = true;
            } else {
                isRightDown = true;
            }

            hidHandler.post(() -> sendHidReport((byte) 0, (byte) 0));
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (isSideLeft) {
                isLeftDown = false;
            } else {
                isRightDown = false;
            }

            hidHandler.post(() -> sendHidReport((byte) 0, (byte) 0));
        }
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

    @Override
    protected void onResume() {
        super.onResume();

        if (hidDeviceProfile != null && !hidRegistered) {
            registerHidApp();
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopSensors();
        if (pedalSocketClient != null) {
            pedalSocketClient.stop();
        }
        try {
            unregisterReceiver(discoveryReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        if (hidThread != null) {
            hidThread.quitSafely();
        }
        if (bluetoothAdapter != null && hidDeviceProfile != null) {
            bluetoothAdapter.closeProfileProxy(BluetoothProfile.HID_DEVICE, hidDeviceProfile);
        }
    }

    @RequiresPermission(Manifest.permission.BLUETOOTH_CONNECT)
    private void loadPairedDevices() {
        if (bluetoothAdapter == null) {
            return;
        }

        Set<BluetoothDevice> pairedDevices = bluetoothAdapter.getBondedDevices();

        for (BluetoothDevice device : pairedDevices) {
            addOrUpdateDeviceButton(device);
        }
    }
}