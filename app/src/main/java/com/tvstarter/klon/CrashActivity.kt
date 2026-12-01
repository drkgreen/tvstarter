package com.tvstarter.klon

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** Uygulama çökünce ayrı süreçte açılır; düz Android görünümleriyle hatayı gösterir. */
class CrashActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val trace = intent.getStringExtra("trace") ?: "Hata bilgisi yok."
        val pad = (16 * resources.displayMetrics.density).toInt()

        val title = TextView(this).apply {
            text = "Klon çöktü"
            textSize = 20f
            setTypeface(typeface, Typeface.BOLD)
        }
        val body = TextView(this).apply {
            text = trace
            textSize = 11f
            typeface = Typeface.MONOSPACE
            setTextIsSelectable(true)
        }
        val scroll = ScrollView(this).apply { addView(body) }
        val copy = Button(this).apply {
            text = "Kopyala"
            setOnClickListener {
                getSystemService(ClipboardManager::class.java)
                    .setPrimaryClip(ClipData.newPlainText("Klon hata", trace))
                Toast.makeText(this@CrashActivity, "Kopyalandı", Toast.LENGTH_SHORT).show()
            }
        }
        val share = Button(this).apply {
            text = "Paylaş"
            setOnClickListener {
                startActivity(Intent.createChooser(
                    Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, trace),
                    "Hata kaydını paylaş"))
            }
        }
        val close = Button(this).apply { text = "Kapat"; setOnClickListener { finishAndRemoveTask() } }
        val buttons = LinearLayout(this).apply {
            gravity = Gravity.END
            addView(copy); addView(share); addView(close)
        }
        setContentView(LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad * 2, pad, pad)
            addView(title)
            addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            addView(buttons)
        })
    }
}
