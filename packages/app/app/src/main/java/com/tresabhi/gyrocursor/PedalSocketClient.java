package com.tresabhi.gyrocursor;

import android.content.Context;
import android.content.SharedPreferences;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
import android.net.wifi.WifiNetworkSpecifier;
import android.util.Log;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

// Connects to the server's access point over TCP and reads newline-delimited
// messages from it, reconnecting whenever the link drops.
public class PedalSocketClient {

    private static final String TAG = "PedalSocketClient";

    // ESP32 soft-AP default gateway address
    private static final String SERVER_HOST = "192.168.4.1";
    // must match PORT in packages/server/src/socket_server.py
    private static final int SERVER_PORT = 5000;

    private static final int CONNECT_TIMEOUT_MS = 3000;
    private static final long RETRY_DELAY_MS = 1000;

    // The low-latency Wi-Fi lock only works while the app is in front with
    // the screen on; otherwise the radio dozes after a short idle spell and
    // the access point holds pedal messages until its next beacon (100ms+).
    // Sending something this often keeps the radio from going idle. The
    // server doesn't listen for UDP, so the packets are just dropped.
    private static final long KEEPALIVE_INTERVAL_MS = 20;

    // where the server's SSID and password are kept once it has sent them
    private static final String PREFS_NAME = "pedal_wifi";
    private static final String PREF_SSID = "ssid";
    private static final String PREF_PASSWORD = "password";

    public enum Status {
        // not connected to the server's access point
        WAITING_FOR_WIFI,
        // asking Android to join the access point with the saved credentials
        JOINING_WIFI,
        // on the access point, but the TCP socket isn't up yet
        CONNECTING,
        CONNECTED,
    }

    public interface Listener {
        void onPedalChanged(int index, boolean pressed);

        // "off", "cursor" or "scroll"; the server owns this state
        void onModeChanged(String mode);

        void onClickFreezeChanged(long ms);

        void onConnectionChanged(boolean connected);

        // called from background threads
        void onStatusChanged(Status status);
    }

    private final ConnectivityManager connectivityManager;
    private final SharedPreferences prefs;
    private final Listener listener;
    // keeps the Wi-Fi radio out of power save, which otherwise batches
    // incoming packets and adds 100ms+ of jittery latency
    private final WifiManager.WifiLock wifiLock;

    private final Object lock = new Object();
    private volatile boolean running = false;
    private Network wifiNetwork;
    private Socket socket;
    private Thread thread;
    // the request that has Android join the server's access point itself,
    // or null when there are no saved credentials or it hasn't been made yet
    private NetworkCallback specifierCallback;
    // {ssid, password} the server sent on the current connection, or null
    // when not connected; guarded by lock
    private String[] serverCredentials;

    // Takes whichever Wi-Fi network shows up first: one the user joined by
    // hand, or the one Android joined for the specifier request.
    private class NetworkCallback extends ConnectivityManager.NetworkCallback {
        // guarded by lock
        Network available;

        @Override
        public void onAvailable(Network network) {
            Log.d(TAG, "Wi-Fi network available: " + network);

            synchronized (lock) {
                available = network;

                if (wifiNetwork == null) {
                    wifiNetwork = network;
                    lock.notifyAll();
                }
            }
        }

        @Override
        public void onLost(Network network) {
            Log.d(TAG, "Wi-Fi network lost: " + network);

            boolean lost;

            synchronized (lock) {
                if (network.equals(available)) {
                    available = null;
                }

                lost = network.equals(wifiNetwork);

                if (lost) {
                    wifiNetwork = otherAvailableNetwork();

                    if (wifiNetwork == null) {
                        listener.onStatusChanged(offWifiStatus());
                    } else {
                        lock.notifyAll();
                    }
                }
            }

            if (lost) {
                closeSocket();
            }
        }

        @Override
        public void onUnavailable() {
            Log.d(TAG, "Specifier request unavailable");

            synchronized (lock) {
                if (specifierCallback == this) {
                    specifierCallback = null;

                    if (wifiNetwork == null) {
                        listener.onStatusChanged(Status.WAITING_FOR_WIFI);
                    }
                }
            }
        }
    }

    // call with lock held: what to show while off the access point
    private Status offWifiStatus() {
        return specifierCallback == null ? Status.WAITING_FOR_WIFI : Status.JOINING_WIFI;
    }

