package com.tresabhi.gyrocursor.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.bluetooth.BluetoothClass
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.tresabhi.gyrocursor.R
import com.tresabhi.gyrocursor.ui.theme.GyroCursorTheme
import com.tresabhi.gyrocursor.ui.theme.StatusGood
import com.tresabhi.gyrocursor.ui.theme.StatusPending
import java.util.function.Consumer
import kotlinx.coroutines.launch

enum class Tone { GOOD, PENDING, BAD }

data class Status(val value: String, val tone: Tone)

data class DeviceEntry(val address: String, val name: String, val deviceClass: Int)

// written from the UI thread by MainActivity, read by Compose
class MainUiState {
    var hid by mutableStateOf(Status("initializing...", Tone.PENDING))
    var mode by mutableStateOf(Status("cursor", Tone.GOOD))
    var pedals by mutableStateOf(Status("not connected to Wi-Fi", Tone.BAD))
    var connectedAddress by mutableStateOf<String?>(null)
    val devices = mutableStateListOf<DeviceEntry>()

    fun putDevice(address: String, name: String, deviceClass: Int) {
        val index = devices.indexOfFirst { it.address == address }
        val entry = DeviceEntry(address, name, deviceClass)

        if (index < 0) {
            devices.add(entry)
        } else if (devices[index] != entry) {
            devices[index] = entry
        }
    }
}

fun showMainScreen(
    activity: ComponentActivity,
    state: MainUiState,
    onModeClick: Runnable,
    onDeviceClick: Consumer<String>,
) {
    activity.setContent {
        GyroCursorTheme {
            MainScreen(state, onModeClick = { onModeClick.run() }) { onDeviceClick.accept(it) }
        }
    }
}

@Composable
private fun Tone.color(): Color = when (this) {
    Tone.GOOD -> StatusGood
    Tone.PENDING -> StatusPending
    Tone.BAD -> MaterialTheme.colorScheme.error
}

private fun String.sentenceCase(): String = replaceFirstChar { it.uppercase() }

// header, 3 status cards and the "Devices" header come before the first device
private const val FIRST_DEVICE_INDEX = 5

@Composable
fun MainScreen(state: MainUiState, onModeClick: () -> Unit, onDeviceClick: (String) -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    val scope = rememberCoroutineScope()

    AppScaffold {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            // like the settings app, leave enough room below the last item to scroll it to the middle
            val bottomPadding = LocalConfiguration.current.screenHeightDp.dp / 2 - ButtonDefaults.Height / 2
            val padding = PaddingValues(
                top = contentPadding.calculateTopPadding(),
                bottom = maxOf(contentPadding.calculateBottomPadding(), bottomPadding),
            )

            TransformingLazyColumn(state = listState, contentPadding = padding) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Gyro Cursor", style = MaterialTheme.typography.titleMedium)
                    }
                }

                item { StatusCard("Mode", state.mode, spec, onModeClick) }
                item {
                    StatusCard("Bluetooth HID", state.hid, spec) {
                        scope.launch { listState.animateScrollToItem(FIRST_DEVICE_INDEX) }
                    }
                }
                item {
                    val context = LocalContext.current

                    StatusCard("Pedals", state.pedals, spec) {
                        try {
                            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS))
                        } catch (e: ActivityNotFoundException) {
                            context.startActivity(Intent(Settings.ACTION_SETTINGS))
                        }
                    }
                }

                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Devices")
                    }
                }

                if (state.devices.isEmpty()) {
                    item {
                        Text(
                            "Looking for devices...",
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                            textAlign = TextAlign.Center,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                items(state.devices, key = { it.address }) { device ->
                    DeviceButton(
                        device = device,
                        connected = device.address == state.connectedAddress,
                        spec = spec,
                        onClick = { onDeviceClick(device.address) },
                    )
                }
            }
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.StatusCard(
    label: String,
    status: Status,
    spec: TransformationSpec,
    onClick: () -> Unit = {},
) {
    Card(
        onClick = onClick,
        // any explicit min height stops Card's built-in defaultMinSize, so it hugs its content
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec).heightIn(min = 1.dp),
        transformation = SurfaceTransformation(spec),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                Modifier
                    .size(10.dp)
                    .background(status.tone.color(), CircleShape)
            )
            Column {
                Text(
                    label,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    status.value.sentenceCase(),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.DeviceButton(
    device: DeviceEntry,
    connected: Boolean,
    spec: TransformationSpec,
    onClick: () -> Unit,
) {
    val modifier = Modifier.fillMaxWidth().transformedHeight(this, spec)
    val transformation = SurfaceTransformation(spec)
    val label: @Composable RowScope.() -> Unit = {
        Text(device.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val secondaryLabel: @Composable RowScope.() -> Unit = {
        Text(if (connected) "Connected" else device.address, maxLines = 1)
    }
    val icon: @Composable BoxScope.() -> Unit = {
        Icon(
            painterResource(deviceIcon(device.deviceClass)),
            contentDescription = null,
            modifier = Modifier.size(ButtonDefaults.IconSize),
        )
    }

    // the connected device gets the filled, primary-colored treatment
    if (connected) {
        Button(
            onClick = onClick,
            modifier = modifier,
            transformation = transformation,
            secondaryLabel = secondaryLabel,
            icon = icon,
            label = label,
        )
    } else {
        FilledTonalButton(
            onClick = onClick,
            modifier = modifier,
            transformation = transformation,
            secondaryLabel = secondaryLabel,
            icon = icon,
            label = label,
        )
    }
}

// the class is self-reported, so anything unrecognised falls back to a generic bluetooth icon
private fun deviceIcon(deviceClass: Int): Int = when (deviceClass) {
    BluetoothClass.Device.COMPUTER_LAPTOP -> R.drawable.laptop_icon
    BluetoothClass.Device.COMPUTER_HANDHELD_PC_PDA,
    BluetoothClass.Device.COMPUTER_PALM_SIZE_PC_PDA -> R.drawable.tablet_icon
    else -> when (deviceClass and 0x1F00) {
        BluetoothClass.Device.Major.COMPUTER -> R.drawable.desktop_icon
        BluetoothClass.Device.Major.PHONE -> R.drawable.phone_icon
        BluetoothClass.Device.Major.AUDIO_VIDEO -> R.drawable.headphones_icon
        BluetoothClass.Device.Major.WEARABLE -> R.drawable.watch_icon
        else -> R.drawable.bluetooth_icon
    }
}
