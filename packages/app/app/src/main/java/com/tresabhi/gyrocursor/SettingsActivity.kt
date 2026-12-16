package com.tresabhi.gyrocursor

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import com.tresabhi.gyrocursor.ui.SettingsScreen
import com.tresabhi.gyrocursor.ui.theme.GyroCursorTheme

// its own activity so the system's swipe-to-dismiss takes it back to the main screen
class SettingsActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        AxisSettings.load(this)

        setContent {
            GyroCursorTheme {
                SettingsScreen()
            }
        }
    }
}
