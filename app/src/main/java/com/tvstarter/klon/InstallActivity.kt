package com.tvstarter.klon

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.widget.Toast
import java.io.File

/**
 * Klon profilinde çalışır. Ana profildeki uygulamanın APK dosyalarını PackageInstaller ile
 * profile kurar (veya kaldırır) ve sistemin sonuç bildirimini bekler (Shelter'daki DummyActivity gibi).
 */
class InstallActivity : Activity() {
    companion object {
        const val ACTION_CALLBACK = "com.tvstarter.klon.INSTALL_CALLBACK"
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        handle(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    private fun handle(i: Intent) {
        try {
            if (i.action == ACTION_CALLBACK) onResult(i) else start(i)
        } catch (e: Throwable) {
            fail("İşlem başlatılamadı", e)
        }
    }

    private fun callbackIntent(id: Int): PendingIntent = PendingIntent.getActivity(
        this, id,
        Intent(this, InstallActivity::class.java).setAction(ACTION_CALLBACK),
        PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    private fun start(i: Intent) {
        val pkg = i.getStringExtra("package") ?: return finish()
        val pi = packageManager.packageInstaller
        if (i.getBooleanExtra("remove", false)) {
            CrashLog.log(this, "Kaldırma başlıyor: $pkg")
            pi.uninstall(pkg, callbackIntent(0).intentSender)
            return
        }
        val apks = listOfNotNull(i.getStringExtra("apk")) +
            (i.getStringArrayExtra("splits")?.toList() ?: emptyList())
        if (apks.isEmpty()) return fail("APK yolu yok: $pkg", null)
        CrashLog.log(this, "Kurulum başlıyor: $pkg (${apks.size} APK)")

        Thread {
            try {
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                params.setAppPackageName(pkg)
                val id = pi.createSession(params)
                pi.openSession(id).use { session ->
                    for (path in apks) {
                        val f = File(path)
                        f.inputStream().use { input ->
                            session.openWrite(f.name, 0, f.length()).use { out ->
                                input.copyTo(out)
                                session.fsync(out)
                            }
                        }
                    }
                    session.commit(callbackIntent(id).intentSender)
                }
            } catch (e: Throwable) {
                runOnUiThread { fail("APK klon profiline yazılamadı", e) }
            }
        }.start()
    }

    private fun onResult(i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        CrashLog.log(this, "Kurucu sonucu: durum=$status mesaj=$msg")
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) startActivity(confirm) else finish()
            }
            PackageInstaller.STATUS_SUCCESS -> {
                Toast.makeText(this, "Tamamlandı", Toast.LENGTH_SHORT).show()
                finish()
            }
            else -> {
                Toast.makeText(this, "İşlem başarısız: ${msg ?: status}", Toast.LENGTH_LONG).show()
                finish()
            }
        }
    }

    private fun fail(what: String, e: Throwable?) {
        CrashLog.log(this, what, e)
        Toast.makeText(this, "$what. Hata kaydına bak.", Toast.LENGTH_LONG).show()
        finish()
    }
}
