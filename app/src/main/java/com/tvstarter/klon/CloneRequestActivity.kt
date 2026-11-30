package com.tvstarter.klon

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.os.Bundle

/** Klon profilinde çalışır: ana profilden gelen "klonla / sil" isteğini uygular. */
class CloneRequestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.data?.schemeSpecificPart
        if (pkg != null && pkg != packageName && Klon.isInsideProfile(this)) {
            when (intent.action) {
                Klon.ACTION_CLONE ->
                    Klon.dpm(this).installExistingPackage(Klon.admin(this), pkg)
                Klon.ACTION_REMOVE -> {
                    val pi = PendingIntent.getBroadcast(
                        this, 0,
                        Intent(this, UninstallResultReceiver::class.java),
                        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
                    )
                    packageManager.packageInstaller.uninstall(pkg, pi.intentSender)
                }
            }
        }
        finish()
    }
}
