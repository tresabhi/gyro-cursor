package com.tresabhi.gyrocursor.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import android.bluetooth.BluetoothClass
import android.content.ActivityNotFoundException
import android.content.Intent
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.foundation.lazy.items
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.Card
import androidx.wear.compose.material3.CircularProgressIndicator
import androidx.wear.compose.material3.FilledTonalButton
import androidx.wear.compose.material3.Icon
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ProgressIndicatorDefaults
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.tresabhi.gyrocursor.R
import com.tresabhi.gyrocursor.SettingsActivity
import com.tresabhi.gyrocursor.ui.theme.GyroCursorTheme
import com.tresabhi.gyrocursor.ui.theme.StatusGood
import com.tresabhi.gyrocursor.ui.theme.StatusPending
import java.util.function.Consumer

enum class Tone { GOOD, PENDING, BAD }

data class Status(val value: String, val tone: Tone)

data class DeviceEntry(val address: String, val name: String, val deviceClass: Int)

// written from the UI thread by GyroService, read by Compose
class MainUiState {
    var hid by mutableStateOf(Status("initializing...", Tone.PENDING))
    var mode by mutableStateOf("cursor")
    var pedals by mutableStateOf(Status("not connected to Wi-Fi", Tone.BAD))
    var connectedAddress by mutableStateOf<String?>(null)
    // the device being paired with or connected to, until that lands or fails
    var connectingAddress by mutableStateOf<String?>(null)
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
    onSearchClick: Runnable,
    onDeviceClick: Consumer<String>,
) {
    activity.setContent {
        GyroCursorTheme {
            MainScreen(
                state,
                onModeClick = { onModeClick.run() },
                onSearchClick = { onSearchClick.run() },
            ) { onDeviceClick.accept(it) }
        }
    }
}

@Composable
private fun Tone.color(): Color = when (this) {
    Tone.GOOD -> StatusGood
    Tone.PENDING -> StatusPending
    Tone.BAD -> MaterialTheme.colorScheme.error
}

// The scaffold's padding, horizontal margins included, but like the settings
// app with enough room below the last item to scroll it to the middle.
@Composable
internal fun listPadding(contentPadding: PaddingValues): PaddingValues {
    val layoutDirection = LocalLayoutDirection.current
    val bottomPadding = LocalConfiguration.current.screenHeightDp.dp / 2 - ButtonDefaults.Height / 2

    return PaddingValues(
        start = contentPadding.calculateStartPadding(layoutDirection),
        top = contentPadding.calculateTopPadding(),
        end = contentPadding.calculateEndPadding(layoutDirection),
        bottom = maxOf(contentPadding.calculateBottomPadding(), bottomPadding),
    )
}

internal val StatusIconSize = 18.dp

// a cross, a spinner or a checkmark, tinted to match
@Composable
private fun StatusIcon(tone: Tone) {
    if (tone == Tone.PENDING) {
        CircularProgressIndicator(
            modifier = Modifier.size(StatusIconSize),
            colors = ProgressIndicatorDefaults.colors(indicatorColor = tone.color()),
            strokeWidth = 2.dp,
        )
    } else {
        Icon(
            painterResource(if (tone == Tone.GOOD) R.drawable.check_icon else R.drawable.close_icon),
            contentDescription = null,
            modifier = Modifier.size(StatusIconSize),
            tint = tone.color(),
        )
    }
}

// a tonal button with a chevron on the right, for one that opens another screen
@Composable
internal fun TransformingLazyColumnItemScope.SubmenuButton(
    onClick: () -> Unit,
    spec: TransformationSpec,
    label: String,
    secondaryLabel: String? = null,
    icon: (@Composable () -> Unit)? = null,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            icon?.invoke()
            Column(Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (secondaryLabel != null) {
                    Text(
                        secondaryLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Icon(
                painterResource(R.drawable.chevron_right_icon),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
        }
    }
}

// the title, the three status cards, settings and the devices header come first
private const val FirstDeviceIndex = 6

private fun String.sentenceCase(): String = replaceFirstChar { it.uppercase() }

@Composable
fun MainScreen(
    state: MainUiState,
    onModeClick: () -> Unit,
    onSearchClick: () -> Unit,
    onDeviceClick: (String) -> Unit,
) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()
    // the device pinned to the top of the list, which trails connectedAddress on
    // connect so the list can scroll up before the device moves
    var pinnedAddress by remember { mutableStateOf(state.connectedAddress) }
    // the pinned device leads the list, the rest keep the order they were found in
    val devices = state.devices.sortedByDescending { it.address == pinnedAddress }

    LaunchedEffect(state.connectedAddress) {
        val address = state.connectedAddress

        if (address == null) {
            pinnedAddress = null
        } else if (address != pinnedAddress) {
            // the list holds its place on the centered item, so center the device
            // where it is now; once pinned, it stays put while the rest of the
            // list slides around it, the same as when it drops back on disconnect
            val index = devices.indexOfFirst { it.address == address }

            if (index >= 0) {
                listState.animateScrollToItem(FirstDeviceIndex + index)
            }

            pinnedAddress = address
        }
    }

    AppScaffold {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            TransformingLazyColumn(state = listState, contentPadding = listPadding(contentPadding)) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Gyro Cursor", style = MaterialTheme.typography.titleMedium)
                    }
                }

                item { StatusCard("Bluetooth", state.hid, spec, onSearchClick) }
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

                // the mode only takes effect through the pedal server, so its icon
                // follows that link and the text says which mode it's in
                item { StatusCard("Mode", Status(state.mode, state.pedals.tone), spec, onModeClick) }

                item {
                    val context = LocalContext.current

                    SubmenuButton(
                        onClick = { context.startActivity(Intent(context, SettingsActivity::class.java)) },
                        spec = spec,
                        label = "Settings",
                        icon = {
                            Icon(
                                painterResource(R.drawable.settings_icon),
                                contentDescription = null,
                                modifier = Modifier.size(ButtonDefaults.IconSize),
                            )
                        },
                    )
                }

                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Devices")
                    }
                }

                if (devices.isEmpty()) {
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

                items(devices, key = { it.address }) { device ->
                    DeviceButton(
                        device = device,
                        connected = device.address == state.connectedAddress,
                        connecting = device.address == state.connectingAddress,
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
            StatusIcon(status.tone)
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
    connecting: Boolean,
    spec: TransformationSpec,
    onClick: () -> Unit,
) {
    // items draw in list order, so the connected device, moved to the top, would
    // otherwise slide up underneath the ones it passes
    val modifier = Modifier
        .fillMaxWidth()
        .transformedHeight(this, spec)
        .animateItem()
        .zIndex(if (connected) 1f else 0f)
    val transformation = SurfaceTransformation(spec)
    val label: @Composable RowScope.() -> Unit = {
        Text(device.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    val secondaryLabel: @Composable RowScope.() -> Unit = {
        Text(if (connected) "Connected" else device.address, maxLines = 1)
    }
    // the spinner takes the icon's exact size so nothing else in the button moves
    val icon: @Composable BoxScope.() -> Unit = {
        if (connecting) {
            CircularProgressIndicator(
                modifier = Modifier.size(ButtonDefaults.IconSize),
                strokeWidth = 2.dp,
            )
        } else {
            Icon(
                painterResource(deviceIcon(device.deviceClass)),
                contentDescription = null,
                modifier = Modifier.size(ButtonDefaults.IconSize),
            )
        }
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
