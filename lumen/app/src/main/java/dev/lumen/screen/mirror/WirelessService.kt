// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.mirror

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import java.io.ByteArrayOutputStream
import java.net.ServerSocket
import java.net.Socket

/**
 * W1: wireless casting. Our self-owned virtual canvas (route C) is encoded to JPEG and served as
 * MJPEG (multipart/x-mixed-replace) over a tiny HTTP server, so any device on the LAN can open
 * http://<tablet-ip>:8099/ and watch. /status returns JSON. See docs/adr/ADR-0012.
 */
class WirelessService : Service() {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var projection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var imageThread: HandlerThread? = null
    private var serverThread: Thread? = null
    private var server: ServerSocket? = null
    @Volatile private var latest: ByteArray? = null
    @Volatile private var frames = 0
    private var canvasW = 0
    private var canvasH = 0
    private var canvasDpi = 0
    private var serverPort = PORT

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat()
        val code = intent?.getIntExtra("code", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null) { stopSelf(); return START_NOT_STICKY }
        val mpm = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val mp = try { mpm.getMediaProjection(code, data) } catch (t: Throwable) { null }
        if (mp == null) { stopSelf(); return START_NOT_STICKY }
        projection = mp
        try {
            mp.registerCallback(object : MediaProjection.Callback() {
                override fun onStop() { mainHandler.post { teardown() } }
            }, mainHandler)
        } catch (_: Throwable) {}
        val dm = getSystemService(DISPLAY_SERVICE) as DisplayManager
        val metrics = android.util.DisplayMetrics()
        try { dm.getDisplay(0)?.getRealMetrics(metrics) } catch (t: Throwable) { metrics.setTo(resources.displayMetrics) }
        canvasW = intent?.getIntExtra("width", 0)?.takeIf { it > 0 } ?: metrics.widthPixels
        canvasH = intent?.getIntExtra("height", 0)?.takeIf { it > 0 } ?: metrics.heightPixels
        canvasDpi = intent?.getIntExtra("dpi", 0)?.takeIf { it > 0 } ?: metrics.densityDpi
        serverPort = intent?.getIntExtra("port", PORT)?.takeIf { it > 0 } ?: PORT
        val ht = HandlerThread("lumen-wireless-frames").also { it.start() }
        imageThread = ht
        val reader = ImageReader.newInstance(canvasW, canvasH, PixelFormat.RGBA_8888, 3)
        imageReader = reader
        reader.setOnImageAvailableListener({ r -> onFrame(r) }, Handler(ht.looper))
        virtualDisplay = try {
            mp.createVirtualDisplay(
                "lumen-wireless", canvasW, canvasH, canvasDpi,
                DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR, reader.surface, null, null
            )
        } catch (t: Throwable) { null }
        if (virtualDisplay == null) { teardown(); return START_NOT_STICKY }
        running = true
        startServer()
        return START_NOT_STICKY
    }

    private fun onFrame(reader: ImageReader) {
        val image = try { reader.acquireLatestImage() } catch (t: Throwable) { null } ?: return
        try {
            val plane = image.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * canvasW
            val bmpW = canvasW + rowPadding / pixelStride
            val bmp = Bitmap.createBitmap(bmpW, canvasH, Bitmap.Config.ARGB_8888)
            bmp.copyPixelsFromBuffer(plane.buffer)
            val cropped = if (bmpW != canvasW) Bitmap.createBitmap(bmp, 0, 0, canvasW, canvasH) else bmp
            if (cropped !== bmp) bmp.recycle()
            val scaled = if (canvasW > 1280) {
                val ow = (1280).toInt()
                val oh = (canvasH.toFloat() * 1280f / canvasW).toInt().coerceAtLeast(2)
                Bitmap.createScaledBitmap(cropped, ow, oh, false)
            } else cropped
            if (scaled !== cropped) cropped.recycle()
            val bos = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 55, bos)
            scaled.recycle()
            latest = bos.toByteArray()
            frames++
        } catch (_: Throwable) {
        } finally {
            try { image.close() } catch (_: Throwable) {}
        }
    }

    private fun startServer() {
        serverThread = Thread {
            try {
                val ss = ServerSocket(serverPort)
                server = ss
                while (running) {
                    val client = try { ss.accept() } catch (t: Throwable) { break }
                    Thread { handle(client) }.start()
                }
            } catch (_: Throwable) {
            }
        }.also { it.start() }
    }

    private fun handle(client: Socket) {
        try {
            client.tcpNoDelay = true
            val input = client.getInputStream()
            val req = ByteArray(1024)
            val n = try { input.read(req) } catch (t: Throwable) { -1 }
            val head = if (n > 0) String(req, 0, n) else ""
            val out = client.getOutputStream()
            if (head.startsWith("GET /status")) {
                val json = "{\"running\":$running,\"width\":$canvasW,\"height\":$canvasH,\"dpi\":$canvasDpi,\"frames\":$frames}"
                val body = json.toByteArray()
                out.write("HTTP/1.1 200 OK\r\nContent-Type: application/json\r\nAccess-Control-Allow-Origin: *\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
                out.write(body)
                out.flush()
            } else {
                out.write("HTTP/1.1 200 OK\r\nContent-Type: multipart/x-mixed-replace; boundary=frame\r\nCache-Control: no-store\r\nConnection: close\r\n\r\n".toByteArray())
                out.flush()
                while (running) {
                    val jpg = latest
                    if (jpg == null) { try { Thread.sleep(20) } catch (e: InterruptedException) { break }; continue }
                    val header = "--frame\r\nContent-Type: image/jpeg\r\nContent-Length: ${jpg.size}\r\n\r\n".toByteArray()
                    out.write(header)
                    out.write(jpg)
                    out.write("\r\n".toByteArray())
                    out.flush()
                    try { Thread.sleep(66) } catch (e: InterruptedException) { break }
                }
            }
            try { client.close() } catch (_: Throwable) {}
        } catch (_: Throwable) {
            try { client.close() } catch (_: Throwable) {}
        }
    }

    private fun teardown() {
        running = false
        try { server?.close() } catch (_: Throwable) {}
        server = null
        try { imageReader?.close() } catch (_: Throwable) {}
        imageReader = null
        try { virtualDisplay?.release() } catch (_: Throwable) {}
        virtualDisplay = null
        try { projection?.stop() } catch (_: Throwable) {}
        projection = null
        try { imageThread?.quitSafely() } catch (_: Throwable) {}
        imageThread = null
        stopSelf()
    }

    override fun onDestroy() { teardown(); super.onDestroy() }

    private fun startForegroundCompat() {
        val nm = getSystemService(NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            nm.createNotificationChannel(NotificationChannel(CH_ID, "Lumen 无线投屏", NotificationManager.IMPORTANCE_LOW))
        }
        val n = Notification.Builder(this, CH_ID)
            .setContentTitle("Lumen 正在无线投屏")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTI_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTI_ID, n)
        }
    }

    companion object {
        private const val CH_ID = "lumen_wireless"
        private const val NOTI_ID = 98
        const val PORT = 8099
        @Volatile var running: Boolean = false
    }
}
