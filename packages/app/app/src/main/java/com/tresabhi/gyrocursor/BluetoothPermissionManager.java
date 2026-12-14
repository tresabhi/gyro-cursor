package com.tresabhi.gyrocursor;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.pm.PackageManager;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import java.util.ArrayList;
import java.util.List;

public class BluetoothPermissionManager {
    public static final int REQUEST_BLUETOOTH_PERMISSIONS = 100;

    // BLUETOOTH_SCAN is declared neverForLocation, so no location permission
    // is needed on API 31+
    private static final String[] BLUETOOTH_PERMISSIONS = {
            Manifest.permission.BLUETOOTH_SCAN,
            Manifest.permission.BLUETOOTH_CONNECT,
            Manifest.permission.BLUETOOTH_ADVERTISE
    };

    // optional: without it the foreground service still runs, its
    // notification just stays hidden
    private static final String NOTIFICATION_PERMISSION = Manifest.permission.POST_NOTIFICATIONS;

    private final Activity activity;

    public BluetoothPermissionManager(Activity activity) {
        this.activity = activity;
    }

    private static boolean isGranted(Context context, String permission) {
        return ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED;
    }

    public static boolean hasBluetooth(Context context) {
        for (String permission : BLUETOOTH_PERMISSIONS) {
            if (!isGranted(context, permission)) {
                return false;
            }
        }

        return true;
    }

    // returns true if the Bluetooth permissions are already granted; otherwise
    // requests whatever is missing and the result arrives in
    // onRequestPermissionsResult
    public boolean checkAndRequestPermissions() {
        List<String> permissionsToRequest = new ArrayList<>();

        for (String permission : BLUETOOTH_PERMISSIONS) {
            if (!isGranted(activity, permission)) {
                permissionsToRequest.add(permission);
            }
        }

        boolean bluetoothGranted = permissionsToRequest.isEmpty();

        if (!isGranted(activity, NOTIFICATION_PERMISSION)) {
            permissionsToRequest.add(NOTIFICATION_PERMISSION);
        }

        if (!permissionsToRequest.isEmpty()) {
            ActivityCompat.requestPermissions(
                    activity,
                    permissionsToRequest.toArray(new String[0]),
                    REQUEST_BLUETOOTH_PERMISSIONS
            );
        }

        return bluetoothGranted;
    }
}
