package com.tvstarter.klon

import android.app.admin.DevicePolicyManager
import android.content.Intent
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Bundle
import android.os.UserHandle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap

data class AppItem(val label: String, val pkg: String, val icon: Drawable)

class MainActivity : ComponentActivity() {
    private var tick by mutableIntStateOf(0)
    private lateinit var launcherApps: LauncherApps

    private val callback = object : LauncherApps.Callback() {
        override fun onPackageAdded(p: String, u: UserHandle) { tick++ }
        override fun onPackageRemoved(p: String, u: UserHandle) { tick++ }
        override fun onPackageChanged(p: String, u: UserHandle) { tick++ }
        override fun onPackagesAvailable(p: Array<out String>, u: UserHandle, r: Boolean) { tick++ }
        override fun onPackagesUnavailable(p: Array<out String>, u: UserHandle, r: Boolean) { tick++ }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        launcherApps = getSystemService(LauncherApps::class.java)
        launcherApps.registerCallback(callback)
        // Klon profilinde açıldıysa ayarları (tekrar) uygula; kurulum bildirimi kaçmış olsa bile onarır.
        if (Klon.isInsideProfile(this)) Klon.enforceProfile(this)
        setContent { MaterialTheme { Surface(Modifier.fillMaxSize()) { Root() } } }
    }

    override fun onResume() { super.onResume(); tick++ }

    override fun onDestroy() {
        launcherApps.unregisterCallback(callback)
        super.onDestroy()
    }