    private final NetworkCallback networkCallback = new NetworkCallback();

    // call with lock held
    private Network otherAvailableNetwork() {
        if (networkCallback.available != null) {
            return networkCallback.available;
        }

        return specifierCallback == null ? null : specifierCallback.available;
    }

    public PedalSocketClient(Context context, Listener listener) {
        this.connectivityManager = context.getSystemService(ConnectivityManager.class);
        this.prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
        this.listener = listener;

        WifiManager wifiManager = context.getApplicationContext().getSystemService(WifiManager.class);
        this.wifiLock = wifiManager.createWifiLock(WifiManager.WIFI_MODE_FULL_LOW_LATENCY, TAG);
        this.wifiLock.setReferenceCounted(false);
    }

    public void start() {
        if (running) {
            return;
        }

        running = true;
        wifiLock.acquire();
        listener.onStatusChanged(Status.WAITING_FOR_WIFI);

        // The access point has no internet, so without an explicit request
        // Android (and Wear OS's Bluetooth proxy) would route traffic
        // elsewhere. Requesting it also keeps Wi-Fi up on watches.
        NetworkRequest request = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build();
        connectivityManager.requestNetwork(request, networkCallback);

        thread = new Thread(this::run, "pedal-socket-thread");
        thread.start();
    }

    public void stop() {
        running = false;

        if (wifiLock.isHeld()) {
            wifiLock.release();
        }

        try {
            connectivityManager.unregisterNetworkCallback(networkCallback);
        } catch (IllegalArgumentException ignored) {
        }

        synchronized (lock) {
            if (specifierCallback != null) {
                try {
                    connectivityManager.unregisterNetworkCallback(specifierCallback);
                } catch (IllegalArgumentException ignored) {
                }

                specifierCallback = null;
            }

            networkCallback.available = null;
            wifiNetwork = null;
            lock.notifyAll();
        }

        closeSocket();

        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
    }

    // Called each time the app comes to the front, launch included. Saves the
    // credentials if the server is connected, and asks Android to join its
    // access point if no Wi-Fi network is up.
    public void onForeground() {
        String[] credentials;
        boolean onWifi;

        synchronized (lock) {
            credentials = serverCredentials;
            onWifi = wifiNetwork != null;
        }

        if (credentials != null) {
            saveCredentials(credentials[0], credentials[1]);
        }

        if (!onWifi) {
            requestSavedNetwork();
        }
    }

    // Asks Android to join the server's access point with the credentials the
    // server sent last time. The saved network itself is no help: Android
    // stops auto-joining it once it fails the internet check, and apps can't
    // tell it to connect to a saved network anyway. Replaces any earlier
    // request, so Android tries again with the latest credentials.
    private void requestSavedNetwork() {
        String ssid = prefs.getString(PREF_SSID, null);
        String password = prefs.getString(PREF_PASSWORD, null);

        if (ssid == null || password == null) {
            return;
        }

        synchronized (lock) {
            if (!running) {
                return;
            }

            if (specifierCallback != null) {
                try {
                    connectivityManager.unregisterNetworkCallback(specifierCallback);
                } catch (IllegalArgumentException ignored) {
                }
            }

            NetworkRequest request = new NetworkRequest.Builder()
                    .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                    .removeCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                    .setNetworkSpecifier(new WifiNetworkSpecifier.Builder()
                            .setSsid(ssid)
                            .setWpa2Passphrase(password)
                            .build())
                    .build();

            specifierCallback = new NetworkCallback();
            connectivityManager.requestNetwork(request, specifierCallback);

            if (wifiNetwork == null) {
                listener.onStatusChanged(Status.JOINING_WIFI);
            }
        }

        Log.d(TAG, "Requested saved network " + ssid);
    }

    // The server sends these on every connect; saving them is all that's
    // needed for the next launch to join on its own.
    private void saveCredentials(String ssid, String password) {
        if (ssid.equals(prefs.getString(PREF_SSID, null))
                && password.equals(prefs.getString(PREF_PASSWORD, null))) {
            return;
        }

        prefs.edit()
                .putString(PREF_SSID, ssid)
                .putString(PREF_PASSWORD, password)
                .apply();

        Log.d(TAG, "Saved credentials for " + ssid);
    }

