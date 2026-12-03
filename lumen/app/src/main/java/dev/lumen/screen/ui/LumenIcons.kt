// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Minimal line icons drawn with primitives only (no icon dependency), so the app stays
 * light and the look is intentional rather than stock. All coordinates are normalized.
 */
@Composable
fun LumenIcon(name: String, tint: Color, modifier: Modifier = Modifier, size: Dp = 24.dp) {
    Canvas(modifier = modifier.then(Modifier.size(size))) {
        val w = this.size.width
        val h = this.size.height
        val sw = w * 0.085f
        val stroke = Stroke(width = sw, cap = StrokeCap.Round)
        fun ln(x1: Float, y1: Float, x2: Float, y2: Float) =
            drawLine(tint, Offset(x1 * w, y1 * h), Offset(x2 * w, y2 * h), strokeWidth = sw, cap = StrokeCap.Round)

        when (name) {
            "home" -> {
                val p = Path().apply {
                    moveTo(0.5f * w, 0.18f * h)
                    lineTo(0.16f * w, 0.48f * h)
                    lineTo(0.16f * w, 0.86f * h)
                    lineTo(0.84f * w, 0.86f * h)
                    lineTo(0.84f * w, 0.48f * h)
                    close()
                }
                drawPath(p, tint, style = stroke)
                ln(0.40f, 0.86f, 0.40f, 0.62f)
                ln(0.40f, 0.62f, 0.60f, 0.62f)
                ln(0.60f, 0.62f, 0.60f, 0.86f)
            }
            "display" -> {
                drawRoundRect(tint, topLeft = Offset(0.12f * w, 0.18f * h), size = Size(0.76f * w, 0.48f * h),
                    cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                ln(0.5f, 0.66f, 0.5f, 0.82f)
                ln(0.32f, 0.84f, 0.68f, 0.84f)
            }
            "apps" -> {
                val cells = listOf(0.16f to 0.16f, 0.54f to 0.16f, 0.16f to 0.54f, 0.54f to 0.54f)
                for ((x, y) in cells) {
                    drawRoundRect(tint, topLeft = Offset(x * w, y * h), size = Size(0.30f * w, 0.30f * h),
                        cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                }
            }
            "settings" -> {
                drawCircle(tint, radius = 0.20f * w, center = Offset(0.5f * w, 0.5f * h), style = stroke)
                drawCircle(tint, radius = 0.055f * w, center = Offset(0.5f * w, 0.5f * h))
                for (i in 0..7) {
                    val a = Math.toRadians((i * 45).toDouble())
                    val c = Math.cos(a).toFloat()
                    val s = Math.sin(a).toFloat()
                    ln(0.5f + 0.27f * c, 0.5f + 0.27f * s, 0.5f + 0.38f * c, 0.5f + 0.38f * s)
                }
            }
            "cast" -> {
                drawRoundRect(tint, topLeft = Offset(0.14f * w, 0.20f * h), size = Size(0.48f * w, 0.34f * h),
                    cornerRadius = CornerRadius(w * 0.06f), style = stroke)
                drawCircle(tint, radius = 0.045f * w, center = Offset(0.22f * w, 0.74f * h))
                ln(0.30f, 0.74f, 0.30f, 0.74f)
                drawArc(tint, 270f, 90f, false, topLeft = Offset(0.17f * w, 0.55f * h),
                    size = Size(0.40f * w, 0.40f * h), style = stroke)
                ln(0.62f, 0.62f, 0.62f, 0.40f * h + 0.0f)
            }
            "keyboard" -> {
                drawRoundRect(tint, topLeft = Offset(0.12f * w, 0.30f * h), size = Size(0.76f * w, 0.40f * h),
                    cornerRadius = CornerRadius(w * 0.08f), style = stroke)
                for (cx in listOf(0.26f, 0.40f, 0.54f, 0.68f)) {
                    drawCircle(tint, radius = 0.035f * w, center = Offset(cx * w, 0.45f * h))
                }
                ln(0.30f, 0.60f, 0.70f, 0.60f)
            }
            "check" -> {
                ln(0.24f, 0.52f, 0.43f, 0.70f)
                ln(0.43f, 0.70f, 0.77f, 0.32f)
            }
            "chevron" -> {
                ln(0.40f, 0.30f, 0.62f, 0.50f)
                ln(0.62f, 0.50f, 0.40f, 0.70f)
            }
            "back" -> {
                ln(0.60f, 0.30f, 0.38f, 0.50f)
                ln(0.38f, 0.50f, 0.60f, 0.70f)
            }
            "power" -> {
                drawArc(tint, 135f, 270f, false, topLeft = Offset(0.24f * w, 0.30f * h),
                    size = Size(0.52f * w, 0.52f * h), style = stroke)
                ln(0.5f, 0.18f, 0.5f, 0.46f)
            }
            else -> {
                drawCircle(tint, radius = 0.18f * w, center = Offset(0.5f * w, 0.5f * h), style = stroke)
            }
        }
    }
}