    @Composable
    private fun Root() {
        val t = tick // yeniden hesaplamayı tetikler
        var showLog by remember { mutableStateOf(false) }
        Column(Modifier.fillMaxSize().statusBarsPadding()) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = { showLog = true }) { Text("Hata kaydı") }
            }
            Box(Modifier.weight(1f)) {
                when {
                    Klon.isInsideProfile(this@MainActivity) -> InsideProfile()
                    else -> {
                        val work = remember(t) { Klon.workProfile(this@MainActivity) }
                        if (work == null) Setup() else Manager(work, t)
                    }
                }
            }
        }
        if (showLog) LogDialog { showLog = false }
    }

    // ---- Kurulum ekranı (klon alanı yok) ----
    @Composable
    private fun Setup() {
        var error by remember { mutableStateOf<String?>(null) }
        val launcher = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { tick++ }

        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("Klon", style = MaterialTheme.typography.headlineLarge)
            Spacer(Modifier.height(12.dp))
            Text(
                "Uygulamaları klonlamak için önce ayrı bir klon alanı kurulur " +
                    "(Android iş profili). Klonlanan uygulamalar kendi verisiyle, " +
                    "ana uygulamadan bağımsız çalışır; böylece aynı uygulamada ikinci bir hesap kullanabilirsin."
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = {
                val dpm = Klon.dpm(this@MainActivity)
                if (!dpm.isProvisioningAllowed(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE)) {
                    error = "Bu cihazda klon alanı kurulamıyor (iş profili zaten var veya cihaz izin vermiyor)."
                } else {
                    error = null
                    launcher.launch(
                        Intent(DevicePolicyManager.ACTION_PROVISION_MANAGED_PROFILE).putExtra(
                            DevicePolicyManager.EXTRA_PROVISIONING_DEVICE_ADMIN_COMPONENT_NAME,
                            Klon.admin(this@MainActivity)
                        ).putExtra(DevicePolicyManager.EXTRA_PROVISIONING_SKIP_ENCRYPTION, true)
                    )
                }
            }) { Text("Klon alanını kur") }
            error?.let {
                Spacer(Modifier.height(12.dp))
                Text(it, color = MaterialTheme.colorScheme.error)
            }
        }
    }

    // ---- Ana ekran (klon alanı var) ----
    @Composable
    private fun Manager(work: UserHandle, t: Int) {
        val ownPkg = packageName
        val cloned = remember(t) {
            launcherApps.getActivityList(null, work)
                .filter { it.applicationInfo.packageName != ownPkg }
                .map { AppItem(it.label.toString(), it.applicationInfo.packageName, it.getIcon(0)) }
                .sortedBy { it.label.lowercase() }
        }
        val clonedPkgs = cloned.map { it.pkg }.toSet()
        val available = remember(t) {
            launcherApps.getActivityList(null, android.os.Process.myUserHandle())
                .filter { it.applicationInfo.packageName != ownPkg }
                .map { AppItem(it.label.toString(), it.applicationInfo.packageName, it.getIcon(0)) }
                .distinctBy { it.pkg }
                .sortedBy { it.label.lowercase() }
        }
        var query by remember { mutableStateOf("") }
        val candidates = available.filter {
            it.pkg !in clonedPkgs && it.label.contains(query, ignoreCase = true)
        }

        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            if (!Klon.bridgeReady(this@MainActivity)) item {
                Card(Modifier.fillMaxWidth().padding(bottom = 12.dp)) {
                    Text(
                        "Klon alanı henüz hazır değil. Uygulama listende rozetli (iş çantalı) " +
                            "Klon simgesini bir kez aç, sonra buraya dön.",
                        Modifier.padding(12.dp)
                    )
                }
            }
            item { Text("Klonlananlar", style = MaterialTheme.typography.titleLarge) }
            if (cloned.isEmpty()) {
                item { Text("Henüz klon yok. Aşağıdan bir uygulama seç.", Modifier.padding(vertical = 8.dp)) }
            }
            items(cloned, key = { "c" + it.pkg }) { app ->
                AppRow(app, "Aç", { open(work, app.pkg) }) {
                    TextButton(onClick = { send(Klon.ACTION_REMOVE, app.pkg) }) { Text("Sil") }
                }
            }
            item {
                var pkgText by remember { mutableStateOf("") }
                Spacer(Modifier.height(16.dp))
                Text("Paket adıyla klonla", style = MaterialTheme.typography.titleLarge)
                Text(
                    "Ekranı olmayan sistem uygulamaları listede çıkmaz; paket adını yazarak klonla.",
                    style = MaterialTheme.typography.bodySmall
                )
                OutlinedTextField(
                    value = pkgText, onValueChange = { pkgText = it.trim() },
                    label = { Text("Paket adı") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(onClick = { pkgText = "symbol" }) { Text("symbol") }
                    TextButton(onClick = { pkgText = "zebra" }) { Text("zebra") }
                    TextButton(onClick = { pkgText = "scan" }) { Text("scan") }
                    Spacer(Modifier.weight(1f))
                    Button(onClick = {
                        if (pkgText.isNotBlank()) send(Klon.ACTION_CLONE, pkgText)
                    }) { Text("Klonla") }
                }
                // Yazdığın metni içeren, bu telefonda kurulu paketleri göster (dokununca kutuya yazılır)
                if (pkgText.length >= 3) {
                    val pm = packageManager
                    val matches = remember(pkgText) {
                        pm.getInstalledApplications(0)
                            .filter { it.packageName.contains(pkgText, ignoreCase = true) }
                            .sortedBy { it.packageName }
                            .take(25)
                    }
                    if (matches.isEmpty()) {
                        Text("Eşleşen paket yok.", style = MaterialTheme.typography.bodySmall)
                    }
                    matches.forEach { ai ->
                        TextButton(onClick = { pkgText = ai.packageName }) {
                            Text(
                                ai.packageName + "  (" + pm.getApplicationLabel(ai) + ")",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
            item {
                Spacer(Modifier.height(16.dp))
                Text("Klonlanabilir", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(
                    value = query, onValueChange = { query = it },
                    label = { Text("Ara") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
                )
            }
            items(candidates, key = { "a" + it.pkg }) { app ->
                AppRow(app, "Klonla", { send(Klon.ACTION_CLONE, app.pkg) })
            }
        }
    }

    @Composable
    private fun AppRow(
        app: AppItem, action: String, onClick: () -> Unit,
        extra: @Composable (() -> Unit)? = null
    ) {
        androidx.compose.foundation.layout.Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bmp = remember(app.pkg) { app.icon.toBitmap(96, 96).asImageBitmap() }
            Image(bmp, null, Modifier.size(40.dp))
            Spacer(Modifier.width(12.dp))
            Text(app.label, Modifier.weight(1f))
            extra?.invoke()
            Button(onClick = onClick) { Text(action) }
        }
    }

    private fun send(action: String, pkg: String) {
        try {
            CrashLog.log(this, "Gönderiliyor: $action $pkg")
            Klon.sendToProfile(this, action, pkg)
        } catch (e: Throwable) {
            CrashLog.log(this, "İstek gönderilemedi: $action $pkg", e)
            Toast.makeText(this, "Hata: ${e.javaClass.simpleName}. Hata kaydına bak.", Toast.LENGTH_LONG).show()
        }
    }

    private fun open(work: UserHandle, pkg: String) {
        try {
            val comp = launcherApps.getActivityList(pkg, work).first().componentName
            launcherApps.startMainActivity(comp, work, null, null)
        } catch (e: Throwable) {
            CrashLog.log(this, "Klon açılamadı: $pkg", e)
            Toast.makeText(this, "Hata: ${e.javaClass.simpleName}. Hata kaydına bak.", Toast.LENGTH_LONG).show()
        }
    }

    @Composable
    private fun LogDialog(onClose: () -> Unit) {
        var text by remember { mutableStateOf(CrashLog.read(this)) }
        AlertDialog(
            onDismissRequest = onClose,
            title = { Text("Hata kaydı") },
            text = {
                androidx.compose.foundation.rememberScrollState().let { sc ->
                    Column(Modifier.heightIn(max = 360.dp).verticalScroll(sc)) {
                        Text(text.ifBlank { "Kayıt yok." }, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                Row {
                    TextButton(onClick = {
                        val cm = getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Klon hata kaydı", text))
                        Toast.makeText(this@MainActivity, "Kopyalandı", Toast.LENGTH_SHORT).show()
                    }) { Text("Kopyala") }
                    TextButton(onClick = {
                        startActivity(Intent.createChooser(
                            Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text),
                            "Hata kaydını paylaş"))
                    }) { Text("Paylaş") }
                    TextButton(onClick = { CrashLog.clear(this@MainActivity); text = "" }) { Text("Temizle") }
                }
            },
            dismissButton = { TextButton(onClick = onClose) { Text("Kapat") } }
        )
    }

    // ---- Klon profilinin içindeki kopya ----
    @Composable
    private fun InsideProfile() {
        var confirm by remember { mutableStateOf(false) }
        Column(
            Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text("Klon alanı hazır", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(12.dp))
            Text("Uygulamaları klonlamak için ana profildeki Klon uygulamasını aç.")
            Spacer(Modifier.height(24.dp))
            OutlinedButton(onClick = { confirm = true }) { Text("Klon alanını ve tüm klonları sil") }
        }
        if (confirm) AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Emin misin?") },
            text = { Text("Klon alanı ve içindeki tüm uygulama verileri silinecek.") },
            confirmButton = {
                TextButton(onClick = {
                    try {
                        Klon.dpm(this).wipeData(0)
                    } catch (e: Throwable) {
                        CrashLog.log(this, "Klon alanı silinemedi", e)
                        confirm = false
                        Toast.makeText(
                            this,
                            "Silinemedi. Ayarlar > Hesaplar > İş profilini kaldır yolunu kullan.",
                            Toast.LENGTH_LONG
                        ).show()
                    }
                }) { Text("Sil") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Vazgeç") } }
        )
    }
}
