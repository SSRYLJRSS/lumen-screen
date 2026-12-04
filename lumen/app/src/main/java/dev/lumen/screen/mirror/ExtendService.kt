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
import android.widget.FrameLayout
import android.widget.Toast
import dev.lumen.core.input.InputRouter
import dev.lumen.core.shell.RootShell
import dev.lumen.core.shizuku.ShizukuBridge

/**
 * Extend mode: create a Shizuku TRUSTED non-projection virtual display (canHostTasks) and render it
 * onto the external display via a full-screen Presentation+SurfaceView, then host a target app on it
 * (tablet stays independent).
 *
 * P0 fixes (2026-12-04):
 *  - teardownSession() at the top of onStartCommand: switching target / re-entry never stacks a 2nd
 *    Presentation nor leaks a VirtualDisplay (fixes "不关整个 App 就不能切换").
 *  - Verify Shizuku.available() && hasPermission() BEFORE showing anything: on failure we never leave
 *    a black Presentation on the external screen (fixes one black-screen cause).
 *  - The SurfaceView buffer is pinned to the chosen canvas via setFixedSize; the compositor scales it
 *    to the full panel, so a canvas smaller than the panel still fills (fixes black-band/black area).
 */
class ExtendService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    @Volatile private var presentation: Presentation? = null
    @Volatile private var surfaceView: SurfaceView? = null
    @Volatile private var displayId = -1
    /** Monotonic session id so a late surfaceCreated/thread from an old session can self-cancel. */
    @Volatile private var sessionSeq = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val component = intent?.getStringExtra("component")
        if (component.isNullOrBlank()) {
            teardownSession()
            stopSelf()
            return START_NOT_STICKY
        }

        // Invalidate any in-flight old session first, then tear down the previous one.
        val mySession = ++sessionSeq
        teardownSession()

        if (!(ShizukuBridge.available() && ShizukuBridge.hasPermission())) {
            Log.i(TAG, "Shizuku not ready: available=" + ShizukuBridge.available() + " perm=" + ShizukuBridge.hasPermission())
            toast("Shizuku 未运行或未授权：请先启动 Shizuku 并授权 Lumen")
            stopSelf()
            return START_NOT_STICKY
        }

        // Single source of truth for the external target (physical TYPE_EXTERNAL only; never
        // a virtual / wifi / overlay / internal display).
        val extInfo = dev.lumen.core.display.DisplayRepository.findExternal(this)
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val disp = extInfo?.let { dm.getDisplay(it.id) }
        if (disp == null) {
            toast("未检测到外接显示器")
            stopSelf()
            return START_NOT_STICKY
        }

        val metrics = DisplayMetrics()
        try { disp.getRealMetrics(metrics) } catch (t: Throwable) { metrics.setTo(resources.displayMetrics) }
        val panelW = metrics.widthPixels
        val panelH = metrics.heightPixels
        val panelDpi = metrics.densityDpi
        val cw = intent?.getIntExtra("width", 0)?.takeIf { it > 0 } ?: panelW
        val ch = intent?.getIntExtra("height", 0)?.takeIf { it > 0 } ?: panelH
        val cdpi = intent?.getIntExtra("dpi", 0)?.takeIf { it > 0 } ?: panelDpi

        mainHandler.post {
            if (mySession != sessionSeq) return@post
            try {
                val ctx = createDisplayContext(disp)
                val root = FrameLayout(ctx)
                val sv = SurfaceView(ctx)
                root.addView(
                    sv,
                    FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                val pres = Presentation(ctx, disp)
                pres.setContentView(
                    root,
                    ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                )
                sv.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(holder: SurfaceHolder) {
                        // Pin the buffer to the canvas; the view stays panel-sized so it scales to fill.
                        try { holder.setFixedSize(cw, ch) } catch (_: Throwable) {}
                        Thread {
                            if (mySession != sessionSeq) return@Thread
                            ShizukuBridge.createTrustedVirtualDisplay("lumen-extend", cw, ch, cdpi, holder.surface)
                            val id = ShizukuBridge.sLastDisplayId
                            if (id <= 0) {
                                Log.i(TAG, "createTrustedVirtualDisplay failed: " + ShizukuBridge.sLastError)
                                toast("创建虚拟屏失败：请检查 Shizuku 是否已授权")
                                mainHandler.post { teardownSession(); stopSelf() }
                                return@Thread
                            }
                            displayId = id
                            activeDisplayId = id
                            if (component == "##desktop##") {
                                val out = RootShell.exec("am start --display " + id + " -a android.intent.action.MAIN -c android.intent.category.HOME")
                                Log.i(TAG, "displayId=" + id + " whole-desktop am=" + out.trim().take(160))
                            } else {
                                val pkg = component.substringBefore('/')
                                RootShell.exec("am force-stop " + pkg)
                                val out = RootShell.exec("am start --display " + id + " -n " + component)
                                Log.i(TAG, "displayId=" + id + " comp=" + component + " am=" + out.trim().take(160))
                            }
                        }.start()
                    }
                    override fun surfaceChanged(holder: SurfaceHolder, f: Int, ww: Int, hh: Int) {}
                    override fun surfaceDestroyed(holder: SurfaceHolder) {}
                })
                pres.show()
                presentation = pres
                surfaceView = sv
                Log.i(TAG, "presentation shown on " + disp.displayId + " canvas=" + cw + "x" + ch + " panel=" + panelW + "x" + panelH + "@" + panelDpi + "dpi")
            } catch (t: Throwable) {
                Log.i(TAG, "ERR " + t)
                toast("扩展投屏失败：" + (t.message ?: ""))
                teardownSession()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    /** Dismiss the current Presentation, release the trusted VD, and reset input. Idempotent. */
    private fun teardownSession() {
        try { presentation?.dismiss() } catch (_: Throwable) {}
        presentation = null
        surfaceView = null
        try { ShizukuBridge.releaseTrustedVirtualDisplay() } catch (_: Throwable) {}
        displayId = -1
        activeDisplayId = -1
        try { InputRouter.restoreAll(applicationContext) } catch (_: Throwable) {}
    }

    private fun toast(msg: String) {
        try { mainHandler.post { Toast.makeText(applicationContext, msg, Toast.LENGTH_LONG).show() } } catch (_: Throwable) {}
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
        ++sessionSeq
        teardownSession()
        super.onDestroy()
    }

    companion object {
        private const val TAG = "LumenExtend"
        private const val CH_ID = "lumen_extend"
        private const val NOTI_ID = 97
        /** Display id of the current trusted virtual display, or -1. Used to route input to it. */
        @Volatile @JvmStatic
        var activeDisplayId: Int = -1
    }
}
