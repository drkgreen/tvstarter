package top.niunaijun.blackboxa.util

import android.app.Activity
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Uygulamanın kendi logcat çıktısını (uyarı/hata + kurulum satırları) ekranda gösterir. */
object LogViewer {
    private val levelRegex = Regex("^\\S+\\s+\\S+\\s+([VDIWEF])/")

    private fun readLogs(): String =
        try {
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "4000"))
            val lines = p.inputStream.bufferedReader().readLines()
            val keep = lines.filter { line ->
                val level = levelRegex.find(line)?.groupValues?.get(1)
                level == "W" || level == "E" || level == "F" ||
                    line.contains("getVmInstallList") || line.contains("nstall", ignoreCase = true)
            }
            val text = keep.takeLast(300).joinToString("\n")
            val header = "Cihaz: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, " +
                "Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n\n"
            (header + text).takeLast(60_000)
        } catch (e: Throwable) {
            "Günlük okunamadı: $e"
        }

    fun show(activity: Activity) {
        val pad = (12 * activity.resources.displayMetrics.density).toInt()
        val tv = TextView(activity).apply {
            textSize = 10f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
            setPadding(pad, pad, pad, pad)
            text = "Yükleniyor…"
        }
        val scroll = ScrollView(activity).apply { addView(tv) }
        val dialog = AlertDialog.Builder(activity)
            .setTitle("Hata kaydı")
            .setView(scroll)
            .setPositiveButton("Kopyala", null)
            .setNeutralButton("Paylaş", null)
            .setNegativeButton("Kapat", null)
            .create()
        dialog.show()

        var current = ""
        Thread {
            val logs = readLogs()
            activity.runOnUiThread {
                current = logs
                tv.text = logs
                scroll.post { scroll.fullScroll(ScrollView.FOCUS_DOWN) }
            }
        }.start()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("BlackBox hata kaydı", current))
            Toast.makeText(activity, "Kopyalandı", Toast.LENGTH_SHORT).show()
        }
        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            activity.startActivity(
                Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, current),
                    "Hata kaydını paylaş"
                )
            )
        }
    }
}
