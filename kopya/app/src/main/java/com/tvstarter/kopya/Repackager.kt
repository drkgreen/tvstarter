package com.tvstarter.kopya

import com.android.apksig.ApkSigner
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import java.security.KeyFactory
import java.security.PrivateKey
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.security.spec.PKCS8EncodedKeySpec
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

/** Manifest'ten okunan bilgiler (arayüzde göstermek için). */
class ManifestInfo(val packageName: String, val customActions: List<String>, val hasSharedUserId: Boolean)

/** Kopya üretim seçenekleri. */
class RepackOptions(
    val newPackage: String,
    val newLabel: String?,
    /** eski action → yeni action */
    val actionMap: Map<String, String>,
)

class PatchResult(val manifest: ByteArray, val oldPackage: String, val warnings: List<String>)

class SigningKey(val privateKey: PrivateKey, val certificate: X509Certificate) {
    companion object {
        fun fromDer(pkcs8: ByteArray, x509: ByteArray): SigningKey {
            val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(pkcs8))
            val cert = CertificateFactory.getInstance("X.509")
                .generateCertificate(ByteArrayInputStream(x509)) as X509Certificate
            return SigningKey(key, cert)
        }
    }
}

object Repackager {
    private val permissionElements = setOf("permission", "permission-tree", "permission-group")
    private val usesPermissionElements = setOf("uses-permission", "uses-permission-sdk-23", "uses-permission-sdk-m")
    private val componentElements = setOf("application", "activity", "activity-alias", "service", "receiver", "provider")
    private val classAttributes = setOf("name", "targetActivity", "parentActivityName", "backupAgent", "manageSpaceActivity")
    private val systemActionPrefixes = listOf("android.", "com.android.", "com.google.", "androidx.")

    fun readManifest(apk: File): ByteArray =
        ZipFile(apk).use { zf ->
            val e = zf.getEntry("AndroidManifest.xml") ?: error("AndroidManifest.xml yok")
            zf.getInputStream(e).use { it.readBytes() }
        }

    fun inspect(apk: File): ManifestInfo {
        val attrs = AxmlEditor(readManifest(apk)).attributes()
        val pkg = attrs.firstOrNull { it.element == "manifest" && it.name == "package" }?.value
            ?: error("Paket adı okunamadı")
        val actions = attrs.filter { it.element == "action" && it.name == "name" }
            .mapNotNull { it.value }
            .filter { a -> systemActionPrefixes.none { a.startsWith(it) } }
            .distinct()
        val shared = attrs.any { it.element == "manifest" && it.name == "sharedUserId" }
        return ManifestInfo(pkg, actions, shared)
    }

    fun patchManifest(manifest: ByteArray, opts: RepackOptions): PatchResult {
        val ed = AxmlEditor(manifest)
        val attrs = ed.attributes()
        val oldPkg = attrs.firstOrNull { it.element == "manifest" && it.name == "package" }?.value
            ?: error("Paket adı okunamadı")
        val newPkg = opts.newPackage
        val tag = "k" + Integer.toHexString(newPkg.hashCode() and 0xFFFF)
        val warnings = ArrayList<String>()

        val definedPermissions = attrs
            .filter { it.element in permissionElements && it.name == "name" }
            .mapNotNull { it.value }.toSet()

        fun renamePermission(v: String): String =
            if (v.startsWith("$oldPkg.")) newPkg + v.substring(oldPkg.length) else "$v.$tag"

        fun replacePrefix(v: String): String = if (v.contains(oldPkg)) v.replace(oldPkg, newPkg) else v

        for (a in attrs) {
            val v = a.value
            when {
                a.element == "manifest" && a.name == "package" -> ed.setString(a, newPkg)
                a.element == "manifest" && a.name == "sharedUserId" ->
                    warnings.add("Uygulama sharedUserId kullanıyor; kopya orijinalle uyumsuz olabilir.")

                a.element == "provider" && a.name == "authorities" && v != null ->
                    ed.setString(a, v.split(";").joinToString(";") { au ->
                        if (au.contains(oldPkg)) au.replace(oldPkg, newPkg) else "$au.$tag"
                    })

                a.element in permissionElements && a.name == "name" && v != null ->
                    ed.setString(a, renamePermission(v))

                a.element in usesPermissionElements && a.name == "name" && v != null && v in definedPermissions ->
                    ed.setString(a, renamePermission(v))

                a.name == "permission" && v != null && v in definedPermissions ->
                    ed.setString(a, renamePermission(v))

                a.element == "action" && a.name == "name" && v != null && opts.actionMap.containsKey(v) ->
                    ed.setString(a, opts.actionMap.getValue(v))

                a.name == "targetPackage" && v == oldPkg -> ed.setString(a, newPkg)

                (a.name == "process" || a.name == "taskAffinity") && v != null && v.contains(oldPkg) ->
                    ed.setString(a, replacePrefix(v))

                a.element in componentElements && a.name in classAttributes && v != null && !v.contains(":") -> {
                    // Göreli sınıf adlarını (".Foo" ya da "Foo") özgün paket adıyla mutlak yap.
                    // Sınıflar APK içinde özgün adlarıyla kalır; yeni paket adı yalnızca kimliktir.
                    if (v.startsWith(".")) ed.setString(a, oldPkg + v)
                    else if (!v.contains(".") && a.name != "authorities") ed.setString(a, "$oldPkg.$v")
                }

                a.element == "application" && a.name == "extractNativeLibs" -> ed.setBoolean(a, true)

                (a.element == "application" || a.element == "activity" || a.element == "activity-alias") &&
                    a.name == "label" && opts.newLabel != null -> ed.setString(a, opts.newLabel)
            }
        }
        return PatchResult(ed.toByteArray(), oldPkg, warnings)
    }

