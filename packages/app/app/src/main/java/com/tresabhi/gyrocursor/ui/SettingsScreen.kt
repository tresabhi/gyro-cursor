package com.tresabhi.gyrocursor.ui

import android.graphics.Paint
import android.graphics.Rect
import android.graphics.Typeface
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.rotary.onRotaryScrollEvent
import androidx.wear.compose.foundation.lazy.TransformingLazyColumnItemScope
import androidx.wear.compose.material3.Dialog
import androidx.wear.compose.material3.LevelIndicatorDefaults
import androidx.wear.compose.material3.SliderDefaults
import androidx.wear.compose.material3.Stepper
import androidx.wear.compose.material3.StepperDefaults
import androidx.wear.compose.material3.StepperLevelIndicator
import androidx.wear.compose.material3.lazy.TransformationSpec
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.remember
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.wear.compose.foundation.lazy.TransformingLazyColumn
import androidx.wear.compose.foundation.lazy.rememberTransformingLazyColumnState
import androidx.wear.compose.material3.AppScaffold
import androidx.wear.compose.material3.ButtonDefaults
import androidx.wear.compose.material3.ListHeader
import androidx.wear.compose.material3.MaterialTheme
import androidx.wear.compose.material3.ScreenScaffold
import androidx.wear.compose.material3.SurfaceTransformation
import androidx.wear.compose.material3.SwitchButton
import androidx.wear.compose.material3.Text
import androidx.wear.compose.material3.Button
import androidx.wear.compose.material3.ButtonGroup
import androidx.wear.compose.material3.SwitchButtonColors
import androidx.wear.compose.material3.SwitchButtonDefaults
import androidx.wear.compose.material3.lazy.rememberTransformationSpec
import androidx.wear.compose.material3.lazy.transformedHeight
import com.tresabhi.gyrocursor.Acceleration
import com.tresabhi.gyrocursor.AxisSettings
import com.tresabhi.gyrocursor.Motion
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

// the usual x / y / z = red / green / blue, light enough for a black background
internal val AXIS_COLORS = listOf(Color(0xFFFF8A80), Color(0xFF8CD9A0), Color(0xFF82B1FF))
private val AXIS_NAMES = listOf("X", "Y", "Z")

@Composable
fun SettingsScreen() {
    val listState = rememberTransformingLazyColumnState()
    val spec = rememberTransformationSpec()

    AppScaffold {
        ScreenScaffold(scrollState = listState) { contentPadding ->
            TransformingLazyColumn(state = listState, contentPadding = listPadding(contentPadding)) {
                item {
                    ListHeader(
                        modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                        transformation = SurfaceTransformation(spec),
                    ) {
                        Text("Settings", style = MaterialTheme.typography.titleMedium)
                    }
                }

                item { AxesDiagram() }

                for (motion in Motion.entries) {
                    item {
                        ListHeader(
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                        ) {
                            Text(motion.label)
                        }
                    }

                    item { AxisPicker(motion) }

                    item {
                        val value = AxisSettings.get(motion)
                        val color = AXIS_COLORS[abs(value) - 1]
                        val direction = if (value > 0) motion.positive else motion.negative

                        SwitchButton(
                            checked = value < 0,
                            onCheckedChange = { AxisSettings.set(motion, -value) },
                            modifier = Modifier.fillMaxWidth().transformedHeight(this, spec),
                            transformation = SurfaceTransformation(spec),
                            colors = axisSwitchColors(color),
                            label = { Text("Reverse") },
                            secondaryLabel = {
                                // the default 2 line limit cuts this off
                                Text(
                                    "Right-hand rule rotation about ${AXIS_NAMES[abs(value) - 1].lowercase()} ${motion.verb} $direction",
                                    maxLines = Int.MAX_VALUE,
                                )
                            },
                        )
                    }

                    item { SpeedButton(motion, spec) }

                    Acceleration.of(motion)?.let { acceleration ->
                        item { AccelerationButton(acceleration, spec) }
                    }
                }

            }
        }
    }
}

// Wear's closest thing to a segmented control: a ButtonGroup, one button per
// axis, the selected one filled with that axis's color. Picking an axis keeps
// the current direction.
@Composable
private fun AxisPicker(motion: Motion) {
    val value = AxisSettings.get(motion)
    val sign = if (value < 0) -1 else 1

    ButtonGroup(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        for (index in AXIS_NAMES.indices) {
            val interactionSource = remember { MutableInteractionSource() }
            val selected = abs(value) == index + 1
            val colors = if (selected) {
                ButtonDefaults.buttonColors(containerColor = AXIS_COLORS[index], contentColor = Color.Black)
            } else {
                ButtonDefaults.filledTonalButtonColors()
            }

            Button(
                onClick = { AxisSettings.set(motion, sign * (index + 1)) },
                modifier = Modifier.animateWidth(interactionSource),
                interactionSource = interactionSource,
                colors = colors,
            ) {
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(AXIS_NAMES[index]) }
            }
        }
    }
}

