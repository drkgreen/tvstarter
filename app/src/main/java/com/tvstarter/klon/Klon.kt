package com.tvstarter.klon

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.UserHandle
import android.os.UserManager
import android.provider.Settings

object Klon {
    const val ACTION_CLONE = "com.tvstarter.klon.CLONE"
    const val ACTION_REMOVE = "com.tvstarter.klon.REMOVE"

    fun admin(ctx: Context) = ComponentName(ctx, KlonAdminReceiver::class.java)

    fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)

    /** Bu kopya klon profilinin içinde mi çalışıyor? */
    fun isInsideProfile(ctx: Context) = dpm(ctx).isProfileOwnerApp(ctx.packageName)

    /**
     * Ana profilden bakınca klon profili: içinde bu uygulamanın da kurulu olduğu ikinci profil.
     * (Samsung Güvenli Klasör gibi başka profilleri eler.)
     */
    fun workProfile(ctx: Context): UserHandle? {
        val la = ctx.getSystemService(LauncherApps::class.java)
        // getProfiles() Android 8+; UserManager.getUserProfiles() Android 5+ (7.x'te de çalışır)
        val profiles = ctx.getSystemService(UserManager::class.java).userProfiles
        return profiles.firstOrNull {
            it != Process.myUserHandle() && la.getActivityList(ctx.packageName, it).isNotEmpty()
        }
    }

    fun requestIntent(action: String, pkg: String) =
        Intent(action, Uri.parse("package:$pkg"))

    /** Klon profiline giden istek çözümlenebiliyor mu? (kurulum tamamlandı mı) */
    fun bridgeReady(ctx: Context): Boolean = bridgeComponent(ctx, ACTION_CLONE) != null

    private fun bridgeComponent(ctx: Context, action: String): ComponentName? =
        ctx.packageManager.queryIntentActivities(requestIntent(action, "x"), 0)
            .firstOrNull { it.activityInfo.packageName != ctx.packageName }
            ?.let { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }

    /** İsteği klon profiline gönderir (Shelter'daki gibi çözümlenen geçidi açıkça hedefler). */
    fun sendToProfile(ctx: Context, action: String, pkg: String) {
        val intent = requestIntent(action, pkg)
        val comp = bridgeComponent(ctx, action)
        CrashLog.log(ctx, "Geçit: ${comp?.flattenToShortString() ?: "bulunamadı"} ($action $pkg)")
        if (comp != null) intent.component = comp
        if (action == ACTION_CLONE) {
            // Klon profili APK'yı bu yollardan okuyup kendine kurar.
            val ai = ctx.packageManager.getApplicationInfo(pkg, 0)
            intent.putExtra("system", ai.flags and ApplicationInfo.FLAG_SYSTEM != 0)
            intent.putExtra("apk", ai.sourceDir)
            intent.putExtra("splits", ai.splitSourceDirs ?: emptyArray())
        }
        ctx.startActivity(intent)
    }

    /**
     * Klon profilinde çalışır (profil sahibi iken): profiller arası izinleri açar ve alıcı ekranı etkinleştirir.
     * Birden çok kez çağrılması güvenlidir.
     */
    fun enforceProfile(ctx: Context) {
        val dpm = dpm(ctx)
        val admin = admin(ctx)
        if (!dpm.isProfileOwnerApp(ctx.packageName)) return
        try {
            dpm.clearCrossProfileIntentFilters(admin)
            val filter = IntentFilter(ACTION_CLONE).apply {
                addAction(ACTION_REMOVE)
                addCategory(Intent.CATEGORY_DEFAULT)
                addDataScheme("package")
            }
            // Ana profilden gelen istekleri klon profili karşılar (Shelter'daki komut filtreleriyle aynı yön).
            dpm.addCrossProfileIntentFilter(admin, filter, DevicePolicyManager.FLAG_MANAGED_CAN_ACCESS_PARENT)
            ctx.packageManager.setComponentEnabledSetting(
                ComponentName(ctx, CloneRequestActivity::class.java),
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            val um = ctx.getSystemService(UserManager::class.java)
            for (r in listOf(
                UserManager.DISALLOW_INSTALL_APPS,
                UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES,
                UserManager.DISALLOW_UNINSTALL_APPS
            )) {
                try {
                    dpm.clearUserRestriction(admin, r)
                } catch (e: Throwable) {
                    CrashLog.log(ctx, "Kısıt kaldırılamadı: $r", e)
                }
            }
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Android 8 öncesi: "bilinmeyen kaynaklar" kullanıcı başına bir ayar (Shelter'daki gibi).
                try {
                    @Suppress("DEPRECATION")
                    dpm.setSecureSetting(admin, Settings.Secure.INSTALL_NON_MARKET_APPS, "1")
                } catch (e: Throwable) {
                    CrashLog.log(ctx, "Bilinmeyen kaynaklar ayarı açılamadı", e)
                }
            }
            CrashLog.log(
                ctx,
                "Kısıt durumu: bilinmeyenKaynak=${um.hasUserRestriction(UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)}, " +
                    "kurulum=${um.hasUserRestriction(UserManager.DISALLOW_INSTALL_APPS)}, " +
                    "kaldırma=${um.hasUserRestriction(UserManager.DISALLOW_UNINSTALL_APPS)}"
            )
            dpm.setProfileName(admin, "Klon")
            dpm.setProfileEnabled(admin)
            CrashLog.log(ctx, "Profil ayarları uygulandı")
        } catch (e: Throwable) {
            CrashLog.log(ctx, "Profil ayarları uygulanamadı", e)
        }
    }
}
