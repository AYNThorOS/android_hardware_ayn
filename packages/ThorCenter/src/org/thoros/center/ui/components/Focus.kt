/*
 * SPDX-FileCopyrightText: The ThorOS Project
 * SPDX-License-Identifier: Apache-2.0
 */

package org.thoros.center.ui.components

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.offset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import org.thoros.center.ui.ThorColors

/**
 * How focus is drawn. [gap]: the ring of ground colour between the element and the ring, so the
 * ring reads on any fill and over a game. [ring]: the ring itself (null: the theme's text colour).
 * [fill]: the colour the focused element's surfaces are lightened to (null: none).
 */
class FocusStyle(val gap: Color?, val ring: Color?, val fill: Color?) {
    companion object {
        /** The design system's FocusRing: 3 dp gap, 3 dp `focus` ring, `surface-focus` fill. */
        val Thor = FocusStyle(ThorColors.Ground, ThorColors.Focus, ThorColors.SurfaceFocus)

        /** Inside the setup wizard, which has its own (possibly light) theme. */
        val System = FocusStyle(null, null, null)
    }
}

val LocalFocusStyle = staticCompositionLocalOf { FocusStyle.Thor }

/** Width of the ring and of its gap. */
private val FocusWidth = 3.dp

/** How far the ring reaches outside its element: the gap and the ring. */
val FocusRingReach = 6.dp

/**
 * Grows this element by [room] on every side without taking more space, so a clipping container
 * (a scroller) that pads its content by the same [room] inside has space for its children's focus
 * rings: `Modifier.ringRoom().horizontalScroll(state).padding(FocusRingReach)`.
 */
fun Modifier.ringRoom(room: Dp = FocusRingReach): Modifier = layout { measurable, constraints ->
    val px = room.roundToPx()
    val placeable = measurable.measure(constraints.offset(px * 2, px * 2))
    layout(placeable.width - px * 2, placeable.height - px * 2) { placeable.place(-px, -px) }
}

/**
 * The one look of focus (design `FocusRing`): a 3 dp gap in the ground colour, a 3 dp `focus` ring
 * outside the element, and the element's surfaces lifted to `surface-focus`. A teal fill stays
 * teal: the fill is a lighten blend, so it only raises the dark greys.
 *
 * It shows only while the element has focus, and Compose gives clickables focus only outside
 * touch mode: the ring appears with the first controller input and a tap hides it again.
 *
 * Place it before the clickable / selectable / toggleable / focusable modifier so it observes
 * that element's focus, and before clip so the ring can sit outside the element.
 */
fun Modifier.focusRing(shape: Shape): Modifier = composed {
    var focused by remember { mutableStateOf(false) }
    val style = LocalFocusStyle.current
    val ring = style.ring ?: MaterialTheme.colorScheme.onSurface
    this.zIndex(if (focused) 1f else 0f)
        .onFocusChanged { focused = it.isFocused }
        .drawWithContent {
            drawContent()
            if (!focused) return@drawWithContent
            val width = FocusWidth.toPx()
            style.fill?.let { fill ->
                drawOutline(
                    shape.createOutline(size, layoutDirection, this),
                    color = fill,
                    blendMode = BlendMode.Lighten,
                )
            }
            if (style.gap != null) {
                drawRing(shape, grow = width / 2f, width = width, color = style.gap)
                drawRing(shape, grow = width * 1.5f, width = width, color = ring)
            } else {
                drawRing(shape, grow = 2.dp.toPx() + width / 2f, width = width, color = ring)
            }
        }
}

/** A stroke of [width] centred [grow] px outside the element's [shape]. */
private fun DrawScope.drawRing(shape: Shape, grow: Float, width: Float, color: Color) {
    translate(-grow, -grow) {
        drawOutline(grownOutline(shape, grow), color = color, style = Stroke(width = width))
    }
}

/** The outline of [shape] grown by [grow] px on each side, with its corners grown to match. */
private fun DrawScope.grownOutline(shape: Shape, grow: Float): Outline {
    val grown = Size(size.width + grow * 2f, size.height + grow * 2f)
    if (shape is CornerBasedShape) {
        fun corner(c: CornerSize) = CornerSize(c.toPx(size, this) + grow)
        return RoundedCornerShape(
                corner(shape.topStart),
                corner(shape.topEnd),
                corner(shape.bottomEnd),
                corner(shape.bottomStart),
            )
            .createOutline(grown, layoutDirection, this)
    }
    return shape.createOutline(grown, layoutDirection, this)
}