// Material's advice on Wear: an inline Slider only for a handful of steps,
// a full-screen Stepper for anything finer. So a button in the axis's color
// shows the speed and opens a Stepper in the same color, which the crown also
// turns.
@Composable
private fun TransformingLazyColumnItemScope.SpeedButton(motion: Motion, spec: TransformationSpec) {
    val color = AXIS_COLORS[abs(AxisSettings.get(motion)) - 1]
    var open by remember { mutableStateOf(false) }
    val text = stepText(AxisSettings.speed(motion), motion.speedMax, motion.speedSteps)

    SubmenuButton(
        onClick = { open = true },
        spec = spec,
        label = "Speed",
        secondaryLabel = "$text ${motion.speedUnit}",
    )

    Dialog(visible = open, onDismissRequest = { open = false }) {
        ValueStepper(
            title = "${motion.label} speed",
            value = { AxisSettings.speed(motion) },
            onValueChange = { AxisSettings.setSpeed(motion, it) },
            max = motion.speedMax,
            steps = motion.speedSteps,
            unit = motion.speedUnit,
            color = color,
        )
    }
}

@Composable
private fun TransformingLazyColumnItemScope.AccelerationButton(acceleration: Acceleration, spec: TransformationSpec) {
    val motion = acceleration.motion
    val color = AXIS_COLORS[abs(AxisSettings.get(motion)) - 1]
    var open by remember { mutableStateOf(false) }
    val rate = AxisSettings.rate(acceleration)

    SubmenuButton(
        onClick = { open = true },
        spec = spec,
        label = "Acceleration",
        secondaryLabel = if (rate == 0f) "Off" else "${stepText(rate, acceleration.max, acceleration.steps)} ${acceleration.unit}",
    )

    Dialog(visible = open, onDismissRequest = { open = false }) {
        ValueStepper(
            title = "${motion.label} acceleration",
            value = { AxisSettings.rate(acceleration) },
            onValueChange = { AxisSettings.setRate(acceleration, it) },
            max = acceleration.max,
            steps = acceleration.steps,
            unit = acceleration.unit,
            color = color,
        )
    }
}

private const val CROWN_PX_PER_STEP = 24f

// a full-screen Stepper from 0 to max, which the crown also turns
@Composable
private fun ValueStepper(
    title: String,
    value: () -> Float,
    onValueChange: (Float) -> Unit,
    max: Float,
    steps: Int,
    unit: String,
    color: Color,
) {
    val range = 0f..max
    val step = max / (steps + 1)
    val focusRequester = remember { FocusRequester() }
    var crown by remember { mutableFloatStateOf(0f) }

    fun nudge(count: Int) {
        val next = (value() + count * step).coerceIn(range)
        // snap so repeated float steps don't drift off the grid
        onValueChange((Math.round(next / step) * step).coerceIn(range))
    }

    Box(
        Modifier
            .fillMaxSize()
            .onRotaryScrollEvent {
                crown += it.verticalScrollPixels
                val count = (crown / CROWN_PX_PER_STEP).toInt()

                if (count != 0) {
                    crown -= count * CROWN_PX_PER_STEP
                    nudge(count)
                }

                true
            }
            .focusRequester(focusRequester)
            .focusable(),
    ) {
        Stepper(
            value = value(),
            onValueChange = { onValueChange(it.coerceIn(range)) },
            steps = steps,
            valueRange = range,
            decreaseIcon = { SliderDefaults.DecreaseIcon() },
            increaseIcon = { SliderDefaults.IncreaseIcon() },
            colors = StepperDefaults.colors(buttonContainerColor = color, buttonIconColor = Color.Black),
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, style = MaterialTheme.typography.labelMedium)
                Text(stepText(value(), max, steps), style = MaterialTheme.typography.displaySmall, color = color)
                Text(unit, style = MaterialTheme.typography.bodySmall)
            }
        }
        StepperLevelIndicator(
            value = value,
            valueRange = range,
            modifier = Modifier.align(Alignment.CenterStart),
            colors = LevelIndicatorDefaults.colors(indicatorColor = color),
        )
    }

    LaunchedEffect(Unit) { focusRequester.requestFocus() }
}

// whole numbers when the steps are whole, one decimal otherwise
private fun stepText(value: Float, max: Float, steps: Int): String {
    val wholeSteps = max / (steps + 1) >= 1f

    return (if (wholeSteps) "%.0f" else "%.1f").format(value)
}

