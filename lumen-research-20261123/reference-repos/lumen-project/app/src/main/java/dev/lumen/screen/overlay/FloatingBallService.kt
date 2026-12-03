// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.WindowManager
import android.widget.TextView
import android.widget.Toast
import dev.lumen.core.input.InputRouter
import dev.lumen.core.shizuku.ShizukuBridge

/**
 * F3 floating ball: draggable overlay. Tap toggles keyboard/mouse binding between the
 * tablet (display 0) and the external display (via Shizuku). Restores input on destroy
 * so the pointer never gets stranded on a non-visible display.
 */
class FloatingBallService : Service() {
    private lateinit var wm: WindowManager
    private var ball: TextView? = null
    private var extId = -1
    private var bound = false
    private val ui = Handler(Looper.getMainLooper())
    private var longPress: Runnable? = null

    private fun restoreNow() {
        Thread {
            val msg = try {
                InputRouter.restoreAll(this)
            } catch (t: Throwable) {
                "ERR $t"
            }
            bound = false
            ui.post {
                ball?.text = "◎"
                toast("已恢复键鼠 → 平板")
                val head = msg.lineSequence().firstOrNull() ?: ""
                if (head.isNotBlank()) {
                    toast(head)
                }
            }
        }.start()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        extId = intent?.getIntExtra("EXT_ID", -1) ?: -1
        return START_NOT_STICKY
    }

    override fun onCreate() {
        super.onCreate()
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        addBall()
    }

    private fun resolveExternalId(): Int {
        return try {
            val dm = getSystemService(DISPLAY_SERVICE) as android.hardware.display.DisplayManager
            val ds = dm.displays
            (ds.firstOrNull {
                it.displayId != 0 && (it.flags and android.view.Display.FLAG_PRESENTATION) != 0
            } ?: ds.firstOrNull { it.displayId != 0 })?.displayId ?: -1
        } catch (_: Throwable) {
            -1
        }
    }

    private fun toggle() {
        if (extId < 0) {
            extId = resolveExternalId()
        }
        if (extId < 0) {
            toast("未获取到外接屏，请在 App 内重新开启悬浮球")
            return
        }
        if (!ShizukuBridge.available()) {
            toast("Shizuku 未运行，F3 需要 Shizuku")
            return
        }
        if (!ShizukuBridge.hasPermission()) {
            toast("请先在 App 内点「授权 Shizuku」")
            return
        }
        val onExt = try {
            InputRouter.isOnExternal(this)
        } catch (_: Throwable) {
            bound
        }
        val target = !onExt
        Thread {
            val msg = try {
                if (target) InputRouter.bindAllExternalToDisplay(this, extId) else InputRouter.restoreAll(this)
            } catch (t: Throwable) {
                "ERR $t"
            }
            bound = target
            ui.post {
                ball?.text = if (bound) "◉" else "◎"
                toast(if (bound) "键鼠 → 外接屏" else "键鼠 → 平板")
                val head = msg.lineSequence().firstOrNull() ?: ""
                if (head.isNotBlank()) {
                    toast(head)
                }
            }
        }.start()
    }

    private fun toast(s: String) {
        Toast.makeText(this, s, Toast.LENGTH_SHORT).show()
    }

    private fun addBall() {
        val density = resources.displayMetrics.density
        val size = (48 * density).toInt()
        val v = TextView(this).apply {
            text = "◎"
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 20f)
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#6C8CFF"))
                setStroke((2 * density).toInt(), Color.parseColor("#FFFFFF33"))
            }
            elevation = 8f
        }
        val lp = WindowManager.LayoutParams(
            size,
            size,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = (24 * density).toInt()
            y = (220 * density).toInt()
        }

        val slop = ViewConfiguration.get(this).scaledTouchSlop
        var initX = 0
        var initY = 0
        var touchX = 0
        var touchY = 0
        var moved = false

        v.setOnTouchListener { _, e ->
            when (e.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = lp.x
                    initY = lp.y
                    touchX = e.rawX.toInt()
                    touchY = e.rawY.toInt()
                    moved = false
                    longPress?.let { ui.removeCallbacks(it) }
                    val r = Runnable { longPress = null; restoreNow() }
                    longPress = r
                    ui.postDelayed(r, 650)
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = e.rawX.toInt() - touchX
                    val dy = e.rawY.toInt() - touchY
                    if (!moved && (Math.abs(dx) > slop || Math.abs(dy) > slop)) {
                        moved = true
                        longPress?.let { ui.removeCallbacks(it) }
                        longPress = null
                    }
                    if (moved) {
                        lp.x = initX + dx
                        lp.y = initY + dy
                        try {
                            wm.updateViewLayout(v, lp)
                        } catch (_: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    longPress?.let { ui.removeCallbacks(it) }
                    longPress = null
                    if (!moved) {
                        v.performClick()
                        toggle()
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(v, lp)
            ball = v
        } catch (t: Throwable) {
            Toast.makeText(this, "悬浮球添加失败：$t", Toast.LENGTH_LONG).show()
            stopSelf()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (bound) {
            Thread { try { InputRouter.restoreAll(this) } catch (_: Throwable) {} }.start()
            bound = false
        }
        ball?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        ball = null
    }
}
