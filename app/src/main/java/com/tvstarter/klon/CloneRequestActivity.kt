package com.tvstarter.klon

import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Bundle

/** Klon profilinde çalışır: ana profilden gelen "klonla / sil" isteğini uygular. */
class CloneRequestActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val pkg = intent.data?.schemeSpecificPart
        CrashLog.log(this, "Alındı: ${intent.action} $pkg (profil sahibi=${Klon.isInsideProfile(this)})")
        try {
            if (pkg != null && pkg != packageName && Klon.isInsideProfile(this)) {
                // Kurulumdan hemen önce izin/kısıt ayarlarını tazele.
                Klon.enforceProfile(this)
                when (intent.action) {
                    Klon.ACTION_CLONE -> clone(pkg)
                    Klon.ACTION_REMOVE -> remove(pkg)
                }
            }
        } catch (e: Throwable) {
            CrashLog.log(this, "Klon isteği başarısız: ${intent.action} $pkg", e)
        }
        finish()
    }

    private fun clone(pkg: String) {
        if (intent.getBooleanExtra("system", false)) {
            // Sistem uygulamaları profile zaten gömülü; sadece etkinleştirilir.
            val dpm = Klon.dpm(this)
            dpm.enableSystemApp(Klon.admin(this), pkg)
            dpm.setApplicationHidden(Klon.admin(this), pkg, false)
            CrashLog.log(this, "Sistem uygulaması etkinleştirildi: $pkg")
        } else {
            startInstaller(Intent(this, InstallActivity::class.java).apply {
                putExtra("package", pkg)
                putExtra("apk", intent.getStringExtra("apk"))
                putExtra("splits", intent.getStringArrayExtra("splits"))
            })
        }
    }

    private fun remove(pkg: String) {
        val inProfile = runCatching { packageManager.getApplicationInfo(pkg, 0) }.getOrNull()
        if (inProfile != null && inProfile.flags and ApplicationInfo.FLAG_SYSTEM != 0) {
            // Sistem uygulaması kaldırılamaz; gizlenir.
            Klon.dpm(this).setApplicationHidden(Klon.admin(this), pkg, true)
            CrashLog.log(this, "Sistem uygulaması gizlendi: $pkg")
        } else {
            startInstaller(Intent(this, InstallActivity::class.java).apply {
                putExtra("package", pkg)
                putExtra("remove", true)
            })
        }
    }

    private fun startInstaller(i: Intent) {
        i.component = ComponentName(this, InstallActivity::class.java)
        startActivity(i)
    }
}
