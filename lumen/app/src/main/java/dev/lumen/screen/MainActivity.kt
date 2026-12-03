// SPDX-License-Identifier: GPL-3.0-or-later
// Copyright (C) 2026 Lumen contributors
// Licensed under GPL-3.0-or-later; see LICENSE.

package dev.lumen.screen

import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import dev.lumen.screen.theme.LumenTheme
import dev.lumen.screen.ui.HomeScreen
import rikka.shizuku.Shizuku

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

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

        intent?.getStringExtra("diag")?.let { runDiag(it) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        intent.getStringExtra("diag")?.let { runDiag(it) }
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
