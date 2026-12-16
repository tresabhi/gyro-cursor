package com.tresabhi.gyrocursor

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableIntStateOf

// What each gyroscope axis can drive. A right-hand rule rotation about a
// "+" axis goes the positive way (right / down / scroll up), about a "-"
// axis the negative way.
enum class Motion(
    val label: String,
    val verb: String,
    val positive: String,
    val negative: String,
    val key: String,
    val default: Int,
) {
    CURSOR_X("Cursor X", "moves", "right", "left", "cursor_x_axis", -3),
    CURSOR_Y("Cursor Y", "moves", "down", "up", "cursor_y_axis", -1),
    SCROLL("Scroll", "scrolls", "up", "down", "scroll_axis", 1),
}

// Which gyroscope axis drives each motion, as sign * (1 + axis index), so
// "+x" is 1 and "-z" is -3. Kept in SharedPreferences across launches;
// Compose state, so the settings screen follows it, and safe to read from
// the HID thread.
object AxisSettings {
    private const val PREFS_NAME = "settings"

    private var prefs: SharedPreferences? = null
    private val values: Map<Motion, MutableIntState> =
        Motion.entries.associateWith { mutableIntStateOf(it.default) }

    @JvmStatic
    @Synchronized
    fun load(context: Context) {
        if (prefs != null) {
            return
        }

        val loaded = context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs = loaded

        for ((motion, state) in values) {
            val value = loaded.getInt(motion.key, motion.default)
            state.intValue = if (isValid(value)) value else motion.default
        }
    }

    @JvmStatic
    fun get(motion: Motion): Int = values.getValue(motion).intValue

    @JvmStatic
    fun set(motion: Motion, value: Int) {
        require(isValid(value)) { "Bad axis $value" }

        values.getValue(motion).intValue = value
        prefs?.edit()?.putInt(motion.key, value)?.apply()
    }

    // "+x", "-z", etc.
    @JvmStatic
    fun name(value: Int): String = (if (value > 0) "+" else "-") + "xyz"[Math.abs(value) - 1]

    private fun isValid(value: Int): Boolean = value != 0 && Math.abs(value) <= 3
}