    private static String decodeHex(String hex) {
        if (hex.length() % 2 != 0) {
            throw new IllegalArgumentException("odd length");
        }

        byte[] bytes = new byte[hex.length() / 2];

        for (int i = 0; i < bytes.length; i++) {
            bytes[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }

        return new String(bytes, StandardCharsets.UTF_8);
    }

    private void closeSocket() {
        Socket current;

        synchronized (lock) {
            current = socket;
            socket = null;
        }

        if (current != null) {
            try {
                current.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void run() {
        while (running) {
            Network network;

            synchronized (lock) {
                while (running && wifiNetwork == null) {
                    try {
                        lock.wait();
                    } catch (InterruptedException e) {
                        return;
                    }
                }

                network = wifiNetwork;
            }

            if (!running) {
                return;
            }

            listener.onStatusChanged(Status.CONNECTING);

            try {
                connectAndRead(network);
            } catch (IOException e) {
                Log.d(TAG, "Socket error: " + e);
            }

            closeSocket();
            listener.onConnectionChanged(false);

            synchronized (lock) {
                serverCredentials = null;
                listener.onStatusChanged(wifiNetwork == null ? offWifiStatus() : Status.CONNECTING);
            }

            if (!running) {
                return;
            }

            try {
                Thread.sleep(RETRY_DELAY_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void connectAndRead(Network network) throws IOException {
        Socket newSocket = network.getSocketFactory().createSocket();

        synchronized (lock) {
            socket = newSocket;
        }

        newSocket.setTcpNoDelay(true);
        newSocket.connect(new InetSocketAddress(SERVER_HOST, SERVER_PORT), CONNECT_TIMEOUT_MS);

        Log.d(TAG, "Connected to " + SERVER_HOST + ":" + SERVER_PORT);
        listener.onConnectionChanged(true);
        listener.onStatusChanged(Status.CONNECTED);

        Thread keepalive = new Thread(() -> runKeepalive(network, newSocket), "pedal-keepalive-thread");
        keepalive.start();

        try {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(newSocket.getInputStream(), StandardCharsets.US_ASCII));
            String line;

            while (running && (line = reader.readLine()) != null) {
                handleLine(line.trim());
            }
        } finally {
            keepalive.interrupt();
        }
    }

    // runs until interrupted or the TCP socket closes
    private void runKeepalive(Network network, Socket tcpSocket) {
        try (DatagramSocket udp = new DatagramSocket()) {
            network.bindSocket(udp);

            DatagramPacket packet = new DatagramPacket(new byte[1], 1,
                    new InetSocketAddress(SERVER_HOST, SERVER_PORT));

            while (running && !tcpSocket.isClosed() && !Thread.currentThread().isInterrupted()) {
                udp.send(packet);
                Thread.sleep(KEEPALIVE_INTERVAL_MS);
            }
        } catch (IOException e) {
            Log.d(TAG, "Keepalive stopped: " + e);
        } catch (InterruptedException ignored) {
        }
    }

    private void handleLine(String line) {
        String[] parts = line.split(" ");

        if (parts.length == 3 && parts[0].equals("pedal")) {
            try {
                int index = Integer.parseInt(parts[1]);
                boolean pressed = parts[2].equals("1");

                listener.onPedalChanged(index, pressed);
            } catch (NumberFormatException e) {
                Log.w(TAG, "Bad pedal message: " + line);
            }

            return;
        }

        if (parts.length == 2 && parts[0].equals("click_freeze")) {
            try {
                listener.onClickFreezeChanged(Long.parseLong(parts[1]));
            } catch (NumberFormatException e) {
                Log.w(TAG, "Bad click_freeze message: " + line);
            }

            return;
        }

        if (parts.length == 3 && parts[0].equals("wifi")) {
            try {
                String ssid = decodeHex(parts[1]);
                String password = decodeHex(parts[2]);

                synchronized (lock) {
                    serverCredentials = new String[]{ssid, password};
                }

                saveCredentials(ssid, password);
            } catch (IllegalArgumentException e) {
                Log.w(TAG, "Bad wifi message: " + line);
            }

            return;
        }

        if (parts.length == 2 && parts[0].equals("mode")) {
            listener.onModeChanged(parts[1]);
            return;
        }

        Log.w(TAG, "Unknown message: " + line);
    }
}
