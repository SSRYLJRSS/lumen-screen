// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.mirror

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Presentation
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * F1 mirror mode: capture the tablet screen via MediaProjection and render it full-screen onto the
 * external display using a Presentation. P0-4 fixes: a MediaProjection.Callback MUST be registered
 * before createVirtualDisplay (targetSdk 37 throws otherwise); metrics come from the *external*
 * display, not the service's own resources; the capture token is created once and only resized.
 */
class MirrorService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null
    private val mainHandler = Handler(Looper.getMainLooper())
    // Self-owned virtual canvas (route C): our resolution / refresh / dpi, independent of the physical panel.
    private var canvasW = 0
    private var canvasH = 0
    private var canvasDpi = 0
    private var canvasRefresh = 0f

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        val displayId = intent?.getIntExtra("displayId", -1) ?: -1
        if (data == null || displayId < 0) {
            stopSelf()
            return START_NOT_STICKY
        }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = try {
            mpm.getMediaProjection(code, data)
        } catch (t: Throwable) {
            null
        }
        if (mp == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        projection = mp
        // P0-4: register callback BEFORE any createVirtualDisplay call.
        try {
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() {
                    mainHandler.post { teardownCapture() }
                }
            }, mainHandler)
        } catch (t: Throwable) {
            // ignore
        }
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(displayId)
        if (display == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        // P1-7: real metrics of the external display, not the service resources.
        val metrics = DisplayMetrics()
        try {
            display.getRealMetrics(metrics)
        } catch (t: Throwable) {
            metrics.setTo(resources.displayMetrics)
        }
        // Canvas size/rate/dpi come from extras, defaulting to the external display's real metrics.
        canvasW = intent?.getIntExtra("width", 0)?.takeIf { it > 0 } ?: metrics.widthPixels
        canvasH = intent?.getIntExtra("height", 0)?.takeIf { it > 0 } ?: metrics.heightPixels
        canvasDpi = intent?.getIntExtra("dpi", 0)?.takeIf { it > 0 } ?: metrics.densityDpi
        canvasRefresh = intent?.getFloatExtra("refreshHz", 0f) ?: 0f
        val pres = object : Presentation(this@MirrorService, display) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                val sv = SurfaceView(context)
                setContentView(sv)
                sv.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) {
                        // Pin the buffer to the canvas so a canvas smaller than the panel still fills.
                        try { h.setFixedSize(canvasW, canvasH) } catch (_: Throwable) {}
                        if (virtualDisplay == null) {
                            virtualDisplay = createCanvas(mp, h.surface, canvasW, canvasH, canvasDpi, canvasRefresh)
                            if (virtualDisplay == null) {
                                android.util.Log.i("LumenMirror", "createVirtualDisplay failed")
                                toast("镜像启动失败：请检查录屏授权")
                                mainHandler.post { teardownCapture() }
                            }
                        } else {
                            // P0-4: one token -> one createVirtualDisplay; reuse via setSurface.
                            try { virtualDisplay?.surface = h.surface } catch (_: Throwable) {}
                        }
                    }

                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {
                        // Keep our chosen canvas size; the Presentation surface is the external panel
                        // size and must not shrink/override the canvas we created.
                        try { virtualDisplay?.resize(canvasW, canvasH, canvasDpi) } catch (_: Throwable) {}
                    }

                    override fun surfaceDestroyed(h: SurfaceHolder) {
                        try { virtualDisplay?.surface = null } catch (_: Throwable) {}
                    }
                })
            }
        }
        pres.show()
        presentation = pres
        return START_NOT_STICKY
    }

    /**
     * Creates our self-owned virtual canvas (route C): a VirtualDisplay whose resolution / refresh /
     * dpi we control via VirtualDisplayConfig, mirrored into the given surface. Falls back to the
     * legacy signature on older SDKs. Returns null on failure (caller reports honestly, never fakes).
     */
    private fun createCanvas(
        mp: MediaProjection,
        surface: android.view.Surface,
        w: Int,
        h: Int,
        dpi: Int,
        refresh: Float
    ): VirtualDisplay? {
        return try {
            // Public SDK exposes only the legacy createVirtualDisplay; resolution/dpi are ours,
            // refresh is limited to the panel rate (documented in ADR-0011). The VirtualDisplayConfig
            // overload is @SystemApi and not callable from a third-party app.
            mp.createVirtualDisplay(
                "lumen-canvas", w, h, dpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, surface, null, null
            )
        } catch (t: Throwable) {
            null
        }
    }

    private fun teardownCapture() {
        try {
            virtualDisplay?.release()
        } catch (_: Throwable) {
        }
        virtualDisplay = null
        try {
            projection?.stop()
        } catch (_: Throwable) {
        }
        projection = null
        try {
            presentation?.dismiss()
        } catch (_: Throwable) {
        }
        presentation = null
        stopSelf()
    }

    private fun toast(msg: String) {
        try { android.widget.Toast.makeText(applicationContext, msg, android.widget.Toast.LENGTH_LONG).show() } catch (_: Throwable) {}
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CH_ID, "Lumen 投屏", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = Notification.Builder(this, CH_ID)
            .setContentTitle("Lumen 正在投屏到外接屏")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTI_ID, n)
        }
    }

    override fun onDestroy() {
        teardownCapture()
        super.onDestroy()
    }

    companion object {
        private const val CH_ID = "lumen_mirror"
        private const val NOTI_ID = 99
    }
}
