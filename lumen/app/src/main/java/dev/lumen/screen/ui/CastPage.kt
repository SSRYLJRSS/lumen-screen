// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.lumen.core.display.DisplayRepository
import dev.lumen.screen.mirror.ExtendService
import dev.lumen.screen.theme.SuccessGreen

/**
 * The 投屏 tab, rebuilt around a top-left mode dropdown. Each mode has its own dedicated page and
 * its own settings (no more stacking both modes on one page):
 *   - 镜像投屏  (mode 1): whole tablet screen mirrored to the external panel.
 *   - 虚拟屏投屏 (mode 0): an extra Independent trusted virtual screen cast to the external panel;
 *                          tablet stays usable, can host a single app or the whole desktop.
 */
@Composable
fun CastTab(
    displays: List<DisplayRepository.Info>,
    loading: Boolean,
    hasRoot: Boolean,
    shizukuOk: Boolean,
    inputDevs: String,
    mode: Int,
    mirrorOn: Boolean,
    ballOn: Boolean,
    onModeChange: (Int) -> Unit,
    onWholeDesktop: () -> Unit,
    onPrimary: () -> Unit,
    onRefresh: () -> Unit,
    onBindInput: () -> Unit,
    onRestoreInput: () -> Unit,
    onToggleBall: () -> Unit,
    onGoApps: () -> Unit,
    onGoDisplay: () -> Unit,
    canvasW: Int,
    canvasH: Int,
    canvasDpi: Int,
    captureMode: Int,
    onCanvasPreset: (Int, Int) -> Unit,
    onCanvasDpi: (Int) -> Unit,
    onCaptureMode: (Int) -> Unit,
    wirelessOn: Boolean,
    onWireless: () -> Unit,
    onWirelessStop: () -> Unit,
    onAudioExternal: () -> Unit,
    onAudioBuiltin: () -> Unit
) {
    val ext = DisplayRepository.pickExternal(displays)
    var menuOpen by remember { mutableStateOf(false) }
    val modeName = if (mode == 1) "镜像投屏" else "虚拟屏投屏"

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        // ---- Top row: left-top mode dropdown + refresh ----
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box {
                Surface(
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.clickable { menuOpen = true }
                ) {
                    Row(
                        Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LumenIcon(if (mode == 1) "cast" else "home", MaterialTheme.colorScheme.onPrimary, size = 20.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(modeName, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimary)
                        Spacer(Modifier.width(6.dp))
                        LumenIcon("chevron", MaterialTheme.colorScheme.onPrimary, size = 18.dp)
                    }
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    listOf(0 to "虚拟屏投屏", 1 to "镜像投屏").forEach { pair ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    pair.second + (if (pair.first == 0) "  · 平板独立 / 可放整桌面" else "  · 平板整屏镜像"),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = if (pair.first == mode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                                )
                            },
                            onClick = { menuOpen = false; if (pair.first != mode) onModeChange(pair.first) }
                        )
                    }
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onRefresh) { Text(if (loading) "刷新中…" else "刷新", style = MaterialTheme.typography.labelMedium) }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            if (mode == 1) "把平板整屏镜像到外接显示器，你照常在平板上操作"
            else "在外接显示器上开一块独立虚拟屏（等同多一块显示器），平板可继续做别的",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))

        // ---- external display status ----
        LumenCardC {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDotC(if (ext != null) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (ext != null) ext.name.ifBlank { "外接显示器" } else "未连接显示器",
                        style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (ext != null) "${ext.width}×${ext.height} · ${"%.0f".format(ext.refresh)}Hz · ${ext.densityDpi}dpi"
                        else "用 USB-C 扩展坞连接 HDMI 显示器",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                }
                if (ext != null) LumenIcon("cast", MaterialTheme.colorScheme.primary, size = 24.dp)
            }
        }
        Spacer(Modifier.height(16.dp))

        if (mode == 1) {
            /* ------------------------- 镜像投屏 page ------------------------- */
            LumenCardC {
                Text("镜像内容", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                SegC(listOf("整屏投屏", "单应用"), captureMode, Modifier.fillMaxWidth()) { onCaptureMode(it) }
                if (captureMode == 1) {
                    Spacer(Modifier.height(6.dp))
                    Text("开始后在系统弹窗选『共享一个应用』并挑选目标应用；平板可继续独立使用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Spacer(Modifier.height(12.dp))
            LumenCardC {
                Text("画布分辨率", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val presets = CanvasPresets.resolution(ext)
                val cur = presets.indexOfFirst { it.second.first == canvasW && it.second.second == canvasH }.let { if (it < 0) 0 else it }
                ChipRow(presets.map { it.first }, cur, Modifier.fillMaxWidth()) { idx -> val p = presets[idx].second; onCanvasPreset(p.first, p.second) }
                if (ext != null && CanvasPresets.isFallback(ext)) Text("未能读取外接屏支持模式，暂用常用分辨率候选", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("DPI（清晰度）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val dpiPresets = CanvasPresets.dpi(ext)
                val dcur = dpiPresets.indexOfFirst { it.second == canvasDpi }.let { if (it < 0) 0 else it }
                ChipRow(dpiPresets.map { it.first }, dcur, Modifier.fillMaxWidth()) { idx -> onCanvasDpi(dpiPresets[idx].second) }
                Spacer(Modifier.height(6.dp))
                Text("外接屏刷新率以实际为准；部分机型受系统限制。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            PbtnC(
                text = if (ext == null) "等待显示器连接" else if (mirrorOn) "停止镜像" else "开始镜像",
                onClick = onPrimary, enabled = ext != null
            )
            Spacer(Modifier.height(16.dp))
            LumenCardC {
                Text("音频输出", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onAudioExternal, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("→ 外接屏", style = MaterialTheme.typography.labelMedium) }
                    OutlinedButton(onClick = onAudioBuiltin, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("→ 平板扬声器", style = MaterialTheme.typography.labelMedium) }
                }
            }
        } else {
            /* ------------------------ 虚拟屏投屏 page ------------------------ */
            LumenCardC {
                Text("虚拟屏分辨率", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val presets = CanvasPresets.resolution(ext)
                val cur = presets.indexOfFirst { it.second.first == canvasW && it.second.second == canvasH }.let { if (it < 0) 0 else it }
                ChipRow(presets.map { it.first }, cur, Modifier.fillMaxWidth()) { idx -> val p = presets[idx].second; onCanvasPreset(p.first, p.second) }
                if (ext != null && CanvasPresets.isFallback(ext)) Text("未能读取外接屏支持模式，暂用常用分辨率候选", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(12.dp))
                Text("DPI（清晰度）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val dpiPresets = CanvasPresets.dpi(ext)
                val dcur = dpiPresets.indexOfFirst { it.second == canvasDpi }.let { if (it < 0) 0 else it }
                ChipRow(dpiPresets.map { it.first }, dcur, Modifier.fillMaxWidth()) { idx -> onCanvasDpi(dpiPresets[idx].second) }
                Spacer(Modifier.height(6.dp))
                Text("小分辨率会自动放大铺满外接屏。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Spacer(Modifier.height(16.dp))
            PbtnC(text = if (ext == null) "等待显示器连接" else "选择应用 · 投到虚拟屏", onClick = onPrimary, enabled = ext != null)
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onWholeDesktop,
                enabled = ext != null,
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp)
            ) { Text("投整个桌面到虚拟屏（实验）", style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Spacer(Modifier.weight(1f))
                val ctx = LocalContext.current
                TextButton(onClick = { runCatching { ctx.stopService(Intent(ctx, ExtendService::class.java)) } }) {
                    Text("停止虚拟屏投屏", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (ext != null) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onBindInput, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("键鼠→外接屏", style = MaterialTheme.typography.labelMedium) }
                    OutlinedButton(onClick = onRestoreInput, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("键鼠→平板", style = MaterialTheme.typography.labelMedium) }
                }
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("悬浮球快捷切换", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("点＝键鼠切换，长按＝收回平板", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = ballOn, onCheckedChange = { onToggleBall() })
                }
            }
            Spacer(Modifier.height(12.dp))
            LumenCardC {
                Text("音频输出", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onAudioExternal, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("→ 外接屏", style = MaterialTheme.typography.labelMedium) }
                    OutlinedButton(onClick = onAudioBuiltin, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("→ 平板扬声器", style = MaterialTheme.typography.labelMedium) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("无线投屏（搜索电视 / 显示器）", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { if (wirelessOn) onWirelessStop() else onWireless() }) { Text(if (wirelessOn) "停止" else "开启", style = MaterialTheme.typography.labelMedium) }
            }
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun LumenCardC(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth().border(0.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) { Column(Modifier.padding(18.dp), content = content) }
}

@Composable
private fun StatusDotC(color: Color, size: androidx.compose.ui.unit.Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
private fun PbtnC(text: String, onClick: () -> Unit, enabled: Boolean = true) {
    Button(onClick = onClick, enabled = enabled, shape = RoundedCornerShape(26.dp), modifier = Modifier.fillMaxWidth().height(52.dp)) {
        Text(text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun ChipRow(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Row(
        modifier = modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            Surface(
                color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(11.dp),
                modifier = Modifier.clickable { onSelect(i) }
            ) {
                Text(
                    label,
                    style = MaterialTheme.typography.labelLarge,
                    color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
                )
            }
        }
    }
}

@Composable
private fun SegC(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(14.dp), modifier = modifier) {
        Row(Modifier.padding(4.dp)) {
            options.forEachIndexed { i, label ->
                val sel = i == selected
                Box(
                    Modifier.weight(1f).clip(RoundedCornerShape(11.dp))
                        .background(if (sel) MaterialTheme.colorScheme.primary else Color.Transparent)
                        .clickable { onSelect(i) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(label, style = MaterialTheme.typography.labelLarge, color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}
