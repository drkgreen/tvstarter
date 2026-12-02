package com.tvstarter.kopya

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

/** Gerçek bir APK'yı yeniden paketleyip Android SDK araçlarıyla (aapt2, apksigner, zipalign) doğrular. */
class RepackagerTest {
    private val sdk = File(System.getenv("ANDROID_HOME") ?: "/opt/android-sdk")
    private val bt = File(sdk, "build-tools/34.0.0")
    private val sample = File(System.getenv("KOPYA_TEST_APK") ?: "/home/user/tvstarter/app/build/outputs/apk/debug/app-debug.apk")

    private fun run(vararg cmd: String): String {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        return out
    }

    @Test
    fun repackageProducesValidSignedApk() {
        assumeTrue(sample.exists() && bt.exists())
        val key = SigningKey.fromDer(
            File("src/main/assets/sign.pk8").readBytes(),
            File("src/main/assets/sign.x509.der").readBytes()
        )
        val info = Repackager.inspect(sample)
        assertEquals("com.tvstarter.klon", info.packageName)
        assertTrue(info.customActions.contains("com.tvstarter.klon.CLONE"))

        val work = createTempDir("kopya-test")
        val out = File(work, "out.apk")
        val opts = RepackOptions(
            newPackage = "com.tvstarter.klonx",
            newLabel = "Klon Iki",
            actionMap = mapOf("com.tvstarter.klon.CLONE" to "com.tvstarter.klon.CLONE.k2"),
        )
        val res = Repackager.repackage(sample, out, opts, key, work)
        assertEquals("com.tvstarter.klon", res.oldPackage)

        val badging = run(File(bt, "aapt2").path, "dump", "badging", out.path)
        println(badging.lines().take(6).joinToString("\n"))
        assertTrue(badging, badging.contains("package: name='com.tvstarter.klonx'"))
        assertTrue(badging, badging.contains("application-label:'Klon Iki'"))

        val tree = run(File(bt, "aapt2").path, "dump", "xmltree", "--file", "AndroidManifest.xml", out.path)
        assertTrue(tree, tree.contains("com.tvstarter.klon.CLONE.k2"))
        assertTrue(tree, tree.contains("com.tvstarter.klon.REMOVE"))   // seçilmeyen action değişmez
        assertTrue(tree, tree.contains("com.tvstarter.klon.KlonAdminReceiver"))

        val verify = run(File(bt, "apksigner").path, "verify", "--verbose", "--min-sdk-version", "21", out.path)
        println(verify)
        assertTrue(verify, verify.contains("Verifies"))
        assertTrue(verify, verify.contains("v1 scheme (JAR signing): true"))
        assertTrue(verify, verify.contains("v2 scheme (APK Signature Scheme v2): true"))

        val zipalign = run(File(bt, "zipalign").path, "-c", "-v", "4", out.path)
        println(zipalign)
        assertTrue(zipalign, zipalign.contains("Verification succesful") || zipalign.contains("Verification successful"))
    }

    /** Sağlayıcı/izin içeren daha karmaşık bir APK (BlackBox) ile genel doğrulama. */
    @Test
    fun repackageComplexApk() {
        val big = File("/home/user/tvstarter/apk/Sanal-Klon-4.0.1.apk")
        assumeTrue(big.exists() && bt.exists())
        val key = SigningKey.fromDer(
            File("src/main/assets/sign.pk8").readBytes(),
            File("src/main/assets/sign.x509.der").readBytes()
        )
        val info = Repackager.inspect(big)
        println("paket=" + info.packageName + " actionlar=" + info.customActions)
        val work = createTempDir("kopya-test2")
        val out = File(work, "out.apk")
        val newPkg = info.packageName + ".k2"
        val res = Repackager.repackage(big, out, RepackOptions(newPkg, "Kopya Test", emptyMap()), key, work)
        println("uyarilar=" + res.warnings)

        val badging = run(File(bt, "aapt2").path, "dump", "badging", out.path)
        assertTrue(badging, badging.contains("package: name='$newPkg'"))
        val tree = run(File(bt, "aapt2").path, "dump", "xmltree", "--file", "AndroidManifest.xml", out.path)
        println(tree.lines().filter { it.contains("authorities") || it.contains("permission") }.take(12).joinToString("\n"))
        val verify = run(File(bt, "apksigner").path, "verify", "--verbose", "--min-sdk-version", "21", out.path)
        assertTrue(verify, verify.contains("v1 scheme (JAR signing): true"))
        assertTrue(verify, verify.contains("v2 scheme (APK Signature Scheme v2): true"))
        val za = run(File(bt, "zipalign").path, "-c", "-v", "4", out.path)
        assertTrue(za, za.contains("Verification succesful") || za.contains("Verification successful"))
    }
}
