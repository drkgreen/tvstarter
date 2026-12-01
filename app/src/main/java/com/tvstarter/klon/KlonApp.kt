package com.tvstarter.klon

import android.app.Application
import java.io.File

class KlonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        // Çökme ekranının kendi sürecinde ek işleyici kurma (döngüyü önler).
        val name = runCatching { File("/proc/self/cmdline").readText().trim('\u0000') }.getOrDefault("")
        if (!name.endsWith(":crash")) CrashLog.install(this)
    }
}
