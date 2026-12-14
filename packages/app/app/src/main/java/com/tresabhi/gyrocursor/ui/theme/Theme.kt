package com.tresabhi.gyrocursor.ui.theme

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.wear.compose.material3.ColorScheme
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.dynamicColorScheme

// status colors sit outside the Material scheme, which has no success/warning roles
val StatusGood = Color(0xFF8CD9A0)
val StatusPending = Color(0xFFF2D36B)

// follows the watch face's colors when the system offers them
@Composable
fun GyroCursorTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val colorScheme = remember(context) { dynamicColorScheme(context) ?: ColorScheme() }

    MaterialTheme(colorScheme = colorScheme, content = content)
}
