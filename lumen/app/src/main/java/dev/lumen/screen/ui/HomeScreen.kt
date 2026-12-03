// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.lumen.core.diag.Diag
import dev.lumen.core.display.AppRepository
import dev.lumen.core.display.AudioDevices
import dev.lumen.core.display.AudioRoute
import dev.lumen.core.display.DisplayConfig
import dev.lumen.core.display.DisplayRepository
import dev.lumen.core.display.LaunchOnDisplay
import dev.lumen.core.input.InputRouter
import dev.lumen.core.shizuku.ShizukuBridge
import dev.lumen.core.shell.RootShell
import dev.lumen.screen.mirror.ExtendService
import dev.lumen.screen.mirror.MirrorService
import dev.lumen.screen.mirror.WirelessService
import dev.lumen.screen.overlay.FloatingBallService
import dev.lumen.screen.theme.AccentBlue
import dev.lumen.screen.theme.ErrorRed
import dev.lumen.screen.theme.SuccessGreen
import dev.lumen.screen.theme.WarnAmber
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** A pending 8-second auto-rollback after a risky display change. */
private data class Pending(val seq: Long, val displayId: Int, val kind: String)

@Composable
fun HomeScreen(context: Context) {
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0 投屏 · 1 显示 · 2 我的
    var myPage by remember { mutableStateOf(0) } // 我的子页：0 概览 · 1 应用投屏 · 2 设置与诊断
    var displays by remember { mutableStateOf<List<DisplayRepository.Info>>(emptyList()) }
    var apps by remember { mutableStateOf<List<AppRepository.App>>(emptyList()) }
    var hasRoot by remember { mutableStateOf(false) }
    var shizukuOk by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var log by remember { mutableStateOf("") }
    var ballOn by remember { mutableStateOf(false) }
    var inputDevs by remember { mutableStateOf("") }
    var lastLabel by remember { mutableStateOf("") }
    var lastPkg by remember { mutableStateOf("") }
    var lastCls by remember { mutableStateOf("") }
    var selId by remember { mutableStateOf<Int?>(null) }
    var active by remember { mutableStateOf<DisplayRepository.Active?>(null) }
    var mode by remember { mutableStateOf(0) } // 0 扩展 · 1 镜像
    var mirrorOn by remember { mutableStateOf(false) }
    var wirelessOn by remember { mutableStateOf(false) }
    var mirrorTargetId by remember { mutableStateOf<Int?>(null) }
    // Route C: self-owned canvas size (0 = follow external display metrics).
    var canvasW by remember { mutableStateOf(0) }
    var canvasH by remember { mutableStateOf(0) }
    var canvasDpi by remember { mutableStateOf(0) }
    var captureMode by remember { mutableStateOf(0) } // 0 整屏 · 1 单应用
    var pending by remember { mutableStateOf<Pending?>(null) }
    var remaining by remember { mutableStateOf(0) }

    fun refresh() {
        loading = true
        scope.launch {
            val d = withContext(Dispatchers.IO) { runCatching { DisplayRepository.list(context) }.getOrDefault(emptyList()) }
            val r = withContext(Dispatchers.IO) { runCatching { RootShell.hasRoot() }.getOrDefault(false) }
            val ap = withContext(Dispatchers.IO) { runCatching { AppRepository.installed(context) }.getOrDefault(emptyList()) }
            val inp = withContext(Dispatchers.IO) { runCatching { InputRouter.listExternalDevices() }.getOrDefault("") }
            val sh = withContext(Dispatchers.IO) { runCatching { ShizukuBridge.available() && ShizukuBridge.hasPermission() }.getOrDefault(false) }
            displays = d
            hasRoot = r
            apps = ap
            inputDevs = inp
            shizukuOk = sh
            val sp = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)
            lastPkg = sp.getString("lastPkg", "") ?: ""
            lastCls = sp.getString("lastCls", "") ?: ""
            lastLabel = sp.getString("lastLabel", "") ?: ""
            if (selId == null || d.none { it.id == selId }) {
                selId = (d.firstOrNull { it.external && !it.virtual }
                    ?: d.firstOrNull { !it.virtual })?.id
            }
            loading = false
        }
    }

    fun runCmd(block: () -> String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(block).getOrElse { "ERR $it" } }.trim()
            log = r
            Toast.makeText(context, r.take(300), Toast.LENGTH_LONG).show()
        }
    }

    /** Apply a risky change; only start the 8s rollback when the result really succeeded. */
    fun applyArm(kind: String, displayId: Int, block: () -> String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(block).getOrElse { "ERR $it" } }.trim()
            log = r
            Toast.makeText(context, r.take(300), Toast.LENGTH_LONG).show()
            val ok = !r.contains("ERR") && (r.contains("OK") || r.contains("grant"))
            if (ok) {
                pending = Pending(System.currentTimeMillis(), displayId, kind)
                refresh()
            }
        }
    }

    fun launchTo(displayId: Int, app: AppRepository.App) {
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit()
            .putString("lastPkg", app.pkg).putString("lastCls", app.cls).putString("lastLabel", app.label).apply()
        lastPkg = app.pkg; lastCls = app.cls; lastLabel = app.label
        val e0 = displays.firstOrNull { it.external && !it.virtual }
        if (e0 != null && displayId == e0.id) {
            val svc = Intent(context, ExtendService::class.java)
            svc.putExtra("component", app.pkg + "/" + app.cls)
            if (canvasW > 0 && canvasH > 0) { svc.putExtra("width", canvasW); svc.putExtra("height", canvasH) }
            if (canvasDpi > 0) svc.putExtra("dpi", canvasDpi)
            runCatching { context.startForegroundService(svc) }
            log = "扩展投屏：" + app.label + "（平板独立）"
        } else {
            runCmd { LaunchOnDisplay.launch(context, displayId, app.pkg, app.cls) }
        }
    }

    fun toggleBall(extId: Int) {
        if (!Settings.canDrawOverlays(context)) {
            val it = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(it) }
            log = "请先允许「显示在其他应用上层」，再开启悬浮球"
            return
        }
        val svc = Intent(context, FloatingBallService::class.java).putExtra("EXT_ID", extId)
        if (ballOn) {
            context.stopService(svc); ballOn = false; log = "悬浮球已关闭"
        } else {
            context.startService(svc); ballOn = true; log = "悬浮球已开启（点＝切换键鼠，长按＝收回平板）"
        }
    }

    val mirrorLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        val id = mirrorTargetId
        if (res.resultCode == Activity.RESULT_OK && data != null && id != null) {
            val svc = Intent(context, MirrorService::class.java)
            svc.putExtra("code", res.resultCode)
            svc.putExtra("data", data)
            svc.putExtra("displayId", id)
            val d0 = displays.firstOrNull { it.id == id }
            val cw = if (canvasW > 0) canvasW else (d0?.width ?: 0)
            val ch = if (canvasH > 0) canvasH else (d0?.height ?: 0)
            val cdpi = if (canvasDpi > 0) canvasDpi else (d0?.densityDpi ?: 0)
            if (cw > 0 && ch > 0) { svc.putExtra("width", cw); svc.putExtra("height", ch) }
            if (cdpi > 0) svc.putExtra("dpi", cdpi)
            if (d0 != null) svc.putExtra("refreshHz", d0.refresh)
            runCatching { context.startForegroundService(svc) }
            mirrorOn = true
            log = "镜像已开启 → 显示 $id"
        } else {
            log = "镜像未授权或已取消"
        }
    }

    val wirelessLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val data = res.data
        if (res.resultCode == Activity.RESULT_OK && data != null) {
            val svc = Intent(context, WirelessService::class.java)
            svc.putExtra("code", res.resultCode)
            svc.putExtra("data", data)
            val e0 = displays.firstOrNull { it.external && !it.virtual }
            val w = if (canvasW > 0) canvasW else (e0?.width ?: 1280)
            val h = if (canvasH > 0) canvasH else (e0?.height ?: 720)
            val dp = if (canvasDpi > 0) canvasDpi else (e0?.densityDpi ?: 320)
            svc.putExtra("width", w); svc.putExtra("height", h); svc.putExtra("dpi", dp)
            runCatching { context.startForegroundService(svc) }
            wirelessOn = true
            log = "无线投屏已开启（MJPEG）"
        } else {
            log = "无线投屏未授权或已取消"
        }
    }

    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        log = if (ok) "通知权限已授予" else "通知权限被拒绝（不影响投屏，但看不到状态通知）"
    }

    fun startMirror(id: Int) {
        mirrorTargetId = id
        val mm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        runCatching { mirrorLauncher.launch(mm.createScreenCaptureIntent()) }.onFailure { log = "无法启动录屏授权：$it" }
    }

    fun stopMirror() {
        context.stopService(Intent(context, MirrorService::class.java))
        mirrorOn = false
        log = "镜像已停止"
    }

    LaunchedEffect(Unit) { refresh() }

    // Accurate active mode for the currently selected display.
    LaunchedEffect(selId) {
        val id = selId
        if (id != null) {
            active = withContext(Dispatchers.IO) { runCatching { DisplayRepository.active(context, id) }.getOrNull() }
        }
    }

    // 8-second auto-rollback with live countdown.
    LaunchedEffect(pending?.seq) {
        val p = pending ?: return@LaunchedEffect
        remaining = 8
        while (remaining > 0) {
            delay(1000)
            remaining -= 1
        }
        if (pending?.seq == p.seq) {
            val r = withContext(Dispatchers.IO) {
                runCatching {
                    when (p.kind) {
                        "mode" -> DisplayConfig.resetModePref(context, p.displayId)
                        "size" -> DisplayConfig.resetSize(context, p.displayId)
                        "density" -> DisplayConfig.resetDensity(context, p.displayId)
                        "rotation" -> DisplayConfig.resetRotation(context, p.displayId)
                        else -> ""
                    }
                }.getOrElse { "ERR $it" }
            }
            log = "已自动还原：$r"
            pending = null
            refresh()
        }
    }

    val ext = displays.firstOrNull { it.external && !it.virtual }
    val sel = displays.firstOrNull { it.id == selId } ?: ext ?: displays.firstOrNull { !it.virtual }
    val bg = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = bg,
        bottomBar = { BottomBar(tab) { tab = it; if (it != 2) myPage = 0 } }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(bg)) {
            when (tab) {
                0 -> HomeTab(
                    displays = displays, loading = loading, hasRoot = hasRoot, shizukuOk = shizukuOk,
                    inputDevs = inputDevs, mode = mode, mirrorOn = mirrorOn, ballOn = ballOn,
                    onModeChange = { m -> mode = m; if (m == 0 && mirrorOn) stopMirror() },
                    onPrimary = {
                        if (mode == 1) {
                            val e = ext
                            if (e != null) { if (mirrorOn) stopMirror() else startMirror(e.id) }
                        } else { tab = 2; myPage = 1 }
                    },
                    onRefresh = { refresh() },
                    onBindInput = {
                        if (mode == 1) {
                            log = "镜像同屏是视频画面，键鼠请在平板上操作；扩展桌面才可切键鼠到外接屏"
                        } else {
                            val vd = dev.lumen.screen.mirror.ExtendService.activeDisplayId
                            if (vd > 0) runCmd { InputRouter.bindAllExternalToDisplay(context, vd) } else log = "请先开始扩展投屏，再把键鼠切到外接屏"
                        }
                    },
                    onRestoreInput = { runCmd { InputRouter.restoreAll(context) } },
                    onToggleBall = { val e = ext; if (e != null) toggleBall(e.id) },
                    onGoApps = { tab = 2; myPage = 1 },
                    onGoDisplay = { tab = 1 },
                    canvasW = canvasW,
                    canvasH = canvasH,
                    canvasDpi = canvasDpi,
                    captureMode = captureMode,
                    onCanvasPreset = { w, h -> canvasW = w; canvasH = h },
                    onCanvasDpi = { canvasDpi = it },
                    onCaptureMode = { captureMode = it },
                    wirelessOn = wirelessOn,
                    onWireless = {
                        val mm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
                        runCatching { wirelessLauncher.launch(mm.createScreenCaptureIntent()) }.onFailure { log = "无法启动录屏授权：$it" }
                    },
                    onWirelessStop = {
                        runCatching { context.stopService(Intent(context, WirelessService::class.java)) }
                        wirelessOn = false
                    }
                )
                1 -> if (sel != null) DisplayTab(
                    d = sel, active = active, displays = displays,
                    onSelectDisplay = { selId = it },
                    onPickMode = { m -> applyArm("mode", sel.id) { DisplayConfig.setModePref(context, sel.id, m.modeId, m.width, m.height, m.refresh) } },
                    onResetMode = { runCmd { DisplayConfig.resetModePref(context, sel.id) } },
                    onApplyDpi = { v -> applyArm("density", sel.id) { DisplayConfig.setDensity(context, sel.id, v) } },
                    onResetDpi = { runCmd { DisplayConfig.resetDensity(context, sel.id) } },
                    onRotate = { deg -> applyArm("rotation", sel.id) { DisplayConfig.setRotation(context, sel.id, deg) } },
                    onResetRotation = { runCmd { DisplayConfig.resetRotation(context, sel.id) } },
                    onSetCustomSize = { w, h -> applyArm("size", sel.id) { DisplayConfig.setSize(context, sel.id, w, h) } },
                    onAudioExternal = { runCmd { AudioRoute.toExternal(context) } },
                    onAudioBuiltin = { runCmd { AudioRoute.toBuiltin(context) } }
                ) else EmptyTab("未检测到可配置的显示")
                2 -> when (myPage) {
                    0 -> MeTab(hasRoot = hasRoot, shizukuOk = shizukuOk, onApps = { myPage = 1 }, onSettings = { myPage = 2 })
                    1 -> SubPage(title = "应用投屏", onBack = { myPage = 0 }) {
                        AppsTab(
                            apps = apps, extId = ext?.id, lastLabel = lastLabel,
                            onLaunch = { app -> val e = ext; if (e != null) launchTo(e.id, app) else log = "未连接外接显示器" },
                            onRelaunch = { val e = ext; if (e != null && lastPkg.isNotEmpty()) launchTo(e.id, AppRepository.App().also { it.pkg = lastPkg; it.cls = lastCls; it.label = lastLabel }) }
                        )
                    }
                    else -> SubPage(title = "设置与诊断", onBack = { myPage = 0 }) {
                        SettingsTab(
                            context = context, hasRoot = hasRoot, shizukuOk = shizukuOk, log = log,
                            onRequestShizuku = { runCatching { ShizukuBridge.requestPermission(1001) }; log = "已请求 Shizuku 授权，请在弹窗中允许"; refresh() },
                            onOpenOverlay = {
                                val it = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
                                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                runCatching { context.startActivity(it) }
                            },
                            onRequestNotif = {
                                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) notifLauncher.launch("android.permission.POST_NOTIFICATIONS")
                            },
                            onDiag = { scope.launch { val r = withContext(Dispatchers.IO) { Diag.bundle() }; log = r } },
                            onCopy = {
                                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                cm.setPrimaryClip(ClipData.newPlainText("lumen-log", log))
                                log = log + "\n（已复制到剪贴板）"
                            },
                            onClear = { log = "" }
                        )
                    }
                }
            }

            if (pending != null) {
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(16.dp)
                        .border(1.dp, WarnAmber, RoundedCornerShape(16.dp))
                ) {
                    Row(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("已应用 · ${remaining}s 后自动还原", style = MaterialTheme.typography.labelLarge, color = WarnAmber)
                            Text("画面正常就点「保留」，否则会自动恢复。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        TextButton(onClick = { pending = null }) { Text("保留", style = MaterialTheme.typography.labelLarge, color = AccentBlue) }
                    }
                }
            }
        }
    }
}

