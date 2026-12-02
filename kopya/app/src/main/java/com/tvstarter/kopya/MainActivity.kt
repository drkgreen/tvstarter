package com.tvstarter.kopya

import android.app.PendingIntent
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageInstaller
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import java.io.File

class AppEntry(val label: String, val pkg: String, val icon: Drawable, val sourceDir: String, val hasSplits: Boolean)

class MainActivity : ComponentActivity() {
    companion object {
        const val ACTION_INSTALL_RESULT = "com.tvstarter.kopya.INSTALL_RESULT"
    }

    private var busy by mutableStateOf(false)
    private var message by mutableStateOf<String?>(null)
    private var details by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Root() } } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == ACTION_INSTALL_RESULT) onInstallResult(intent)
    }

    private fun onInstallResult(i: Intent) {
        val status = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val msg = i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = i.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
                if (confirm != null) startActivity(confirm)
            }
            PackageInstaller.STATUS_SUCCESS -> {
                busy = false
                message = "Kopya kuruldu. Uygulama listende yeni simge var."
            }
            else -> {
                busy = false
                message = "Kurulum başarısız: ${msg ?: status}\n" +
                    "Bilinmeyen kaynaklardan kurulum kapalıysa Ayarlar > Güvenlik'ten aç."
            }
        }
    }

    private fun loadApps(): List<AppEntry> {
        val pm = packageManager
        return pm.getInstalledApplications(0)
            .filter { it.packageName != packageName && pm.getLaunchIntentForPackage(it.packageName) != null }
            .map {
                AppEntry(
                    pm.getApplicationLabel(it).toString(), it.packageName, pm.getApplicationIcon(it),
                    it.sourceDir, (it.splitSourceDirs?.isNotEmpty() == true)
                )
            }
            .sortedBy { it.label.lowercase() }
    }

    @Composable
    private fun Root() {
        val apps = remember { loadApps() }
        var query by remember { mutableStateOf("") }
        var selected by remember { mutableStateOf<AppEntry?>(null) }
        val shown = apps.filter {
            it.label.contains(query, ignoreCase = true) || it.pkg.contains(query, ignoreCase = true)
        }

        Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp)) {
            Text("Kopya", style = MaterialTheme.typography.headlineMedium, modifier = Modifier.padding(top = 12.dp))
            Text(
                "Kurulu bir uygulamadan; paket adı, intent action'ı ve imzası farklı gerçek bir kopya üretir.",
                style = MaterialTheme.typography.bodySmall
            )
            message?.let {
                Card(Modifier.fillMaxWidth().padding(vertical = 8.dp)) {
                    Column(Modifier.padding(12.dp)) {
                        Text(it)
                        details?.let { d ->
                            Spacer(Modifier.height(8.dp))
                            Text(d, style = MaterialTheme.typography.bodySmall)
                            TextButton(onClick = {
                                val cm = getSystemService(ClipboardManager::class.java)
                                cm.setPrimaryClip(ClipData.newPlainText("Kopya", d))
                                Toast.makeText(this@MainActivity, "Kopyalandı", Toast.LENGTH_SHORT).show()
                            }) { Text("Kopyala") }
                        }
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(vertical = 4.dp))
            OutlinedTextField(
                value = query, onValueChange = { query = it },
                label = { Text("Ara") }, singleLine = true,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            )
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.pkg }) { app ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        val bmp = remember(app.pkg) { app.icon.toBitmap(96, 96).asImageBitmap() }
                        Image(bmp, null, Modifier.size(40.dp))
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(app.label)
                            Text(app.pkg, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(enabled = !busy, onClick = { selected = app }) { Text("Kopyala") }
                    }
                }
            }
        }
        selected?.let { app -> CloneDialog(app) { selected = null } }
    }

    @Composable
    private fun CloneDialog(app: AppEntry, onClose: () -> Unit) {
        var info by remember { mutableStateOf<ManifestInfo?>(null) }
        var error by remember { mutableStateOf<String?>(null) }
        LaunchedEffect(app.pkg) {
            Thread {
                try {
                    info = Repackager.inspect(File(app.sourceDir))
                } catch (e: Throwable) {
                    error = "Manifest okunamadı: $e"
                }
            }.start()
        }

        var newPkg by remember { mutableStateOf(app.pkg + ".klon") }
        var newLabel by remember { mutableStateOf(app.label + " 2") }
        var suffix by remember { mutableStateOf(".klon") }
        val checked = remember { mutableStateMapOf<String, Boolean>() }
        LaunchedEffect(info) { info?.customActions?.forEach { checked.putIfAbsent(it, true) } }

        val pkgOk = Regex("^[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+$").matches(newPkg) && newPkg != app.pkg

        AlertDialog(
            onDismissRequest = onClose,
            title = { Text(app.label) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    if (app.hasSplits) {
                        Text(
                            "Bu uygulama bölünmüş APK'lardan oluşuyor; desteklenmiyor.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (info == null && error == null) Text("Okunuyor…")
                    info?.let { inf ->
                        Text("Özgün paket: ${inf.packageName}", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(
                            value = newPkg, onValueChange = { newPkg = it.trim() },
                            label = { Text("Yeni paket adı") }, singleLine = true,
                            isError = !pkgOk, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                        OutlinedTextField(
                            value = newLabel, onValueChange = { newLabel = it },
                            label = { Text("Yeni ad") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                        )
                        if (inf.customActions.isNotEmpty()) {
                            Spacer(Modifier.height(12.dp))
                            Text("Intent action'ları (DataWedge bunları kullanır)", style = MaterialTheme.typography.titleSmall)
                            OutlinedTextField(
                                value = suffix, onValueChange = { suffix = it.trim() },
                                label = { Text("Action eki") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(top = 4.dp)
                            )
                            inf.customActions.forEach { a ->
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = checked[a] == true,
                                        onCheckedChange = { checked[a] = it }
                                    )
                                    Column {
                                        Text(a, style = MaterialTheme.typography.bodySmall)
                                        if (checked[a] == true) Text("→ $a$suffix", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                        if (inf.hasSharedUserId) {
                            Text("Uyarı: sharedUserId kullanıyor, kopya uyumsuz olabilir.", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = info != null && pkgOk && !app.hasSplits, onClick = {
                    val actionMap = (info?.customActions ?: emptyList())
                        .filter { checked[it] == true && suffix.isNotEmpty() }
                        .associateWith { it + suffix }
                    onClose()
                    build(app, RepackOptions(newPkg, newLabel.ifBlank { null }, actionMap))
                }) { Text("Oluştur ve kur") }
            },
            dismissButton = { TextButton(onClick = onClose) { Text("Vazgeç") } }
        )
    }

    private fun build(app: AppEntry, opts: RepackOptions) {
        busy = true
        message = "Kopya hazırlanıyor…"
        details = null
        Thread {
            try {
                val key = SigningKey.fromDer(
                    assets.open("sign.pk8").use { it.readBytes() },
                    assets.open("sign.x509.der").use { it.readBytes() }
                )
                val out = File(cacheDir, "kopya.apk")
                val res = Repackager.repackage(File(app.sourceDir), out, opts, key, cacheDir)
                val info = buildString {
                    append("Yeni paket: ${opts.newPackage}\n")
                    opts.actionMap.forEach { (o, n) -> append("Action: $o → $n\n") }
                    res.warnings.forEach { append("Uyarı: $it\n") }
                }
                runOnUiThread { details = info }
                install(out)
            } catch (e: Throwable) {
                runOnUiThread {
                    busy = false
                    message = "Kopya oluşturulamadı: $e"
                }
            }
        }.start()
    }

    private fun install(apk: File) {
        val pi = packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
        val id = pi.createSession(params)
        pi.openSession(id).use { session ->
            apk.inputStream().use { input ->
                session.openWrite("kopya.apk", 0, apk.length()).use { out ->
                    input.copyTo(out)
                    session.fsync(out)
                }
            }
            val cb = PendingIntent.getActivity(
                this, id,
                Intent(this, MainActivity::class.java).setAction(ACTION_INSTALL_RESULT),
                PendingIntent.FLAG_MUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            session.commit(cb.intentSender)
        }
        runOnUiThread { message = "Kurulum onayı bekleniyor…" }
    }
}
