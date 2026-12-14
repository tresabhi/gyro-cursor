package com.tresabhi.gyrocursor;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;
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

    public enum Status {
        // not connected to the server's access point
        WAITING_FOR_WIFI,
        // on the access point, but the TCP socket isn't up yet
        CONNECTING,
        CONNECTED,
    }

    public interface Listener {
        void onPedalChanged(int index, boolean pressed);

        // "off", "cursor" or "scroll"; the server owns this state
        void onModeChanged(String mode);

        void onClickFreezeChanged(long ms);

        void onAxesChanged(String cursorX, String cursorY, String scroll);

        void onConnectionChanged(boolean connected);

        // called from background threads
        void onStatusChanged(Status status);
    }

    private final ConnectivityManager connectivityManager;
    private final Listener listener;
    // keeps the Wi-Fi radio out of power save, which otherwise batches
    // incoming packets and adds 100ms+ of jittery latency
    private final WifiManager.WifiLock wifiLock;

    private final Object lock = new Object();
    private volatile boolean running = false;
    private Network wifiNetwork;
    private Socket socket;
    private Thread thread;

    private final ConnectivityManager.NetworkCallback networkCallback = new ConnectivityManager.NetworkCallback() {
        @Override
        public void onAvailable(Network network) {
            Log.d(TAG, "Wi-Fi network available: " + network);

            synchronized (lock) {
                wifiNetwork = network;
                lock.notifyAll();
            }
        }

        @Override
        public void onLost(Network network) {
            Log.d(TAG, "Wi-Fi network lost: " + network);

            synchronized (lock) {
                if (network.equals(wifiNetwork)) {
                    wifiNetwork = null;
                    listener.onStatusChanged(Status.WAITING_FOR_WIFI);
                }
            }

            closeSocket();
        }
    };

    public PedalSocketClient(Context context, Listener listener) {
        this.connectivityManager = context.getSystemService(ConnectivityManager.class);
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
            lock.notifyAll();
        }

        closeSocket();

        if (thread != null) {
            thread.interrupt();
            thread = null;
        }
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
                listener.onStatusChanged(wifiNetwork == null ? Status.WAITING_FOR_WIFI : Status.CONNECTING);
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

        if (parts.length == 4 && parts[0].equals("axes")) {
            listener.onAxesChanged(parts[1], parts[2], parts[3]);
            return;
        }

        if (parts.length == 2 && parts[0].equals("mode")) {
            listener.onModeChanged(parts[1]);
            return;
        }

        Log.w(TAG, "Unknown message: " + line);
    }
}
