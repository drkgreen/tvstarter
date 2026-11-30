package com.tvstarter.klon

import android.app.Application

class KlonApp : Application() {
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
    }
}