/* ----------------------------- Components ----------------------------- */

@Composable
private fun LumenCard(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(20.dp),
        modifier = modifier.fillMaxWidth().border(0.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(20.dp))
    ) {
        Column(Modifier.padding(18.dp), content = content)
    }
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text, style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
    )
}

@Composable
private fun StatusDot(color: Color, size: androidx.compose.ui.unit.Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

@Composable
private fun PrimaryButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(26.dp),
        modifier = modifier.fillMaxWidth().height(52.dp)
    ) { Text(text, style = MaterialTheme.typography.labelLarge) }
}

@Composable
private fun Segmented(options: List<String>, selected: Int, modifier: Modifier = Modifier, onSelect: (Int) -> Unit) {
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
                    Text(
                        label, style = MaterialTheme.typography.labelLarge,
                        color = if (sel) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ParamRow(title: String, value: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth()
            .then(if (onClick != null) Modifier.clickable { onClick() } else Modifier)
            .padding(vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (onClick != null) {
            Spacer(Modifier.width(6.dp))
            LumenIcon("chevron", MaterialTheme.colorScheme.onSurfaceVariant, size = 18.dp)
        }
    }
}

@Composable
private fun StatusRow(label: String, ok: Boolean, hint: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(72.dp))
        StatusDot(if (ok) SuccessGreen else WarnAmber)
        Spacer(Modifier.width(8.dp))
        Text(hint, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
    }
}

@Composable
private fun InfoLine(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        Text(k, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(88.dp))
        Text(v.ifBlank { "-" }, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SmallNavCard(title: String, subtitle: String, modifier: Modifier, onClick: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.border(0.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(18.dp)).clickable { onClick() }
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(4.dp))
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BottomBar(tab: Int, onSelect: (Int) -> Unit) {
    val items = listOf("home" to "投屏", "display" to "显示", "settings" to "我的")
    Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            items.forEachIndexed { i, (icon, label) ->
                val sel = tab == i
                val tint = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                Column(
                    Modifier.clip(RoundedCornerShape(12.dp)).clickable { onSelect(i) }.padding(horizontal = 18.dp, vertical = 4.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    LumenIcon(icon, tint, size = 24.dp)
                    Spacer(Modifier.height(3.dp))
                    Text(label, style = MaterialTheme.typography.labelSmall, color = tint)
                }
            }
        }
    }
}

@Composable
private fun EmptyTab(msg: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Text(msg, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

private fun localIpv4(): String {
    try {
        val ifaces = java.net.NetworkInterface.getNetworkInterfaces()
        for (ni in ifaces) {
            if (!ni.isUp || ni.isLoopback) continue
            val addrs = ni.inetAddresses
            while (addrs.hasMoreElements()) {
                val a = addrs.nextElement()
                if (!a.isLoopbackAddress && a is java.net.Inet4Address) {
                    val h = a.hostAddress
                    if (h != null && !h.startsWith("127.")) return h
                }
            }
        }
    } catch (_: Throwable) {
    }
    return "127.0.0.1"
}

@Composable
private fun SubPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onBack) { Text("‹ 返回", style = MaterialTheme.typography.labelLarge) }
            Spacer(Modifier.width(4.dp))
            Text(title, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onBackground)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) { content() }
    }
}

