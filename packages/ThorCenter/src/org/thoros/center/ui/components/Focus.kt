/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

/**
 * Draws a clear ring around the element while it has D-pad/gamepad focus. The ring sits just
 * outside the element, so it stays visible on any fill colour. Place it before the clickable /
 * selectable / toggleable modifier so it observes that element's focus.
 */
fun Modifier.focusRing(shape: Shape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val color = MaterialTheme.colorScheme.onSurface
    this.zIndex(if (focused) 1f else 0f)
        .onFocusChanged { focused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (focused) {
                val stroke = 3.dp.toPx()
                val offset = 2.dp.toPx() + stroke / 2f
                val outline =
                    shape.createOutline(
                        Size(size.width + offset * 2f, size.height + offset * 2f),
                        layoutDirection,
                        this,
                    )
                translate(-offset, -offset) {
                    drawOutline(outline, color = color, style = Stroke(width = stroke))
                }
            }
        }
}
