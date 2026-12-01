package com.tvstarter.klon

import android.app.admin.DeviceAdminReceiver
import android.content.Context
import android.content.Intent
import android.os.Build

/** Cihaz yöneticisi kaydı. Android 8+ için profil ayarları [FinalizeActivity] içinde uygulanır. */
class KlonAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        // Android 8 öncesinde PROVISIONING_SUCCESSFUL yok; ayarlar burada uygulanır.
        // Kaçarsa klon profilindeki Klon uygulaması açılınca kendini onarır.
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) Klon.enforceProfile(context)
    }
}
