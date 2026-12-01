package com.tvstarter.klon

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.system.exitProcess

/** Uygulama içi hata kaydı: yakalanmayan çökmeleri ve elle bildirilen hataları dosyaya yazar. */
object CrashLog {
    private const val FILE = "klon-hata.log"
    private const val MAX_BYTES = 100_000L

    private fun file(ctx: Context) = File(ctx.applicationContext.filesDir, FILE)

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            val text = runCatching { write(app, "ÇÖKME (${thread.name})", error) }.getOrNull()
            // Çökme ekranını ayrı süreçte aç; böylece uygulama açılışta çökse bile hata görülebilir.
            val shown = runCatching {
                app.startActivity(
                    Intent(app, CrashActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
                        .putExtra("trace", (text ?: error.stackTraceToString()).takeLast(30_000))
                )
            }.isSuccess
            if (shown) {
                Thread.sleep(300)
                Process.killProcess(Process.myPid())
                exitProcess(10)
            } else {
                previous?.uncaughtException(thread, error)
            }
        }
    }

    fun log(ctx: Context, message: String, error: Throwable? = null) {
        runCatching { write(ctx.applicationContext, message, error) }
    }

    fun read(ctx: Context): String =
        runCatching { file(ctx).takeIf { it.exists() }?.readText() }.getOrNull().orEmpty()

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }

    @Synchronized
    private fun write(ctx: Context, message: String, error: Throwable?): String {
        val f = file(ctx)
        if (f.exists() && f.length() > MAX_BYTES) f.delete()
        val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        val inProfile = runCatching { Klon.isInsideProfile(ctx) }.getOrDefault(false)
        val sb = StringBuilder()
        sb.append("=== ").append(time).append(" | ").append(message).append('\n')
        sb.append("Cihaz: ${Build.MANUFACTURER} ${Build.MODEL}, Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})\n")
        sb.append("Profil: ${if (inProfile) "klon profili" else "ana profil"}\n")
        if (error != null) {
            val sw = StringWriter()
            error.printStackTrace(PrintWriter(sw))
            sb.append(sw).append('\n')
        }
        f.appendText(sb.toString())
        return sb.toString()
    }
}
