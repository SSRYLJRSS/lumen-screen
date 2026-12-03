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
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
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
import dev.lumen.screen.mirror.MirrorService
import dev.lumen.screen.overlay.FloatingBallService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val GREEN = Color(0xFF6BD08A)
private val RED = Color(0xFFFF6B6B)
private val AMBER = Color(0xFFFFB020)

@Composable
fun HomeScreen(context: Context) {
    val scope = rememberCoroutineScope()

    var tab by remember { mutableStateOf(0) } // 0 概览 · 1 日志 · 2 设置
    var displays by remember { mutableStateOf<List<DisplayRepository.Info>>(emptyList()) }
    var apps by remember { mutableStateOf<List<AppRepository.App>>(emptyList()) }
    var hasRoot by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var log by remember { mutableStateOf("") }
    var ballOn by remember { mutableStateOf(false) }
    var audioDevs by remember { mutableStateOf<List<String>>(emptyList()) }
    var inputDevs by remember { mutableStateOf("") }
    var shizukuOk by remember { mutableStateOf(false) }
    var lastLabel by remember { mutableStateOf("") }
    var lastPkg by remember { mutableStateOf("") }
    var lastCls by remember { mutableStateOf("") }
    var pending by remember { mutableStateOf<String?>(null) }
    var detailId by remember { mutableStateOf<Int?>(null) }
    var pickerId by remember { mutableStateOf<Int?>(null) }
    var selectedApp by remember { mutableStateOf<AppRepository.App?>(null) }
    var mirrorTargetId by remember { mutableStateOf<Int?>(null) }

    fun refresh() {
        loading = true
        scope.launch {
            val d = withContext(Dispatchers.IO) { DisplayRepository.list(context) }
            val r = withContext(Dispatchers.IO) { RootShell.hasRoot() }
            val a = withContext(Dispatchers.IO) { AudioDevices.outputs(context) }
            val ap = withContext(Dispatchers.IO) { AppRepository.installed(context) }
            val inp = withContext(Dispatchers.IO) { runCatching { InputRouter.listExternalDevices() }.getOrDefault("") }
            val sh = withContext(Dispatchers.IO) {
                runCatching { ShizukuBridge.available() && ShizukuBridge.hasPermission() }.getOrDefault(false)
            }
            displays = d
            hasRoot = r
            audioDevs = a
            apps = ap
            inputDevs = inp
            shizukuOk = sh
            val sp = context.getSharedPreferences("lumen", Context.MODE_PRIVATE)
            lastPkg = sp.getString("lastPkg", "") ?: ""
            lastCls = sp.getString("lastCls", "") ?: ""
            lastLabel = sp.getString("lastLabel", "") ?: ""
            loading = false
        }
    }

    fun runCmd(block: () -> String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching(block).getOrElse { "ERR $it" } }.trim()
            log = r
            android.widget.Toast.makeText(context, r.take(300), android.widget.Toast.LENGTH_LONG).show()
        }
    }

    fun launchTo(displayId: Int, app: AppRepository.App) {
        context.getSharedPreferences("lumen", Context.MODE_PRIVATE).edit()
            .putString("lastPkg", app.pkg)
            .putString("lastCls", app.cls)
            .putString("lastLabel", app.label)
            .apply()
        lastPkg = app.pkg
        lastCls = app.cls
        lastLabel = app.label
        runCmd { LaunchOnDisplay.launch(displayId, app.pkg, app.cls) }
    }

    fun toggleBall(extId: Int) {
        if (!Settings.canDrawOverlays(context)) {
            val it = Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + context.packageName))
            it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(it)
            log = "请先允许「显示在其他应用上层」，再点一次开启悬浮球"
            return
        }
        val svc = Intent(context, FloatingBallService::class.java)
        svc.putExtra("EXT_ID", extId)
        if (ballOn) {
            context.stopService(svc)
            ballOn = false
            log = "悬浮球已关闭"
        } else {
            context.startService(svc)
            ballOn = true
            log = "悬浮球已开启（点=切换键鼠；长按=恢复平板）"
        }
    }

    val mirrorLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { res ->
        val data = res.data
        val id = mirrorTargetId
        if (res.resultCode == Activity.RESULT_OK && data != null && id != null) {
            val svc = Intent(context, MirrorService::class.java)
            svc.putExtra("code", res.resultCode)
            svc.putExtra("data", data)
            svc.putExtra("displayId", id)
            context.startForegroundService(svc)
            log = "镜像已开启 → 外接屏 $id"
        } else {
            log = "镜像未授权或未选择外接屏"
        }
    }

    fun startMirror(id: Int) {
        mirrorTargetId = id
        val mm = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        runCatching { mirrorLauncher.launch(mm.createScreenCaptureIntent()) }
            .onFailure { log = "无法启动录屏授权：$it" }
    }

    LaunchedEffect(Unit) { refresh() }

    LaunchedEffect(pending) {
        val p = pending ?: return@LaunchedEffect
        delay(8000)
        if (pending == p) {
            val id = p.substringAfter(':').toInt()
            when {
                p.startsWith("mode") -> runCmd { DisplayConfig.resetModePref(id) }
                p.startsWith("size") -> runCmd { DisplayConfig.resetSize(id) }
                p.startsWith("density") -> runCmd { DisplayConfig.resetDensity(id) }
                p.startsWith("rotation") -> runCmd { DisplayConfig.resetRotation(id) }
            }
            pending = null
        }
    }

    BackHandler(enabled = pickerId != null || detailId != null) {
        if (pickerId != null) pickerId = null else detailId = null
    }

    val bg = MaterialTheme.colorScheme.background

    Scaffold(
        containerColor = bg,
        bottomBar = { BottomBar(tab) { tab = it; detailId = null; pickerId = null } }
    ) { pad ->
        Box(Modifier.padding(pad).fillMaxSize().background(bg)) {
            val detail = detailId?.let { id -> displays.firstOrNull { it.id == id } }
            when {
                pickerId != null -> {
                    val id = pickerId!!
                    AppPickerScreen(
                        displayId = id,
                        apps = apps,
                        selected = selectedApp,
                        lastLabel = lastLabel,
                        onSelect = { selectedApp = it },
                        onLaunch = { app -> launchTo(id, app); pickerId = null },
                        onBack = { pickerId = null }
                    )
                }

                detail != null -> DisplayDetailScreen(
                    context = context,
                    d = detail,
                    audioDevs = audioDevs,
                    inputDevs = inputDevs,
                    lastLabel = lastLabel,
                    ballOn = ballOn,
                    shizukuOk = shizukuOk,
                    pending = pending,
                    onBack = { detailId = null },
                    onRunCmd = { runCmd(it) },
                    onPending = { pending = it },
                    onKeep = { pending = null },
                    onPickApp = { pickerId = detail.id },
                    onRelaunchLast = { if (lastPkg.isNotEmpty()) launchTo(detail.id, AppRepository.App().also { it.pkg = lastPkg; it.cls = lastCls; it.label = lastLabel }) else log = "还没有投放记录" },
                    onToggleBall = { toggleBall(detail.id) },
                    onMirror = { startMirror(detail.id) }
                )

                else -> when (tab) {
                    0 -> OverviewScreen(
                        displays = displays,
                        loading = loading,
                        hasRoot = hasRoot,
                        shizukuOk = shizukuOk,
                        inputDevs = inputDevs,
                        onRefresh = { refresh() },
                        onOpen = { detailId = it }
                    )

                    1 -> LogsScreen(
                        log = log,
                        onDiag = { runCmd { Diag.bundle() } },
                        onCopy = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("lumen-log", log))
                            log = log + "\n（已复制到剪贴板）"
                        },
                        onClear = { log = "" }
                    )

                    else -> SettingsScreen(
                        context = context,
                        hasRoot = hasRoot,
                        shizukuOk = shizukuOk,
                        onRequestShizuku = { runCatching { ShizukuBridge.requestPermission(1001) }; refresh() },
                        onDiag = { runCmd { Diag.bundle() }; tab = 1 },
                        onRefresh = { refresh() }
                    )
                }
            }
        }
    }
}