@Composable
private fun MeTab(hasRoot: Boolean, shizukuOk: Boolean, onApps: () -> Unit, onSettings: () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("我的", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))
        SectionHeader("功能")
        SmallNavCard("应用投屏", "把单个应用投到外接屏，平板主屏可独立使用", Modifier.fillMaxWidth(), onApps)
        Spacer(Modifier.height(10.dp))
        SmallNavCard("设置与诊断", "权限、诊断日志、关于", Modifier.fillMaxWidth(), onSettings)
        Spacer(Modifier.height(16.dp))
        SectionHeader("设备状态")
        LumenCard {
            StatusRow("Shizuku", shizukuOk, if (shizukuOk) "已授权 · 显示与输入系统调用可用" else "未授权 · 部分功能不可用")
            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 10.dp))
            StatusRow("Root", hasRoot, if (hasRoot) "可用 · 作为后备通道" else "未检测到 · 可仅用 Shizuku")
        }
        Spacer(Modifier.height(24.dp))
    }
}

/* ------------------------------- Tabs ------------------------------- */

@Composable
private fun HomeTab(
    displays: List<DisplayRepository.Info>,
    loading: Boolean,
    hasRoot: Boolean,
    shizukuOk: Boolean,
    inputDevs: String,
    mode: Int,
    mirrorOn: Boolean,
    ballOn: Boolean,
    onModeChange: (Int) -> Unit,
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
    onWirelessStop: () -> Unit
) {
    val ext = displays.firstOrNull { it.external && !it.virtual }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Lumen", style = MaterialTheme.typography.displaySmall, color = MaterialTheme.colorScheme.onBackground)
                Text("流明 · 有线投屏", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            TextButton(onClick = onRefresh) { Text(if (loading) "刷新中…" else "刷新", style = MaterialTheme.typography.labelMedium) }
        }
        Spacer(Modifier.height(20.dp))

        LumenCard {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusDot(if (ext != null) SuccessGreen else MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        if (ext != null) ext.name.ifBlank { "外接显示器" } else "未连接显示器",
                        style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1, overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (ext != null) "${ext.width}×${ext.height} · ${"%.0f".format(ext.refresh)}Hz · ${ext.densityDpi}dpi"
                        else "用 USB-C 扩展坞连接 HDMI 显示器",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (ext != null) LumenIcon("cast", MaterialTheme.colorScheme.primary, size = 26.dp)
            }
            Spacer(Modifier.height(18.dp))
            Segmented(listOf("扩展桌面", "镜像同屏"), mode, Modifier.fillMaxWidth()) { onModeChange(it) }
            if (mode == 1) {
                Spacer(Modifier.height(12.dp))
                Text("内容模式", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                Segmented(listOf("整屏投屏", "单应用"), captureMode, Modifier.fillMaxWidth()) { onCaptureMode(it) }
                if (captureMode == 1) {
                    Spacer(Modifier.height(6.dp))
                    Text("开始后在系统弹窗选『共享一个应用』并挑选目标应用；平板可继续独立使用。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Spacer(Modifier.height(12.dp))
                Text("画布分辨率", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val presets = listOf("跟随外接屏" to (0 to 0), "2560×1440" to (2560 to 1440), "1920×1080" to (1920 to 1080), "1280×720" to (1280 to 720))
                val cur = presets.indexOfFirst { it.second.first == canvasW && it.second.second == canvasH }.let { if (it < 0) 0 else it }
                Segmented(presets.map { it.first }, cur, Modifier.fillMaxWidth()) { idx ->
                    val p = presets[idx].second; onCanvasPreset(p.first, p.second)
                }
                Spacer(Modifier.height(12.dp))
                Text("画布 DPI", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                val dpiPresets = listOf("跟随外接屏" to 0, "240" to 240, "320" to 320, "480" to 480)
                val dcur = dpiPresets.indexOfFirst { it.second == canvasDpi }.let { if (it < 0) 0 else it }
                Segmented(dpiPresets.map { it.first }, dcur, Modifier.fillMaxWidth()) { idx -> onCanvasDpi(dpiPresets[idx].second) }
            }
            Spacer(Modifier.height(16.dp))
            PrimaryButton(
                text = when {
                    ext == null -> "等待显示器连接"
                    mode == 1 -> if (mirrorOn) "停止镜像" else "开始镜像"
                    else -> "选择应用 · 扩展投屏（平板独立）"
                },
                onClick = onPrimary,
                enabled = ext != null
            )
            Spacer(Modifier.height(6.dp))
            val exCtx = LocalContext.current
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("刷新率固定 60Hz（HyperOS 锁定）；分辨率/DPI 可调", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                TextButton(onClick = { runCatching { exCtx.stopService(Intent(exCtx, ExtendService::class.java)) } }) {
                    Text("停止扩展投屏", style = MaterialTheme.typography.labelMedium)
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedButton(
                onClick = { if (wirelessOn) onWirelessStop() else onWireless() },
                modifier = Modifier.fillMaxWidth().height(48.dp),
                shape = RoundedCornerShape(24.dp)
            ) {
                Text(if (wirelessOn) "停止无线投屏" else "无线投屏（局域网）", style = MaterialTheme.typography.labelLarge)
            }
            if (wirelessOn) {
                val ip = localIpv4()
                val url = "http://$ip:8099/"
                Spacer(Modifier.height(6.dp))
                Text("接收端浏览器打开 $url 观看", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                val ctx = LocalContext.current
                TextButton(onClick = {
                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    cm.setPrimaryClip(ClipData.newPlainText("lumen", url))
                    Toast.makeText(ctx, "地址已复制", Toast.LENGTH_SHORT).show()
                }) { Text("复制地址", style = MaterialTheme.typography.labelMedium) }
            }
            if (ext != null) {
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedButton(onClick = onBindInput, enabled = mode == 0, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Text(if (mode == 0) "键鼠→外接屏" else "键鼠→外接屏(镜像不可)", style = MaterialTheme.typography.labelMedium)
                    }
                    OutlinedButton(onClick = onRestoreInput, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                        Text("键鼠→平板", style = MaterialTheme.typography.labelMedium)
                    }
                }
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("悬浮球快捷切换", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                        Text("点＝键鼠切换，长按＝收回平板", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked = ballOn, onCheckedChange = { onToggleBall() })
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("设备状态")
        LumenCard {
            StatusRow("Shizuku", shizukuOk, if (shizukuOk) "已授权 · 显示与输入系统调用可用" else "未授权 · 部分功能不可用")
            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 10.dp))
            StatusRow("Root", hasRoot, if (hasRoot) "可用 · 作为后备通道" else "未检测到 · 可仅用 Shizuku")
            if (inputDevs.isNotBlank()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 10.dp))
                Text("外接键鼠", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(4.dp))
                inputDevs.lineSequence().filter { it.isNotBlank() }.take(6).forEach {
                    Text("· $it", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            SmallNavCard("显示参数", "分辨率 / 刷新率 / DPI", Modifier.weight(1f), onGoDisplay)
            SmallNavCard("应用投屏", "单应用独立到外接屏", Modifier.weight(1f), onGoApps)
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun DisplayTab(
    d: DisplayRepository.Info,
    active: DisplayRepository.Active?,
    displays: List<DisplayRepository.Info>,
    onSelectDisplay: (Int) -> Unit,
    onPickMode: (DisplayRepository.ModeInfo) -> Unit,
    onResetMode: () -> Unit,
    onApplyDpi: (Int) -> Unit,
    onResetDpi: () -> Unit,
    onRotate: (Int) -> Unit,
    onResetRotation: () -> Unit,
    onSetCustomSize: (Int, Int) -> Unit,
    onAudioExternal: () -> Unit,
    onAudioBuiltin: () -> Unit
) {
    var showMode by remember { mutableStateOf(false) }
    var showDpi by remember { mutableStateOf(false) }
    var showSize by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("显示参数", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Text(
            "显示 ${d.id} · ${if (d.external) "外接屏" else "内置屏"}",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        if (d.external) {
            Spacer(Modifier.height(12.dp))
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth().border(1.dp, WarnAmber, RoundedCornerShape(12.dp))
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("物理参数受系统限制", style = MaterialTheme.typography.labelMedium, color = WarnAmber)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "本机外接屏在镜像模式下物理分辨率/刷新/DPI 由系统锁定（实测不可改）。要调整投屏画质，请到『首页 · 镜像同屏』用『画布分辨率 / 画布 DPI』。",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        val realDisplays = displays.filter { !it.virtual }
        if (realDisplays.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                realDisplays.forEach { dd ->
                    val s = dd.id == d.id
                    Surface(
                        color = if (s) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceVariant,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.clickable { onSelectDisplay(dd.id) }
                    ) {
                        Text(
                            if (dd.external) "外接 ${dd.id}" else "内置 ${dd.id}",
                            style = MaterialTheme.typography.labelMedium,
                            color = if (s) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        LumenCard {
            Text("当前状态", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(8.dp))
            Text("${d.width}×${d.height} @ ${"%.0f".format(d.refresh)}Hz", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)
            Text(
                "密度 ${d.densityDpi} dpi" +
                    (if (active != null && active.width > 0) " · 实际 active ${active.width}×${active.height}@${"%.0f".format(active.refresh)}Hz" else ""),
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("分辨率 / 刷新率")
        LumenCard {
            ParamRow("分辨率与刷新率", "选择模式", onClick = { showMode = true })
            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp)
            ParamRow("自定义逻辑分辨率", "高级", onClick = { showSize = true })
            Text(
                "外接屏物理模式受系统限制，通常不可切换；下方自定义逻辑尺寸仅做整体缩放。",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("缩放与方向")
        LumenCard {
            ParamRow("DPI（清晰度）", "${d.densityDpi} dpi", onClick = { showDpi = true })
            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp)
            Column(Modifier.padding(vertical = 10.dp)) {
                Text("旋转", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(0, 90, 180, 270).forEach { deg ->
                        OutlinedButton(onClick = { onRotate(deg) }, shape = RoundedCornerShape(12.dp)) {
                            Text("${deg}°", style = MaterialTheme.typography.labelMedium)
                        }
                    }
                }
                TextButton(onClick = onResetRotation) { Text("解除旋转锁定", style = MaterialTheme.typography.labelSmall) }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("音频输出")
        LumenCard {
            Text("外接显示器音频由系统策略决定，应用内切换为尽力而为。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onAudioExternal, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Text("外接显示器", style = MaterialTheme.typography.labelMedium)
                }
                OutlinedButton(onClick = onAudioBuiltin, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) {
                    Text("平板扬声器", style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Spacer(Modifier.height(24.dp))
    }

    if (showMode) ModeDialog(
        d = d,
        onPick = { showMode = false; onPickMode(it) },
        onReset = { showMode = false; onResetMode() },
        onDismiss = { showMode = false }
    )
    if (showDpi) DpiDialog(
        initial = d.densityDpi,
        onApply = { showDpi = false; onApplyDpi(it) },
        onReset = { showDpi = false; onResetDpi() },
        onDismiss = { showDpi = false }
    )
    if (showSize) SizeDialog(
        onApply = { w, h -> showSize = false; onSetCustomSize(w, h) },
        onDismiss = { showSize = false }
    )
}

@Composable
private fun AppsTab(
    apps: List<AppRepository.App>,
    extId: Int?,
    lastLabel: String,
    onLaunch: (AppRepository.App) -> Unit,
    onRelaunch: () -> Unit
) {
    var q by remember { mutableStateOf("") }
    val filtered = remember(q, apps) {
        if (q.isBlank()) apps else apps.filter { it.label.contains(q, true) || it.pkg.contains(q, true) }
    }
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        Text("应用投屏", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Text(
            if (extId == null) "未连接外接显示器：接好后可把单个应用投到外接屏"
            else "把单个应用投到外接屏，平板主屏可继续独立使用",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = q, onValueChange = { q = it }, label = { Text("搜索应用") },
            singleLine = true, modifier = Modifier.fillMaxWidth()
        )
        if (lastLabel.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth().border(0.5.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))) {
                Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("上次：$lastLabel", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    TextButton(onClick = onRelaunch) { Text("重开", style = MaterialTheme.typography.labelMedium) }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(filtered) { app ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                        .clickable { if (extId != null) onLaunch(app) }
                        .padding(vertical = 12.dp, horizontal = 8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(app.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(
                        if (extId != null) "投屏" else "—",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (extId != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
            }
        }
    }
}

@Composable
private fun SettingsTab(
    context: Context,
    hasRoot: Boolean,
    shizukuOk: Boolean,
    log: String,
    onRequestShizuku: () -> Unit,
    onOpenOverlay: () -> Unit,
    onRequestNotif: () -> Unit,
    onDiag: () -> Unit,
    onCopy: () -> Unit,
    onClear: () -> Unit
) {
    val version = remember {
        runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?" }.getOrDefault("?")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        Text("设置", style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onBackground)
        Spacer(Modifier.height(16.dp))

        SectionHeader("权限")
        LumenCard {
            StatusRow("Shizuku", shizukuOk, if (shizukuOk) "已授权" else "用于显示 / 输入系统调用")
            HorizontalDivider(color = MaterialTheme.colorScheme.outline, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 10.dp))
            StatusRow("Root", hasRoot, if (hasRoot) "可用（后备）" else "可选，仅 Shizuku 即可")
            Spacer(Modifier.height(10.dp))
            Button(onClick = onRequestShizuku, shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) { Text("授权 Shizuku") }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedButton(onClick = onOpenOverlay, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("悬浮窗权限", style = MaterialTheme.typography.labelMedium) }
                OutlinedButton(onClick = onRequestNotif, modifier = Modifier.weight(1f), shape = RoundedCornerShape(14.dp)) { Text("通知权限", style = MaterialTheme.typography.labelMedium) }
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("诊断与日志")
        LumenCard {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onDiag, shape = RoundedCornerShape(14.dp)) { Text("运行诊断") }
                OutlinedButton(onClick = onCopy, shape = RoundedCornerShape(14.dp)) { Text("复制") }
                OutlinedButton(onClick = onClear, shape = RoundedCornerShape(14.dp)) { Text("清空") }
            }
            Spacer(Modifier.height(10.dp))
            Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)) {
                Text(
                    log.ifBlank { "（暂无输出。执行操作或点「运行诊断」后这里会显示结果。）" },
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp)
                )
            }
        }

        Spacer(Modifier.height(16.dp))
        SectionHeader("关于")
        LumenCard {
            InfoLine("应用", "Lumen（流明）")
            InfoLine("版本", version)
            InfoLine("许可", "GPL-3.0-or-later")
            Spacer(Modifier.height(8.dp))
            Text("小米平板有线投屏 / 扩展显示。系统层思路参考 android-display-extend（GPL-3.0）。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.height(24.dp))
    }
}

/* ------------------------------ Dialogs ------------------------------ */

@Composable
private fun ModeDialog(
    d: DisplayRepository.Info,
    onPick: (DisplayRepository.ModeInfo) -> Unit,
    onReset: () -> Unit,
    onDismiss: () -> Unit
) {
    val groups = d.modes.groupBy { it.width to it.height }
        .map { (_, list) -> list.maxByOrNull { it.refresh }!! }
        .sortedByDescending { it.width.toLong() * it.height }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("分辨率 / 刷新率") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                if (groups.isEmpty()) {
                    Text("该显示器未上报可切换的模式。", style = MaterialTheme.typography.bodyMedium)
                }
                groups.forEach { m ->
                    Row(
                        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable { onPick(m) }.padding(vertical = 12.dp, horizontal = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("${m.width}×${m.height}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            Text("最高 ${"%.0f".format(m.refresh)}Hz", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text("选择", style = MaterialTheme.typography.labelMedium, color = AccentBlue)
                    }
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
                }
            }
        },
        confirmButton = { TextButton(onClick = onReset) { Text("恢复默认") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("关闭") } }
    )
}

@Composable
private fun DpiDialog(initial: Int, onApply: (Int) -> Unit, onReset: () -> Unit, onDismiss: () -> Unit) {
    var v by remember { mutableStateOf(initial.coerceIn(120, 640).toFloat()) }
    var text by remember { mutableStateOf(initial.toString()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("调整 DPI") },
        text = {
            Column {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Slider(
                        value = v,
                        onValueChange = { v = it; text = it.toInt().toString() },
                        valueRange = 120f..640f, steps = 51,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(10.dp))
                    OutlinedTextField(
                        value = text, onValueChange = { text = it.filter { c -> c.isDigit() } },
                        label = { Text("DPI") }, singleLine = true, modifier = Modifier.width(110.dp),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                Text("DPI 越大内容越小越精细；改完 8 秒内确认。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = { TextButton(onClick = { onApply(text.toIntOrNull() ?: v.toInt()) }) { Text("应用") } },
        dismissButton = { TextButton(onClick = onReset) { Text("恢复原始") } }
    )
}

@Composable
private fun SizeDialog(onApply: (Int, Int) -> Unit, onDismiss: () -> Unit) {
    var w by remember { mutableStateOf("") }
    var h by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("自定义逻辑分辨率") },
        text = {
            Column {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = w, onValueChange = { w = it.filter { c -> c.isDigit() } },
                        label = { Text("宽") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    OutlinedTextField(
                        value = h, onValueChange = { h = it.filter { c -> c.isDigit() } },
                        label = { Text("高") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                }
                Spacer(Modifier.height(8.dp))
                Text("只改变逻辑尺寸并整体缩放，不改变物理输出。改完 8 秒内确认。", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val ww = w.toIntOrNull(); val hh = h.toIntOrNull()
                if (ww != null && hh != null && ww > 0 && hh > 0) onApply(ww, hh)
            }) { Text("应用") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } }
    )
}
