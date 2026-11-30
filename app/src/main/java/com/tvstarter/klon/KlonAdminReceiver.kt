package com.tvstarter.klon

import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager

class KlonAdminReceiver : DeviceAdminReceiver() {
    override fun onProfileProvisioningComplete(context: Context, intent: Intent) {
        val dpm = Klon.dpm(context)
        val admin = Klon.admin(context)

        dpm.setProfileName(admin, "Klon")

        // Ana profilden gelen klonla/sil isteklerinin bu profile ulaşmasına izin ver.
        val filter = IntentFilter(Klon.ACTION_CLONE).apply {
            addAction(Klon.ACTION_REMOVE)
            addCategory(Intent.CATEGORY_DEFAULT)
            addDataScheme("package")
        }
        dpm.addCrossProfileIntentFilter(admin, filter, DevicePolicyManager.FLAG_PARENT_CAN_ACCESS_MANAGED)

        context.packageManager.setComponentEnabledSetting(
            ComponentName(context, CloneRequestActivity::class.java),
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
            PackageManager.DONT_KILL_APP
        )

        dpm.setProfileEnabled(admin)
    }
}
