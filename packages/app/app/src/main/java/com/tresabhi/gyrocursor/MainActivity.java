package com.tresabhi.gyrocursor;

import android.os.Bundle;

import androidx.activity.ComponentActivity;

import com.tresabhi.gyrocursor.ui.MainScreenKt;
import com.tresabhi.gyrocursor.ui.Status;
import com.tresabhi.gyrocursor.ui.Tone;

// Just the UI: GyroService does the work, so it carries on in the background.
public class MainActivity extends ComponentActivity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        AxisSettings.load(this);

        MainScreenKt.showMainScreen(this, GyroService.ui, () -> {
            GyroService service = GyroService.getInstance();

            if (service != null) {
                service.onModeClick();
            }
        }, () -> {
            GyroService service = GyroService.getInstance();

            if (service != null) {
                service.onSearchClick();
            }
        }, address -> {
            GyroService service = GyroService.getInstance();

            if (service != null) {
                service.onDeviceClick(address);
            }
        });

        // requesting is asynchronous; once the user responds the activity
        // resumes, and onResume starts the service
        if (!new BluetoothPermissionManager(this).checkAndRequestPermissions()) {
            GyroService.ui.setHid(new Status("waiting for Bluetooth permissions...", Tone.PENDING));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        if (requestCode == BluetoothPermissionManager.REQUEST_BLUETOOTH_PERMISSIONS
                && !BluetoothPermissionManager.hasBluetooth(this)) {
            GyroService.ui.setHid(new Status("Bluetooth permissions denied", Tone.BAD));
        }
    }

    @Override
    protected void onResume() {
        super.onResume();

        if (BluetoothPermissionManager.hasBluetooth(this)) {
            GyroService.start(this);
        }
    }
}
