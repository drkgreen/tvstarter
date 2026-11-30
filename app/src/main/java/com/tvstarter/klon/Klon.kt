package com.tvstarter.klon

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.LauncherApps
import android.os.Process
import android.os.UserHandle

object Klon {
    const val ACTION_CLONE = "com.tvstarter.klon.CLONE"
    const val ACTION_REMOVE = "com.tvstarter.klon.REMOVE"

    fun admin(ctx: Context) = ComponentName(ctx, KlonAdminReceiver::class.java)

    fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    /** Bu kopya klon profilinin içinde mi çalışıyor? */
    fun isInsideProfile(ctx: Context) = dpm(ctx).isProfileOwnerApp(ctx.packageName)

    /** Ana profilden bakınca klon profilinin kullanıcı kimliği (yoksa null). */
    fun workProfile(ctx: Context): UserHandle? =
        ctx.getSystemService(LauncherApps::class.java).profiles
            .firstOrNull { it != Process.myUserHandle() }
}