    /**
     * [src] APK'sını [opts]'e göre değiştirip [key] ile imzalayarak [dst]'ye yazar.
     * Bölünmüş (split) APK'lar desteklenmez; yalnızca tek APK'lı uygulamalar.
     */
    fun repackage(src: File, dst: File, opts: RepackOptions, key: SigningKey, workDir: File): PatchResult {
        val patched = patchManifest(readManifest(src), opts)
        val unsigned = File(workDir, "unsigned-" + System.nanoTime() + ".apk")
        try {
            writeZip(src, unsigned, patched.manifest)
            val signer = ApkSigner.SignerConfig.Builder("kopya", key.privateKey, listOf(key.certificate)).build()
            ApkSigner.Builder(listOf(signer))
                .setInputApk(unsigned)
                .setOutputApk(dst)
                .setMinSdkVersion(21)
                .setV1SigningEnabled(true)
                .setV2SigningEnabled(true)
                .setV3SigningEnabled(false)
                .build()
                .sign()
        } finally {
            unsigned.delete()
        }
        return patched
    }

    private class Counting(out: OutputStream) : FilterOutputStream(out) {
        var count = 0L
        override fun write(b: Int) { out.write(b); count++ }
        override fun write(b: ByteArray, off: Int, len: Int) { out.write(b, off, len); count += len }
    }

    /** Özgün APK'nın girdilerini kopyalar; eski imzayı atar, manifesti değiştirir, depolananları hizalar. */
    private fun writeZip(src: File, dst: File, manifest: ByteArray) {
        ZipFile(src).use { zf ->
            val counting = Counting(BufferedOutputStream(FileOutputStream(dst)))
            ZipOutputStream(counting).use { zos ->
                for (e in zf.entries()) {
                    val n = e.name
                    if (n.startsWith("META-INF/") &&
                        (n == "META-INF/MANIFEST.MF" || n.endsWith(".SF") || n.endsWith(".RSA") ||
                            n.endsWith(".DSA") || n.endsWith(".EC"))
                    ) continue

                    val ne = ZipEntry(n)
                    val bytes: ByteArray?
                    if (n == "AndroidManifest.xml") {
                        bytes = manifest
                        ne.method = ZipEntry.DEFLATED
                    } else if (e.method == ZipEntry.STORED) {
                        bytes = null
                        ne.method = ZipEntry.STORED
                        ne.size = e.size
                        ne.compressedSize = e.size
                        ne.crc = e.crc
                        val align = if (n.endsWith(".so")) 4096 else 4
                        val nameLen = n.toByteArray(Charsets.UTF_8).size
                        val pad = ((align - ((counting.count + 30 + nameLen) % align)) % align).toInt()
                        if (pad > 0) {
                            val extra = ByteArray(pad)
                            if (pad >= 4) {
                                extra[0] = 0x35; extra[1] = 0xD9.toByte() // zipalign dolgu alanı
                                extra[2] = ((pad - 4) and 0xFF).toByte(); extra[3] = (((pad - 4) shr 8) and 0xFF).toByte()
                            }
                            ne.extra = extra
                        }
                    } else {
                        bytes = null
                        ne.method = ZipEntry.DEFLATED
                    }
                    if (e.time != -1L) ne.time = e.time
                    zos.putNextEntry(ne)
                    if (bytes != null) zos.write(bytes)
                    else zf.getInputStream(e).use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }
    }
}
