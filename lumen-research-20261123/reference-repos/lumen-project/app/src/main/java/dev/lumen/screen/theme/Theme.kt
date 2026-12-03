// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val LumenDark = darkColorScheme(
    primary = Color(0xFF6C8CFF),
    onPrimary = Color(0xFF0B0C0E),
    background = Color(0xFF0B0C0E),
    onBackground = Color(0xFFECEDF0),
    surface = Color(0xFF141518),
    onSurface = Color(0xFFECEDF0),
    surfaceVariant = Color(0xFF1D1F24),
    onSurfaceVariant = Color(0xFF9AA0AD),
)

@Composable
fun LumenTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = LumenDark, content = content)
}