// the whole card takes the axis's color; the switch alone shows on/off
@Composable
private fun axisSwitchColors(color: Color): SwitchButtonColors {
    val ink = Color.Black

    return SwitchButtonDefaults.switchButtonColors(
        checkedContainerColor = color,
        checkedContentColor = ink,
        checkedSecondaryContentColor = ink.copy(alpha = 0.7f),
        checkedThumbColor = color,
        checkedThumbIconColor = ink,
        checkedTrackColor = ink,
        checkedTrackBorderColor = ink,
        uncheckedContainerColor = color,
        uncheckedContentColor = ink,
        uncheckedSecondaryContentColor = ink.copy(alpha = 0.7f),
        uncheckedThumbColor = ink,
        uncheckedTrackColor = Color.Transparent,
        uncheckedTrackBorderColor = ink,
    )
}

private val LABEL_GAP = 5.dp

// The watch's sensor axes, seen face on: x to the right, y towards 12 o'clock
// and z straight out of the screen, drawn in oblique projection.
@Composable
private fun AxesDiagram() {
    val measurer = rememberTextMeasurer()
    val inkPaint = remember { Paint().apply { typeface = Typeface.DEFAULT_BOLD } }
    val outline = MaterialTheme.colorScheme.outline
    val surface = MaterialTheme.colorScheme.surfaceContainer

    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
            .size(130.dp),
    ) {
        val unit = size.height
        val center = Offset(size.width / 2, size.height / 2)
        val faceRadius = unit * 0.26f
        val strapWidth = faceRadius * 1.1f
        val strokeWidth = 1.5.dp.toPx()

        // strap, then the case on top of it
        for (direction in listOf(-1, 1)) {
            val top = if (direction < 0) 0f else center.y
            drawRoundRect(
                color = surface,
                topLeft = Offset(center.x - strapWidth / 2, top),
                size = Size(strapWidth, center.y),
                cornerRadius = CornerRadius(strapWidth / 4),
            )
        }
        // scroll notch on the right edge, tucked under the case
        val notchSize = Size(faceRadius * 0.22f, faceRadius * 0.4f)
        val notchTopLeft = Offset(center.x + faceRadius - notchSize.width / 2, center.y - notchSize.height / 2)
        val notchCorner = CornerRadius(notchSize.width / 3)
        drawRoundRect(surface, notchTopLeft, notchSize, notchCorner)
        drawRoundRect(outline, notchTopLeft, notchSize, notchCorner, style = Stroke(strokeWidth))

        drawCircle(surface, faceRadius, center)
        drawCircle(outline, faceRadius, center, style = Stroke(strokeWidth))

        val length = unit * 0.44f
        val zAngle = Math.toRadians(135.0)
        val tips = listOf(
            center + Offset(length, 0f),
            center + Offset(0f, -length),
            center + Offset((cos(zAngle) * length * 0.8).toFloat(), (sin(zAngle) * length * 0.8).toFloat()),
        )

        for (index in tips.indices) {
            drawArrow(center, tips[index], AXIS_COLORS[index], 2.5.dp.toPx())

            val label = measurer.measure(
                AXIS_NAMES[index].lowercase(),
                TextStyle(color = AXIS_COLORS[index], fontSize = 13.sp, fontWeight = FontWeight.Bold),
            )
            // space the letter's ink, not its line box, from the tip: the box
            // has room for ascenders and descenders, so "y"'s tail would sit
            // closer to its arrow than "x" does to its own
            val ink = Rect()
            inkPaint.textSize = 13.sp.toPx()
            inkPaint.getTextBounds(label.layoutInput.text.text, 0, 1, ink)
            val inkCenter = Offset(ink.exactCenterX(), label.firstBaseline + ink.exactCenterY())
            val direction = (tips[index] - center).let { it / it.getDistance() }
            val reach = abs(direction.x) * ink.width() / 2 + abs(direction.y) * ink.height() / 2
            val at = tips[index] + direction * (LABEL_GAP.toPx() + reach)
            drawText(label, topLeft = at - inkCenter)
        }

        drawCircle(outline, 2.5.dp.toPx(), center)
    }
}

private fun DrawScope.drawArrow(from: Offset, to: Offset, color: Color, width: Float) {
    val direction = (to - from).let { it / it.getDistance() }
    val normal = Offset(-direction.y, direction.x)
    val headLength = width * 3.2f
    val base = to - direction * headLength

    drawLine(color, from, base, width, StrokeCap.Round)

    val head = Path().apply {
        moveTo(to.x, to.y)
        lineTo(base.x + normal.x * headLength * 0.6f, base.y + normal.y * headLength * 0.6f)
        lineTo(base.x - normal.x * headLength * 0.6f, base.y - normal.y * headLength * 0.6f)
        close()
    }
    drawPath(head, color)
}
