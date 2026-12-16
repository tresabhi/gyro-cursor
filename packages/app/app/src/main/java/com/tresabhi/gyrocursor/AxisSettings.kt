package com.tresabhi.gyrocursor

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.MutableIntState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf

// What each gyroscope axis can drive. A right-hand rule rotation about a
// "+" axis goes the positive way (right / down / scroll up), about a "-"
// axis the negative way.
//
// Speed is in notches per degree for the cursor (mouse counts per degree of
// rotation) and notches per second per degree past the deadzone for scroll
// (wheel ticks).
enum class Motion(
    val label: String,
    val verb: String,
    val positive: String,
    val negative: String,
    val key: String,
    val default: Int,
    val speedKey: String,
    val speedDefault: Float,
    val speedMax: Float,
    val speedSteps: Int,
    val speedUnit: String,
) {
    CURSOR_X("Cursor X", "moves", "right", "left", "cursor_x_axis", -3, "cursor_x_speed", 16f, 60f, 59, "notches/deg"),
    CURSOR_Y("Cursor Y", "moves", "down", "up", "cursor_y_axis", -1, "cursor_y_speed", 16f, 60f, 59, "notches/deg"),
    SCROLL("Scroll", "scrolls", "up", "down", "scroll_axis", 1, "scroll_speed", 0.4f, 2f, 19, "notches/s per deg"),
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
    private val speeds: Map<Motion, MutableFloatState> =
        Motion.entries.associateWith { mutableFloatStateOf(it.speedDefault) }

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

        for ((motion, state) in speeds) {
            val speed = loaded.getFloat(motion.speedKey, motion.speedDefault)
            state.floatValue = if (isValidSpeed(motion, speed)) speed else motion.speedDefault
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

    @JvmStatic
    fun speed(motion: Motion): Float = speeds.getValue(motion).floatValue

    @JvmStatic
    fun setSpeed(motion: Motion, speed: Float) {
        require(isValidSpeed(motion, speed)) { "Bad speed $speed" }

        speeds.getValue(motion).floatValue = speed
        prefs?.edit()?.putFloat(motion.speedKey, speed)?.apply()
    }

    // "+x", "-z", etc.
    @JvmStatic
    fun name(value: Int): String = (if (value > 0) "+" else "-") + "xyz"[Math.abs(value) - 1]

    private fun isValid(value: Int): Boolean = value != 0 && Math.abs(value) <= 3

    private fun isValidSpeed(motion: Motion, speed: Float): Boolean = speed in 0f..motion.speedMax
}
