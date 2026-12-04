// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen

import android.app.Presentation
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import dev.lumen.screen.theme.LumenTheme
import dev.lumen.screen.ui.HomeScreen
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    private var extendPresentation: Presentation? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Allow calling @hide framework APIs (e.g. Display.getUniqueId) used for F3 input routing.
        try {
            org.lsposed.hiddenapibypass.HiddenApiBypass.addHiddenApiExemptions("L")
        } catch (t: Throwable) {
            // ignore
        }

        try {
            Shizuku.addRequestPermissionResultListener { _, grantResult ->
                val ok = grantResult == PackageManager.PERMISSION_GRANTED
                Toast.makeText(
                    this@MainActivity,
                    if (ok) "Shizuku 已授权" else "Shizuku 授权被拒",
                    Toast.LENGTH_SHORT
                ).show()
            }
        } catch (t: Throwable) {
            // Shizuku not installed / unavailable
        }

        setContent {
            LumenTheme {
                HomeScreen(this)
            }
        }

        intent?.getStringExtra("diag")?.let { if (isDebuggable()) runDiag(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("diag")?.let { if (isDebuggable()) runDiag(it) }
    }

    private fun isDebuggable(): Boolean =
        (applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

    private fun runExtendView() {
        try {
            val dm = getSystemService(Context.DISPLAY_SERVICE) as DisplayManager
            val disp = dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY } ?: return
            val dmode = disp.mode
            val dw = dmode?.physicalWidth?.takeIf { it > 0 } ?: 1280
            val dh = dmode?.physicalHeight?.takeIf { it > 0 } ?: 720
            val ctx = createDisplayContext(disp)
            val sv = SurfaceView(ctx)
            val pres = Presentation(ctx, disp)
            pres.setContentView(sv)
            sv.holder.addCallback(object : SurfaceHolder.Callback {
                override fun surfaceCreated(h: SurfaceHolder) {
                    Thread {
                        dev.lumen.core.shizuku.ShizukuBridge.createTrustedVirtualDisplay("lumen-extend", dw, dh, 240, h.surface)
                        val id = dev.lumen.core.shizuku.ShizukuBridge.sLastDisplayId
                        val out = if (id > 0) dev.lumen.core.shell.RootShell.exec("am start --display $id -n com.android.settings/.Settings") else "noid"
                        android.util.Log.i("LumenDiag", "extendview displayId=$id am=" + out.trim().take(160))
                    }.start()
                }
                override fun surfaceChanged(h: SurfaceHolder, f: Int, w: Int, hh: Int) {}
                override fun surfaceDestroyed(h: SurfaceHolder) {}
            })
            pres.show()
            extendPresentation = pres
            android.util.Log.i("LumenDiag", "extendview presentation shown")
        } catch (t: Throwable) {
            android.util.Log.i("LumenDiag", "extendview ERR $t")
        }
    }

    private fun runDiag(kind: String) {
        Thread {
            val r = try {
                when (kind) {
                    "trustedvd" -> dev.lumen.core.shizuku.ShizukuBridge.createTrustedVirtualDisplay("lumen-trusted", 1600, 900, 240)
                    "refresh" -> {
                        val s = dev.lumen.core.shizuku.ShizukuBridge.createTrustedVirtualDisplay("lumen-rr", 1920, 1080, 240)
                        val id = dev.lumen.core.shizuku.ShizukuBridge.sLastDisplayId
                        if (id > 0) {
                            val r1 = dev.lumen.core.shizuku.ShizukuBridge.setPreferredMode(id, 0, 1920, 1080, 120f)
                            "refresh id=$id set120=$r1"
                        } else "refresh failed: $s"
                    }
                    "extend" -> {
                        val s = dev.lumen.core.shizuku.ShizukuBridge.createTrustedVirtualDisplay("lumen-trusted", 1600, 900, 240)
                        val id = dev.lumen.core.shizuku.ShizukuBridge.sLastDisplayId
                        if (id > 0) {
                            val out = dev.lumen.core.shell.RootShell.exec("am start --display $id -n com.android.settings/.Settings")
                            "extend id=$id ; am=" + out.trim().take(200)
                        } else "extend failed: $s"
                    }
                    "extendview" -> { runOnUiThread { runExtendView() }; "extendview started" }
                    "bindvd" -> {
                        val vd = dev.lumen.screen.mirror.ExtendService.activeDisplayId
                        if (vd > 0) dev.lumen.core.input.InputRouter.bindAllExternalToDisplay(this, vd) else "no active vd"
                    }
                    "extcanvas" -> {
                        val svc = android.content.Intent(this, dev.lumen.screen.mirror.ExtendService::class.java)
                        svc.putExtra("component", "com.android.settings/.Settings")
                        svc.putExtra("width", 1920); svc.putExtra("height", 1080)
                        startForegroundService(svc)
                        "extcanvas 1920x1080 requested"
                    }
                    "relgo" -> {
                        dev.lumen.core.shizuku.ShizukuBridge.createTrustedVirtualDisplay("lumen-rel", 1920, 1080, 240)
                        val id = dev.lumen.core.shizuku.ShizukuBridge.sLastDisplayId
                        Thread.sleep(1500)
                        dev.lumen.core.shizuku.ShizukuBridge.releaseTrustedVirtualDisplay()
                        "relgo id=$id released, err=${dev.lumen.core.shizuku.ShizukuBridge.sLastError}"
                    }
                    "extendservice" -> {
                        val svc = android.content.Intent(this, dev.lumen.screen.mirror.ExtendService::class.java)
                        svc.putExtra("component", "com.android.settings/.Settings")
                        startForegroundService(svc)
                        "extendservice start requested"
                    }
                    "audiocli" -> {
                        val out = dev.lumen.core.shell.RootShell.exec("CLASSPATH=" + packageCodePath + " app_process /system/bin dev.lumen.core.audio.AudioCli " + (intent?.getStringExtra("arg") ?: "ext"))
                        out.trim()
                    }
                    "audiomethods" -> {
                        val out = dev.lumen.core.shell.RootShell.exec("CLASSPATH=" + packageCodePath + " app_process /system/bin dev.lumen.core.audio.AudioCli methods")
                        out.trim()
                    }
                    "audioext" -> dev.lumen.core.display.AudioRoute.toExternal(this)
                    "audiobuiltin" -> dev.lumen.core.display.AudioRoute.toBuiltin(this)
                    else -> "unknown diag: $kind"
                }
            } catch (t: Throwable) {
                "EX " + t
            }
            android.util.Log.i("LumenDiag", "diag[$kind] => $r")
            runOnUiThread { Toast.makeText(this@MainActivity, "diag $kind: $r", Toast.LENGTH_LONG).show() }
        }.start()
    }
}
