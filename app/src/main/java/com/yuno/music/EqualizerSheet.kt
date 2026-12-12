package com.yuno.music

import android.view.HapticFeedbackConstants
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

/**
 * Lightweight 120Hz 5-band Equalizer & Bass Boost sheet styled for Yuno's dark/frosted surfaces.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EqualizerSheet(
    onDismiss: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val enabled = AudioEffectsManager.enabled
    val presetName = AudioEffectsManager.presetName
    val bands = AudioEffectsManager.bandLevelsMb
    val minMb = AudioEffectsManager.minLevelMb
    val maxMb = AudioEffectsManager.maxLevelMb
    val bass = AudioEffectsManager.bassStrength
    val view = LocalView.current

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = c.surfaceContainerHigh,
        contentColor = c.onSurface,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp, vertical = 14.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(
                        text = "Equalizer",
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = c.onSurface,
                    )
                    Text(
                        text = if (enabled) "$presetName · 5-band EQ & Bass Boost" else "Off",
                        fontSize = 12.sp,
                        color = c.onSurfaceVariant,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = {
                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        AudioEffectsManager.resetFlat()
                    }) {
                        Text("Flat", fontWeight = FontWeight.SemiBold)
                    }
                    Spacer(Modifier.width(4.dp))
                    Switch(
                        checked = enabled,
                        onCheckedChange = {
                            view.performHapticFeedback(HapticFeedbackConstants.CONTEXT_CLICK)
                            AudioEffectsManager.setMasterEnabled(it)
                        },
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            val presetNames = remember { AudioEffectsManager.PRESETS + listOf(EqPreset("Custom", emptyList())) }
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(vertical = 2.dp),
            ) {
                items(presetNames, key = { it.name }) { preset ->
                    val selected = presetName.equals(preset.name, ignoreCase = true)
                    val clickable = preset.name != "Custom"
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(20.dp))
                            .background(
                                if (selected) c.primary.copy(alpha = 0.22f)
                                else c.surfaceContainerHighest.copy(alpha = 0.72f),
                            )
                            .border(
                                width = 0.75.dp,
                                color = if (selected) c.primary else c.outline.copy(alpha = 0.28f),
                                shape = RoundedCornerShape(20.dp),
                            )
                            .then(
                                if (clickable) {
                                    Modifier.clickable {
                                        view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                                        AudioEffectsManager.applyPreset(preset)
                                    }
                                } else {
                                    Modifier
                                },
                            )
                            .padding(horizontal = 14.dp, vertical = 7.dp),
                    ) {
                        Text(
                            text = preset.name,
                            fontSize = 12.sp,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                            color = if (selected) c.primary else c.onSurface,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .alpha(if (enabled) 1f else 0.48f),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AudioEffectsManager.BAND_LABELS.forEachIndexed { idx, label ->
                    val mb = bands.getOrElse(idx) { 0 }
                    val dbText = formatDbLabel(mb)
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            text = dbText,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = if (mb == 0) c.onSurfaceVariant else c.primary,
                            maxLines = 1,
                        )
                        Spacer(Modifier.height(6.dp))
                        VerticalEqSlider(
                            value = mb.toFloat(),
                            minValue = minMb.toFloat(),
                            maxValue = maxMb.toFloat(),
                            activeColor = c.primary,
                            trackColor = c.outline.copy(alpha = 0.35f),
                            enabled = enabled,
                            onValueChange = { v -> AudioEffectsManager.setBandLevel(idx, v.roundToInt()) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth(),
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = label,
                            fontSize = 11.sp,
                            color = c.onSurfaceVariant,
                            maxLines = 1,
                        )
                    }
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Bass Boost",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = c.onSurface,
                )
                Text(
                    text = "${(bass / 10f).roundToInt()}%",
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (bass > 0 && enabled) c.primary else c.onSurfaceVariant,
                )
            }
            Slider(
                value = bass.toFloat(),
                onValueChange = { AudioEffectsManager.setBassBoost(it.roundToInt()) },
                valueRange = 0f..1000f,
                colors = SliderDefaults.colors(
                    thumbColor = c.primary,
                    activeTrackColor = c.primary,
                    inactiveTrackColor = c.outline.copy(alpha = 0.35f),
                ),
            )
        }
    }
}

@Composable
private fun VerticalEqSlider(
    value: Float,
    minValue: Float,
    maxValue: Float,
    activeColor: Color,
    trackColor: Color,
    enabled: Boolean,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableFloatStateOf(1f) }
    val range = (maxValue - minValue).coerceAtLeast(1f)
    val fraction = ((value - minValue) / range).coerceIn(0f, 1f)

    fun updateFromY(y: Float) {
        val pad = 12f
        val usable = (heightPx - pad * 2).coerceAtLeast(1f)
        val norm = 1f - ((y - pad) / usable).coerceIn(0f, 1f)
        onValueChange(minValue + norm * range)
    }

    Box(
        modifier = modifier
            .onSizeChanged { heightPx = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(enabled, minValue, maxValue) {
                detectTapGestures { offset ->
                    updateFromY(offset.y)
                }
            }
            .pointerInput(enabled, minValue, maxValue) {
                detectVerticalDragGestures { change, _ ->
                    change.consume()
                    updateFromY(change.position.y)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val pad = 10.dp.toPx()
            val cx = size.width / 2f
            val top = pad
            val bottom = (size.height - pad).coerceAtLeast(top + 1f)
            val thumbY = bottom - fraction * (bottom - top)
            val centerY = bottom - ((0f - minValue) / range).coerceIn(0f, 1f) * (bottom - top)

            drawLine(
                color = trackColor,
                start = Offset(cx, top),
                end = Offset(cx, bottom),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = activeColor,
                start = Offset(cx, centerY),
                end = Offset(cx, thumbY),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawCircle(
                color = Color.White,
                radius = 7.dp.toPx(),
                center = Offset(cx, thumbY),
            )
            drawCircle(
                color = activeColor,
                radius = 4.5.dp.toPx(),
                center = Offset(cx, thumbY),
            )
        }
    }
}

private fun formatDbLabel(mb: Int): String {
    val db = mb / 100f
    return when {
        mb > 0 -> "+${"%.1f".format(db)}dB"
        mb < 0 -> "${"%.1f".format(db)}dB"
        else -> "0dB"
    }
}
