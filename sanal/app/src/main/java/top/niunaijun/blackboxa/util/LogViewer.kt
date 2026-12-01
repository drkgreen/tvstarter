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
            val p = Runtime.getRuntime().exec(arrayOf("logcat", "-d", "-v", "time", "-t", "6000"))
            val lines = p.inputStream.bufferedReader().readLines()

            // Önemli satırlar: uyarı/hata + kurulumla ilgili satırlar (liste yükleme gürültüsü hariç)
            val important = lines.filter { line ->
                val level = levelRegex.find(line)?.groupValues?.get(1)
                val noisy = line.contains("getVmInstallList") && level != "E"
                !noisy && (level == "W" || level == "E" || level == "F" ||
                    line.contains("nstall", ignoreCase = true))
            }

            // Uzun hata izlerini kısalt: aynı hatanın ilk 8 "at" satırı kalsın
            val trimmed = ArrayList<String>()
            var atRun = 0
            for (line in important) {
                val isAt = line.substringAfter("): ", "").trimStart().startsWith("at ")
                if (isAt) {
                    atRun++
                    if (atRun > 8) continue
                } else {
                    atRun = 0
                }
                trimmed.add(line)
            }

            // Tekrarlayan satırları birleştir (zaman damgası hariç aynı içerik)
            val merged = LinkedHashMap<String, Pair<String, Int>>()
            for (line in trimmed) {
                val key = if (line.length > 19) line.substring(19) else line
                val prev = merged.remove(key)
                merged[key] = Pair(line, (prev?.second ?: 0) + 1)
            }

            val out = StringBuilder()
            out.append("Cihaz: ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, ")
                .append("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT})\n")
                .append("(en yeni satırlar üstte)\n\n")
            for ((line, count) in merged.values.reversed()) {
                out.append(line)
                if (count > 1) out.append("  (x").append(count).append(")")
                out.append('\n')
                if (out.length > 25_000) break
            }
            out.toString()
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
            .setNegativeButton("Temizle", null)
            .create()
        dialog.show()

        var current = ""
        Thread {
            val logs = readLogs()
            activity.runOnUiThread {
                current = logs
                tv.text = logs
            }
        }.start()

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val cm = activity.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as ClipboardManager
            cm.setPrimaryClip(ClipData.newPlainText("BlackBox hata kaydı", current))
            Toast.makeText(activity, "Kopyalandı", Toast.LENGTH_SHORT).show()
        }
        dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {
            try {
                Runtime.getRuntime().exec(arrayOf("logcat", "-c")).waitFor()
            } catch (_: Throwable) {
            }
            current = "Temizlendi. Şimdi klonlamayı tekrar dene, sonra Hata kaydı'nı yeniden aç."
            tv.text = current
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
