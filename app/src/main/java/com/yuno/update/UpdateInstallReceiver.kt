package com.yuno.update

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.io.File

class UpdateInstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            AppUpdater.ACTION_INSTALL_STATUS -> {
                AppUpdater.onPackageInstallerStatus(context.applicationContext, intent)
            }
            Intent.ACTION_MY_PACKAGE_REPLACED -> {
                val app = context.applicationContext
                Thread {
                    runCatching {
                        val updates = File(app.cacheDir, "updates")
                        updates.listFiles()?.forEach { it.delete() }
                    }.onFailure {
                        Log.w("GYTubeUpdater", "Post-update cleanup warning: ${it.message}")
                    }
                }.start()
            }
        }
    }
}
