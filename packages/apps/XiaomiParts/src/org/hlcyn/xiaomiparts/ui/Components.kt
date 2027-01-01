/*
 * Copyright (C) 2026 Halcyon Project
 *
 * SPDX-License-Identifier: Apache-2.0
 */

package org.hlcyn.xiaomiparts.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.dp
import com.android.settingslib.spa.framework.compose.thenIf
import com.android.settingslib.spa.framework.theme.SettingsDimension
import com.android.settingslib.spa.framework.theme.SettingsOpacity.alphaForEnabled
import com.android.settingslib.spa.framework.theme.SettingsShape
import com.android.settingslib.spa.framework.theme.SettingsSpace
import com.android.settingslib.spa.framework.theme.isSpaExpressiveEnabled
import com.android.settingslib.spa.widget.ui.SettingsBody
import com.android.settingslib.spa.widget.ui.SettingsTitle
import kotlin.math.roundToInt

@Composable
fun AppIconImage(
    drawable: Drawable,
    modifier: Modifier = Modifier.size(SettingsDimension.appIconItemSize),
) {
    val imageBitmap = remember(drawable) { drawable.toBitmap().asImageBitmap() }
    Image(
        bitmap = imageBitmap,
        contentDescription = null,
        modifier = modifier,
    )
}

private fun Drawable.toBitmap(): Bitmap {
    if (this is BitmapDrawable && bitmap != null) return bitmap
    val w = intrinsicWidth.coerceAtLeast(96)
    val h = intrinsicHeight.coerceAtLeast(96)
    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    setBounds(0, 0, canvas.width, canvas.height)
    draw(canvas)
    return bmp
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RangeSliderPreference(
    title: String,
    value: Int,
    valueRange: IntRange,
    enabled: Boolean = true,
    icon: (@Composable () -> Unit)? = null,
    summary: String? = null,
    formatValue: (Int) -> String = { it.toString() },
    showTicks: Boolean = (valueRange.last - valueRange.first) in 1..10,
    onValueChanged: (Int) -> Unit,
) {
    var sliderPos by remember(value) { mutableFloatStateOf(value.toFloat()) }
    var lastDispatched by remember(value) { mutableIntStateOf(value) }
    val context = LocalContext.current

    val displayInt = sliderPos.roundToInt().coerceIn(valueRange.first, valueRange.last)
    val statusText = formatValue(displayInt)

    val interactionSource = remember { MutableInteractionSource() }
    val isPressed by interactionSource.collectIsPressedAsState()
    val isDragged by interactionSource.collectIsDraggedAsState()
    val showIndicator = (isPressed || isDragged) && enabled

    val alphaModifier = Modifier.alphaForEnabled(enabled)
    val surfaceBright = MaterialTheme.colorScheme.surfaceBright
    val steps = if (showTicks) (valueRange.last - valueRange.first - 1).coerceAtLeast(0) else 0

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .thenIf(isSpaExpressiveEnabled) {
                Modifier
                    .heightIn(min = SettingsDimension.preferenceMinHeight)
                    .background(
                        color = surfaceBright,
                        shape = SettingsShape.CornerExtraSmall2,
                    )
            }
            .padding(end = SettingsDimension.itemPaddingEnd)
            .padding(vertical = SettingsDimension.itemPaddingVertical)
            .semantics(mergeDescendants = true) {
                contentDescription = title
                stateDescription = statusText
            },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Box(
                modifier = alphaModifier.size(SettingsDimension.itemIconContainerSize),
                contentAlignment = Alignment.Center,
            ) {
                icon()
            }
        } else {
            Spacer(modifier = Modifier.width(SettingsDimension.itemPaddingStart))
        }

        Column(
            modifier = alphaModifier
                .weight(1f)
                .padding(end = SettingsSpace.small1),
        ) {
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    SettingsTitle(title = title, useMediumWeight = true)
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (!summary.isNullOrEmpty()) {
                SettingsBody(body = summary)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Slider(
                value = sliderPos,
                onValueChange = { next ->
                    if (!enabled) return@Slider
                    sliderPos = next
                    val rounded = next.roundToInt().coerceIn(valueRange.first, valueRange.last)
                    if (rounded != lastDispatched) {
                        lastDispatched = rounded
                        PartsHaptics.performSliderTick(context)
                        onValueChanged(rounded)
                    }
                },
                onValueChangeFinished = {
                    val rounded = sliderPos.roundToInt().coerceIn(valueRange.first, valueRange.last)
                    sliderPos = rounded.toFloat()
                    if (rounded != lastDispatched) {
                        lastDispatched = rounded
                        PartsHaptics.performSliderTick(context)
                        onValueChanged(rounded)
                    }
                },
                valueRange = valueRange.first.toFloat()..valueRange.last.toFloat(),
                steps = steps,
                enabled = enabled,
                interactionSource = interactionSource,
                colors = SliderDefaults.colors(
                    thumbColor = MaterialTheme.colorScheme.primary,
                    activeTrackColor = MaterialTheme.colorScheme.primary,
                    inactiveTrackColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                thumb = {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(width = 4.dp, height = 36.dp),
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 4.dp, height = 36.dp)
                                .background(
                                    color = if (enabled) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
                                    },
                                    shape = RoundedCornerShape(2.dp),
                                )
                        )
                        if (showIndicator) {
                            Box(
                                modifier = Modifier.layout { measurable, _ ->
                                    val placeable = measurable.measure(Constraints())
                                    layout(0, 0) {
                                        placeable.placeRelative(
                                            (4.dp.roundToPx() - placeable.width) / 2,
                                            -placeable.height - 10.dp.roundToPx(),
                                        )
                                    }
                                }
                            ) {
                                Surface(
                                    shape = RoundedCornerShape(8.dp),
                                    color = MaterialTheme.colorScheme.inverseSurface,
                                    shadowElevation = 2.dp,
                                ) {
                                    Text(
                                        text = statusText,
                                        color = MaterialTheme.colorScheme.inverseOnSurface,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    )
                                }
                            }
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