@Composable
private fun BottomBar(tab: Int, onSelect: (Int) -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, tonalElevation = 2.dp) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
            val items = listOf("概览" to "▤", "日志" to "≡", "设置" to "⚙")
            items.forEachIndexed { i, (label, glyph) ->
                val sel = tab == i
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clickable { onSelect(i) }
                        .padding(horizontal = 22.dp, vertical = 4.dp)
                ) {
                    Text(glyph, fontSize = 20.sp, color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(
                        label,
                        fontSize = 11.sp,
                        color = if (sel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun ScreenTitle(title: String, subtitle: String? = null, onBack: (() -> Unit)? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
        if (onBack != null) {
            TextButton(onClick = onBack) { Text("‹ 返回") }
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onBackground)
            if (subtitle != null) {
                Text(subtitle, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun OverviewScreen(
    displays: List<DisplayRepository.Info>,
    loading: Boolean,
    hasRoot: Boolean,
    shizukuOk: Boolean,
    inputDevs: String,
    onRefresh: () -> Unit,
    onOpen: (Int) -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        ScreenTitle("概览", "选择一块屏幕进行配置 / 投放")
        Spacer(Modifier.height(12.dp))

        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("权限与状态", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRefresh) { Text(if (loading) "刷新中…" else "刷新") }
                }
                Spacer(Modifier.height(4.dp))
                StatusLine("root", hasRoot)
                StatusLine("Shizuku", shizukuOk, onHint = "在「设置」里授权")
                if (inputDevs.isNotBlank()) {
                    Spacer(Modifier.height(6.dp))
                    Text("外接键鼠：", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    inputDevs.lineSequence().filter { it.isNotBlank() }.forEach {
                        Text("· $it", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }

        Spacer(Modifier.height(16.dp))
        Text("屏幕（点一下进入配置）", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Spacer(Modifier.height(8.dp))

        if (displays.isEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Text(
                    "未检测到屏幕。请用 USB-C 扩展坞接 HDMI 显示器后点「刷新」。",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(16.dp)
                )
            }
        } else {
            displays.filter { !it.virtual }.forEach { d ->
                Surface(
                    color = MaterialTheme.colorScheme.surface,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(bottom = 10.dp)
                        .clickable { onOpen(d.id) }
                ) {
                    Column(Modifier.padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (d.external) "外接屏" else "内置屏",
                                fontSize = 11.sp,
                                color = if (d.external) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.weight(1f)
                            )
                            Text("显示 ${d.id}", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Text(
                            d.name.ifBlank { "Display ${d.id}" },
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "${d.width}×${d.height} · ${"%.0f".format(d.refresh)}Hz · ${d.densityDpi}dpi",
                            fontSize = 12.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun StatusLine(label: String, ok: Boolean, onHint: String? = null) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
        Text(label, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurface, modifier = Modifier.width(88.dp))
        Text(if (ok) "✓ 正常" else "✗ 未就绪", fontSize = 13.sp, color = if (ok) GREEN else RED)
        if (!ok && onHint != null) {
            Text("  $onHint", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun DisplayDetailScreen(
    context: Context,
    d: DisplayRepository.Info,
    audioDevs: List<String>,
    inputDevs: String,
    lastLabel: String,
    ballOn: Boolean,
    shizukuOk: Boolean,
    pending: String?,
    onBack: () -> Unit,
    onRunCmd: (() -> String) -> Unit,
    onPending: (String) -> Unit,
    onKeep: () -> Unit,
    onPickApp: () -> Unit,
    onRelaunchLast: () -> Unit,
    onToggleBall: () -> Unit,
    onMirror: () -> Unit
) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        ScreenTitle(if (d.external) "外接屏配置" else "内置屏配置", "显示 ${d.id} · ${d.width}×${d.height}", onBack = onBack)
        Spacer(Modifier.height(12.dp))

        if (pending != null) {
            Surface(color = Color(0xFF3A2E17), shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                    Text("8 秒后自动恢复，确认没问题？", fontSize = 12.sp, color = AMBER, modifier = Modifier.weight(1f))
                    TextButton(onClick = onKeep) { Text("保留") }
                }
            }
        }

        val modeChoices = d.modes
            .groupBy { it.width to it.height }
            .map { (res, list) -> Triple(res.first, res.second, list.maxBy { it.refresh }) }
            .sortedByDescending { it.first.toLong() * it.second }
        val curMode = d.modes.firstOrNull {
            it.width == d.width && it.height == d.height && kotlin.math.abs(it.refresh - d.refresh) < 1f
        }

        // 信息
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("显示信息", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                Spacer(Modifier.height(6.dp))
                InfoRow("名称", d.name)
                InfoRow("显示 ID", d.id.toString())
                InfoRow("分辨率", "${d.width}×${d.height}")
                InfoRow("刷新率", "${"%.0f".format(d.refresh)} Hz")
                InfoRow("密度", "${d.densityDpi} dpi")
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("F2 · 投放应用（单应用投到这块屏，平板主屏独立）") {
            Button(onClick = onPickApp, modifier = Modifier.fillMaxWidth()) { Text("选择应用并投放…") }
            if (lastLabel.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                OutlinedButton(onClick = onRelaunchLast, modifier = Modifier.fillMaxWidth()) { Text("重开「$lastLabel」") }
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("F1 · 分辨率 / 刷新率（列出全部支持模式，点了实测；8 秒内不确认自动回滚）") {
            Text("当前：${d.width}×${d.height} @ ${"%.0f".format(d.refresh)}Hz · ${d.densityDpi}dpi", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.height(6.dp))
            Text("全部模式（共 ${d.modes.size} 个，含低刷/中间分辨率，不隐藏）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                d.modes.sortedWith(
                    compareByDescending<DisplayRepository.ModeInfo> { it.width.toLong() * it.height }
                        .thenByDescending { it.refresh }
                ).forEach { mode ->
                    val isCur = mode.width == d.width && mode.height == d.height &&
                        kotlin.math.abs(mode.refresh - d.refresh) < 1f
                    OutlinedButton(
                        onClick = {
                            onRunCmd { DisplayConfig.setModePref(d.id, mode.modeId, mode.width, mode.height, mode.refresh) }
                            onPending("mode:${d.id}")
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            "${mode.width}×${mode.height} @ ${"%.0f".format(mode.refresh)}Hz  [模式 ${mode.modeId}]" +
                                if (isCur) "  ← 当前" else "",
                            fontSize = 12.sp
                        )
                    }
                }
            }
            TextButton(onClick = { onRunCmd { DisplayConfig.resetModePref(d.id) } }) { Text("恢复默认模式", fontSize = 12.sp) }

            Spacer(Modifier.height(10.dp))
            Text("自定义分辨率（直接输入宽×高，任意数值）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var cw by remember { mutableStateOf("") }
            var chh by remember { mutableStateOf("") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                OutlinedTextField(
                    value = cw, onValueChange = { cw = it.filter { c -> c.isDigit() } },
                    label = { Text("宽") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                OutlinedTextField(
                    value = chh, onValueChange = { chh = it.filter { c -> c.isDigit() } },
                    label = { Text("高") }, singleLine = true,
                    modifier = Modifier.weight(1f),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
                Button(onClick = {
                    val w = cw.toIntOrNull()
                    val hh = chh.toIntOrNull()
                    if (w != null && hh != null && w > 0 && hh > 0) {
                        onRunCmd { DisplayConfig.setSize(d.id, w, hh) }
                        onPending("size:${d.id}")
                    }
                }) { Text("应用") }
            }

            Spacer(Modifier.height(10.dp))
            Text("DPI（拖动滑动条或直接输入数字）", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            var dpiText by remember { mutableStateOf(d.densityDpi.toString()) }
            var dpiSlider by remember(d.densityDpi) { mutableStateOf(d.densityDpi.toFloat().coerceIn(120f, 640f)) }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Slider(
                    value = dpiSlider,
                    onValueChange = { dpiSlider = it; dpiText = it.toInt().toString() },
                    valueRange = 120f..640f,
                    steps = 51,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = dpiText, onValueChange = { dpiText = it.filter { c -> c.isDigit() } },
                    label = { Text("DPI") }, singleLine = true,
                    modifier = Modifier.width(120.dp),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                Button(onClick = {
                    val v = dpiText.toIntOrNull() ?: dpiSlider.toInt()
                    if (v > 0) { onRunCmd { DisplayConfig.setDensity(d.id, v) }; onPending("density:${d.id}") }
                }) { Text("应用 DPI") }
                TextButton(onClick = { onRunCmd { DisplayConfig.resetDensity(d.id) } }) { Text("恢复原始 DPI", fontSize = 12.sp) }
            }

            Spacer(Modifier.height(8.dp))
            Text("旋转", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                listOf(0, 90, 180, 270).forEach { deg ->
                    OutlinedButton(onClick = { onRunCmd { DisplayConfig.setRotation(d.id, deg) }; onPending("rotation:${d.id}") }) {
                        Text("$deg°", fontSize = 11.sp)
                    }
                }
            }
            TextButton(onClick = { onRunCmd { DisplayConfig.resetRotation(d.id) } }) { Text("解除旋转锁定", fontSize = 12.sp) }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("F1 · 音频输出 / 镜像") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { onRunCmd { AudioRoute.toExternal(context) } }) { Text("音频→外接", fontSize = 12.sp) }
                OutlinedButton(onClick = { onRunCmd { AudioRoute.toBuiltin(context) } }) { Text("音频→平板", fontSize = 12.sp) }
            }
            if (audioDevs.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                audioDevs.forEach { Text("· $it", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onMirror) { Text("镜像这块屏 → 显示器", fontSize = 12.sp) }
                OutlinedButton(onClick = {
                    context.stopService(Intent(context, MirrorService::class.java))
                }) { Text("停止镜像", fontSize = 12.sp) }
            }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("F3 · 悬浮球（键鼠切换）") {
            Text(
                if (shizukuOk) "Shizuku 已授权。" else "Shizuku 未授权：F3 切换需要 Shizuku 或 root。",
                fontSize = 12.sp,
                color = if (shizukuOk) GREEN else AMBER
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { onRunCmd { InputRouter.bindAllExternalToDisplay(context, d.id) } },
                    modifier = Modifier.weight(1f)
                ) { Text("键鼠→这块屏", fontSize = 12.sp) }
                OutlinedButton(
                    onClick = { onRunCmd { InputRouter.restoreAll(context) } },
                    modifier = Modifier.weight(1f)
                ) { Text("键鼠→平板", fontSize = 12.sp) }
            }
            Spacer(Modifier.height(8.dp))
            Button(onClick = onToggleBall, modifier = Modifier.fillMaxWidth()) {
                Text(if (ballOn) "关闭悬浮球" else "开启悬浮球")
            }
            Text(
                "点悬浮球＝键鼠在平板↔这块屏切换；长按＝立即恢复平板。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun InfoRow(k: String, v: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
        Text(k, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(92.dp))
        Text(v.ifBlank { "-" }, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurface)
    }
}

@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = MaterialTheme.colorScheme.onSurface)
            Spacer(Modifier.height(10.dp))
            content()
        }
    }
}

@Composable
private fun AppPickerScreen(
    displayId: Int,
    apps: List<AppRepository.App>,
    selected: AppRepository.App?,
    lastLabel: String,
    onSelect: (AppRepository.App) -> Unit,
    onLaunch: (AppRepository.App) -> Unit,
    onBack: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(query, apps) {
        if (query.isBlank()) apps else apps.filter {
            it.label.contains(query, true) || it.pkg.contains(query, true)
        }
    }
    Column(Modifier.fillMaxSize().padding(16.dp)) {
        ScreenTitle("选择要投放的应用", "目标：显示 $displayId · 共 ${apps.size} 个应用", onBack = onBack)
        Spacer(Modifier.height(10.dp))
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索应用或包名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(Modifier.height(8.dp))

        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                Text(
                    "已选：" + (selected?.label ?: "（未选，点下面列表选择）"),
                    fontSize = 14.sp,
                    color = if (selected != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (selected != null) {
                    Text(selected.pkg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(8.dp))
                    Button(onClick = { onLaunch(selected) }, modifier = Modifier.fillMaxWidth()) {
                        Text("投放到显示 $displayId")
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))

        LazyColumn(Modifier.weight(1f).fillMaxWidth()) {
            items(filtered) { app ->
                val isSel = selected?.pkg == app.pkg && selected?.cls == app.cls
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onSelect(app) }
                        .background(if (isSel) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f) else Color.Transparent)
                        .padding(vertical = 12.dp, horizontal = 8.dp)
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(app.label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(app.pkg, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Text(if (isSel) "✓" else "", color = MaterialTheme.colorScheme.primary, fontSize = 18.sp)
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant, thickness = 0.5.dp)
            }
        }
    }
}

@Composable
private fun LogsScreen(log: String, onDiag: () -> Unit, onCopy: () -> Unit, onClear: () -> Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp)) {
        ScreenTitle("日志 / 诊断", "操作结果与 G3 取证")
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onDiag) { Text("诊断(G3)", fontSize = 12.sp) }
            OutlinedButton(onClick = onCopy) { Text("复制", fontSize = 12.sp) }
            OutlinedButton(onClick = onClear) { Text("清空", fontSize = 12.sp) }
        }
        Spacer(Modifier.height(12.dp))
        Surface(color = MaterialTheme.colorScheme.surface, shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxSize()) {
            Text(
                log.ifBlank { "（暂无输出。执行操作或点「诊断(G3)」后这里会显示结果。）" },
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.verticalScroll(rememberScrollState()).padding(12.dp)
            )
        }
    }
}

@Composable
private fun SettingsScreen(
    context: Context,
    hasRoot: Boolean,
    shizukuOk: Boolean,
    onRequestShizuku: () -> Unit,
    onDiag: () -> Unit,
    onRefresh: () -> Unit
) {
    val version = remember {
        runCatching {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
        }.getOrDefault("?")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp)) {
        ScreenTitle("设置", "权限、诊断与关于")
        Spacer(Modifier.height(12.dp))

        SectionCard("权限") {
            StatusLine("root", hasRoot)
            StatusLine("Shizuku", shizukuOk)
            Spacer(Modifier.height(8.dp))
            Button(onClick = onRequestShizuku, modifier = Modifier.fillMaxWidth()) { Text("授权 Shizuku") }
            TextButton(onClick = onRefresh) { Text("刷新状态", fontSize = 12.sp) }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("诊断") {
            OutlinedButton(onClick = onDiag, modifier = Modifier.fillMaxWidth()) { Text("打开诊断日志 (G3)") }
        }

        Spacer(Modifier.height(14.dp))
        SectionCard("关于") {
            InfoRow("应用", "Lumen（流明）")
            InfoRow("版本", version)
            InfoRow("许可", "GPL-3.0-or-later")
            Text(
                "小米平板有线投屏 / 扩展显示。复用 android-display-extend（GPL-3.0）的系统层思路。",
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp)
            )
        }
        Spacer(Modifier.height(24.dp))
    }
}
