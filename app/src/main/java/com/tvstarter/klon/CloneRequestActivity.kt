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
        CrashLog.log(this, "Alındı: ${intent.action} $pkg (profil sahibi=${Klon.isInsideProfile(this)})")
        try {
        if (pkg != null && pkg != packageName && Klon.isInsideProfile(this)) {
            when (intent.action) {
                Klon.ACTION_CLONE -> {
                    val dpm = Klon.dpm(this)
                    val admin = Klon.admin(this)
                    if (!dpm.installExistingPackage(admin, pkg)) {
                        // Sistem uygulamaları için yedek yol
                        dpm.enableSystemApp(admin, pkg)
                        dpm.setApplicationHidden(admin, pkg, false)
                    }
                    CrashLog.log(this, "Klonlandı: $pkg")
                }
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
        } catch (e: Throwable) {
            CrashLog.log(this, "Klon isteği başarısız: ${intent.action} $pkg", e)
        }
        finish()
    }
}
