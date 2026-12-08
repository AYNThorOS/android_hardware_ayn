/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.joystick.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt
import org.thoros.center.R

/** Shows how far a trigger is pressed, [value] from 0 (released) to 1 (fully pressed). */
@Composable
fun TriggerVisualizer(value: Float, label: String, modifier: Modifier = Modifier) {
    val fraction = value.coerceIn(0f, 1f)
    val track = MaterialTheme.colorScheme.surfaceContainerHighest
    val outline = MaterialTheme.colorScheme.outline
    val fill = MaterialTheme.colorScheme.primary
    val percent = stringResource(R.string.percent, (fraction * 100).roundToInt())
    Column(
        modifier = modifier.width(120.dp).semantics(mergeDescendants = true) {},
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Canvas(modifier = Modifier.fillMaxWidth().height(16.dp)) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(color = track, cornerRadius = radius)
            val filled = size.width * fraction
            if (filled > 0f) {
                drawRoundRect(color = fill, size = Size(filled, size.height), cornerRadius = radius)
            }
            drawRoundRect(
                color = outline,
                cornerRadius = radius,
                style = Stroke(width = 1.dp.toPx()),
            )
        }
        Text(
            text = percent,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
    }
}
