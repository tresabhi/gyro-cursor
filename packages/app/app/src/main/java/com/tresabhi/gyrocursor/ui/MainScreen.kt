package com.tresabhi.gyrocursor.ui

import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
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

enum class Tone { GOOD, PENDING, BAD }

data class Status(val value: String, val tone: Tone)

data class DeviceEntry(val address: String, val name: String)

// written from the UI thread by MainActivity, read by Compose
class MainUiState {
    var hid by mutableStateOf(Status("initializing...", Tone.PENDING))
    var mode by mutableStateOf(Status("cursor", Tone.GOOD))
    var pedals by mutableStateOf(Status("not connected to Wi-Fi", Tone.BAD))
    var connectedAddress by mutableStateOf<String?>(null)
    val devices = mutableStateListOf<DeviceEntry>()

    fun putDevice(address: String, name: String) {
        val index = devices.indexOfFirst { it.address == address }
        val entry = DeviceEntry(address, name)

        if (index < 0) {
            devices.add(entry)
        } else if (devices[index] != entry) {
            devices[index] = entry
        }
    }
}

fun showMainScreen(activity: ComponentActivity, state: MainUiState, onDeviceClick: Consumer<String>) {
    activity.setContent {
        GyroCursorTheme {
            MainScreen(state) { onDeviceClick.accept(it) }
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

@Composable
fun MainScreen(state: MainUiState, onDeviceClick: (String) -> Unit) {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    AppScaffold {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            TransformingLazyColumn(state = listState, contentPadding = contentPadding) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Gyro Cursor", style = MaterialTheme.typography.titleMedium)
                    }
                }

                item { ModeCard(state.mode, spec) }
                item { StatusCard("Bluetooth HID", state.hid, spec) }
                item { StatusCard("Pedals", state.pedals, spec) }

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
private fun TransformingLazyColumnItemScope.ModeCard(
    mode: Status,
    spec: TransformationSpec,
) {
    Card(
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
        transformation = SurfaceTransformation(spec),
    ) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Mode",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                mode.value.sentenceCase(),
                style = MaterialTheme.typography.displaySmall,
                color = mode.tone.color(),
            )
        }
    }
}

@Composable
private fun TransformingLazyColumnItemScope.StatusCard(
    label: String,
    status: Status,
    spec: TransformationSpec,
) {
    Card(
        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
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
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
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
            painterResource(R.drawable.computer_icon),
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
