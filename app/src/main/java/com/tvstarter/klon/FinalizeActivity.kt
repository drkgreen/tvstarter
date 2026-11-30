package com.tvstarter.klon

import android.app.Activity
import android.os.Bundle

/** PROVISIONING_SUCCESSFUL: profil kurulumu bitince sistem bunu klon profilinde açar. */
class FinalizeActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        CrashLog.log(this, "Kurulum tamamlandı bildirimi alındı")
        Klon.enforceProfile(this)
        finish()
    }
}
