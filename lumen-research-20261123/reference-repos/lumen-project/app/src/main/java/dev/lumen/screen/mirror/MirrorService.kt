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
import android.os.IBinder
import android.view.SurfaceHolder
import android.view.SurfaceView

/**
 * F1 mirror mode: capture the tablet screen via MediaProjection and render it full-screen
 * onto the external display using a Presentation. This gives "镜像" (same content on both),
 * complementing the "扩展" path (launch apps independently on the external display).
 */
class MirrorService : Service() {
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var presentation: Presentation? = null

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
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val display = dm.getDisplay(displayId)
        if (display == null) {
            stopSelf()
            return START_NOT_STICKY
        }
        val pres = object : Presentation(this@MirrorService, display) {
            override fun onCreate(savedInstanceState: Bundle?) {
                super.onCreate(savedInstanceState)
                val metrics = resources.displayMetrics
                val sv = SurfaceView(context)
                setContentView(sv)
                sv.holder.addCallback(object : SurfaceHolder.Callback {
                    override fun surfaceCreated(h: SurfaceHolder) {
                        virtualDisplay = mp.createVirtualDisplay(
                            "lumen-mirror",
                            metrics.widthPixels,
                            metrics.heightPixels,
                            metrics.densityDpi,
                            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
                            h.surface,
                            null,
                            null
                        )
                    }

                    override fun surfaceChanged(h: SurfaceHolder, format: Int, width: Int, height: Int) {}

                    override fun surfaceDestroyed(h: SurfaceHolder) {
                        virtualDisplay?.release()
                        virtualDisplay = null
                    }
                })
            }
        }
        pres.show()
        presentation = pres
        return START_NOT_STICKY
    }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(
                NotificationChannel(CH_ID, "Lumen 镜像", NotificationManager.IMPORTANCE_LOW)
            )
        }
        val n = Notification.Builder(this, CH_ID)
            .setContentTitle("Lumen 正在镜像到外接屏")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTI_ID, n)
        }
    }

    override fun onDestroy() {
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
        super.onDestroy()
    }

    companion object {
        private const val CH_ID = "lumen_mirror"
        private const val NOTI_ID = 99
    }
}
