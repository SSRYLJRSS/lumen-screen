// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.ui

import dev.lumen.core.display.DisplayRepository

/**
 * WP7: derive投屏画布候选 from the *actual* external display's supported modes instead of a
 * hard-coded 4-item list, so non-standard panels can pick a fitting mode. Always keeps
 * "跟随外接屏" (0×0). Falls back to common presets (and a hint) when modes are unavailable.
 */
object CanvasPresets {
    /** Resolution candidates as (label, w to h). First item is always "跟随外接屏". */
    fun resolution(ext: DisplayRepository.Info?): List<Pair<String, Pair<Int, Int>>> {
        val out = arrayListOf<Pair<String, Pair<Int, Int>>>("跟随外接屏" to (0 to 0))
        val sizes = LinkedHashSet<Pair<Int, Int>>()
        try {
            ext?.modes?.forEach { m ->
                if (m.width > 0 && m.height > 0) sizes.add(m.width to m.height)
            }
        } catch (_: Throwable) {
        }
        val ordered = sizes.sortedByDescending { it.first.toLong() * it.second }
        if (ordered.isEmpty()) {
            listOf(1920 to 1080, 2560 to 1440, 3840 to 2160, 1280 to 720)
                .forEach { out.add("${it.first}×${it.second}" to it) }
        } else {
            ordered.take(5).forEach { out.add("${it.first}×${it.second}" to it) }
        }
        return out
    }

    /** true when we could not read any usable mode and had to fall back. */
    fun isFallback(ext: DisplayRepository.Info?): Boolean = try {
        ext == null || ext.modes.none { it.width > 0 && it.height > 0 }
    } catch (_: Throwable) {
        true
    }

    /** DPI candidates: "跟随外接屏" + the panel's real dpi + common steps (deduped). */
    fun dpi(ext: DisplayRepository.Info?): List<Pair<String, Int>> {
        val out = arrayListOf<Pair<String, Int>>("跟随外接屏" to 0)
        val vals = LinkedHashSet<Int>()
        try {
            val d = ext?.densityDpi ?: 0
            if (d > 0) vals.add(d)
        } catch (_: Throwable) {
        }
        listOf(240, 320, 480).forEach { vals.add(it) }
        vals.forEach { out.add("$it" to it) }
        return out
    }
}
