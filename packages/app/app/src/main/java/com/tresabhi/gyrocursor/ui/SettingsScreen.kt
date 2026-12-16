package com.tresabhi.gyrocursor.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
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
                        Text("Axes", style = MaterialTheme.typography.titleMedium)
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
                            label = { Text("Direction") },
                            secondaryLabel = {
                                // the default 2 line limit cuts this off
                                Text(
                                    "Right-hand rule rotation about ${AXIS_NAMES[abs(value) - 1].lowercase()} ${motion.verb} $direction",
                                    maxLines = Int.MAX_VALUE,
                                )
                            },
                        )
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

// a circle split into three 45 degree stripes, one per motion, each in the
// color of the axis that drives it, running light to dark for a "+" axis and
// dark to light for a "-" one
@Composable
fun AxesBadge(modifier: Modifier = Modifier) {
    val values = Motion.entries.map { AxisSettings.get(it) }

    Canvas(modifier.clip(CircleShape)) {
        val stripe = size.width * sqrt(2f) / values.size
        val radius = size.minDimension / 2

        rotate(45f) {
            for (index in values.indices) {
                val color = AXIS_COLORS[abs(values[index]) - 1]
                val light = lerp(color, Color.White, 0.15f)
                val dark = lerp(color, Color.Black, 0.2f)
                val ends = if (values[index] > 0) listOf(light, dark) else listOf(dark, light)

                drawRect(
                    Brush.verticalGradient(ends, startY = center.y - radius, endY = center.y + radius),
                    topLeft = Offset(center.x - stripe * values.size / 2 + stripe * index, center.y - size.height),
                    size = Size(stripe, size.height * 2),
                )
            }
        }
    }
}

// The watch's sensor axes, seen face on: x to the right, y towards 12 o'clock
// and z straight out of the screen, drawn in oblique projection.
@Composable
private fun AxesDiagram() {
    val measurer = rememberTextMeasurer()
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
            val away = (tips[index] - center).let { it / it.getDistance() } * 9.dp.toPx()
            val at = tips[index] + away
            drawText(label, topLeft = at - Offset(label.size.width / 2f, label.size.height / 2f))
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
