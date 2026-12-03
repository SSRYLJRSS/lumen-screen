// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.mirror

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Presentation
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.Log
import android.view.Display
import android.view.SurfaceHolder
import android.view.SurfaceView
import android.view.ViewGroup
import dev.lumen.core.shell.RootShell
import dev.lumen.core.shizuku.ShizukuBridge

/**
 * Extend mode: create a Shizuku TRUSTED non-projection virtual display (canHostTasks) and render it
 * onto the external display via a full-screen Presentation+SurfaceView, then host a target app on it
 * (tablet stays independent). Canvas defaults to the external display real metrics so it fills.
 */
class ExtendService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var presentation: Presentation? = null
    private var surfaceView: SurfaceView? = null
    private var displayId = -1

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val component = intent?.getStringExtra("component")
        if (component.isNullOrBlank()) { stopSelf(); return START_NOT_STICKY }
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val disp = dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY && (it.flags and Display.FLAG_PRESENTATION) != 0 }
            ?: dm.displays.firstOrNull { it.displayId != Display.DEFAULT_DISPLAY }
        if (disp == null) { stopSelf(); return START_NOT_STICKY }
        val metrics = DisplayMetrics()
        try { disp.getRealMetrics(metrics) } catch (t: Throwable) { metrics.setTo(resources.displayMetrics) }
        val w = intent?.getIntExtra("width", 0)?.takeIf { it > 0 } ?: metrics.widthPixels
        val h = intent?.getIntExtra("height", 0)?.takeIf { it > 0 } ?: metrics.heightPixels
        val dpi = intent?.getIntExtra("dpi", 0)?.takeIf { it > 0 } ?: metrics.densityDpi
        mainHandler.post {
            try {
                val ctx = createDisplayContext(disp)
                val sv = SurfaceView(ctx)
                val pres = Presentation(ctx, disp)
                pres.setContentView(sv, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                sv.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        Thread {
                            ShizukuBridge.createTrustedVirtualDisplay("lumen-extend", w, h, dpi, holder.surface)
                            displayId = ShizukuBridge.sLastDisplayId
                            if (displayId > 0) activeDisplayId = displayId
                            val pkg = component.substringBefore('/')
                            val out = if (displayId > 0) {
                                RootShell.exec("am force-stop " + pkg)
                                RootShell.exec("am start --display $displayId -n $component")
                            } else "noid"
                            Log.i("LumenExtend", "displayId=$displayId comp=$component am=" + out.trim().take(160))
                        }.start()
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, f: Int, ww: Int, hh: Int) {}
                    override fun surfaceDestroyed(holder: SurfaceHolder) {}
                })
                pres.show()
                presentation = pres
                surfaceView = sv
                Log.i("LumenExtend", "presentation shown on ${disp.displayId} ${w}x${h}@${dpi}dpi")
            } catch (t: Throwable) {
                Log.i("LumenExtend", "ERR $t")
            }
        }
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CH_ID, "Lumen 扩展投屏", NotificationManager.IMPORTANCE_LOW))
        }
        val n = Notification.Builder(this, CH_ID)
            .setContentTitle("Lumen 扩展投屏到外接屏")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTI_ID, n)
        }
    }

    override fun onDestroy() {
        try { presentation?.dismiss() } catch (_: Throwable) {}
        presentation = null
        surfaceView = null
        try { ShizukuBridge.releaseTrustedVirtualDisplay() } catch (_: Throwable) {}
        activeDisplayId = -1
        try { dev.lumen.core.input.InputRouter.restoreAll(applicationContext) } catch (_: Throwable) {}
        super.onDestroy()
    }

    companion object {
        private const val CH_ID = "lumen_extend"
        private const val NOTI_ID = 97
        /** Display id of the current trusted virtual display, or -1. Used to route input to it. */
        @Volatile @JvmStatic
        var activeDisplayId: Int = -1
    }
}
