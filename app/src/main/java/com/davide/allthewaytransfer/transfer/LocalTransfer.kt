package com.davide.allthewaytransfer.transfer

import android.app.PendingIntent
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import kotlinx.coroutines.flow.MutableStateFlow
import com.davide.allthewaytransfer.shizuku.ShizukuManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.sync.withLock
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.util.UUID
import kotlin.concurrent.thread

data class SharedFile(val uri: Uri, val name: String, val size: Long)

/**
 * Trasferimento locale telefono-telefono sulla stessa rete Wi-Fi (casa/negozio/hotspot).
 * Il ricevente avvia un piccolo server HTTP con token; l'altro telefono inquadra il QR
 * e carica/scarica dal browser, senza app aggiuntive e senza pubblicità.
 */
object LocalTransfer {
    val running = MutableStateFlow(false)
    val url = MutableStateFlow<String?>(null)
    val log = MutableStateFlow<List<String>>(emptyList())
    val progress = MutableStateFlow(0f)
    val progressLabel = MutableStateFlow<String?>(null)

    /** Modalità di collegamento corrente, mostrata in modo ordinato in un unico stato. */
    enum class LinkMode(val label: String) {
        NONE("Nessun collegamento"),
        SAME_WIFI("Stessa rete Wi-Fi locale"),
        DIRECT("Collegamento diretto Wi-Fi Direct"),
        HOTSPOT("Hotspot temporaneo"),
    }
    val linkStatus = MutableStateFlow<String?>(null)
    @Volatile private var currentLinkMode: LinkMode = LinkMode.NONE

    /** Aggiorna lo stato del collegamento; registra nel log solo i cambi di modalità,
     *  così i messaggi restano in ordine senza ripetizioni. */
    @Synchronized
    fun updateLinkMode(mode: LinkMode, detail: String = "") {
        val previous = currentLinkMode
        currentLinkMode = mode
        linkStatus.value = "Modalità collegamento: ${mode.label}" +
            if (detail.isBlank()) "" else " · $detail"
        if (mode != previous) {
            addLog(if (previous == LinkMode.NONE) "Modalità collegamento: ${mode.label}"
                else "Passaggio modalità: ${previous.label} → ${mode.label}")
            com.davide.allthewaytransfer.AppLog.info("Trasferimento", linkStatus.value.orEmpty())
        }
    }
    private var totalBytes = 0L
    private var sentBytes = 0L
    private var transferStart = 0L
    private var server: ServerSocket? = null
    private var fastServer: ServerSocket? = null
    private var downloadJob: kotlinx.coroutines.Job? = null
    @Volatile private var lastSenderUrl: String? = null
    @Volatile private var lastUseWifiDirect: Boolean = true
    /** Generazione della sessione corrente: TransferService la usa in onDestroy per
     *  chiudere gruppo/hotspot solo se nel frattempo non è partita una nuova sessione. */
    @Volatile var sessionGeneration: Int = 0
        private set
    /** True finché una sessione è aperta, anche in attesa (es. collegato all'hotspot
     *  in attesa del QR 2). Cambiare schermata interna non la chiude. */
    @Volatile var sessionOpen: Boolean = false
        private set
    private val fastQueue = java.util.concurrent.ConcurrentLinkedQueue<SharedFile>()
    @Volatile private var fastTotalFiles = 0
    /** File già ricevuti e verificati sul canale veloce ("nome|dimensione"): la ripresa
     *  sul canale compatibile li salta e ripete solo quelli mancanti o interrotti. */
    @Volatile private var fastCompleted: Set<String> = emptySet()
    @Volatile private var fastStreamFailures = 0
    private const val MAX_FILE_ATTEMPTS = 6
    @Volatile private var active = false
    private var token = ""
    @Volatile private var httpPort = 0
    @Volatile private var tcpPort = 0
    private var shared: List<SharedFile> = emptyList()
    private lateinit var appCtx: Context

    fun autoInstallEnabled(ctx: Context) =
        ctx.getSharedPreferences("transfer", Context.MODE_PRIVATE).getBoolean("auto_install_apk", true)
    fun setAutoInstallEnabled(ctx: Context, enabled: Boolean) =
        ctx.getSharedPreferences("transfer", Context.MODE_PRIVATE).edit().putBoolean("auto_install_apk", enabled).apply()

    /** Checklist installazioni automatiche: una riga per APK/gruppo split ricevuto, con esito.
     *  [key] identifica la riga (per i gruppi split è il package, così il nome
     *  visualizzato può passare da package a nome app quando arriva il manifest).
     *  [actionLabel]/[actionPackage]: pulsante di installazione manuale del gruppo
     *  split senza Shizuku (PackageInstaller con conferma utente). */
    enum class InstallStatus { WAITING, INSTALLING, DONE, FAILED, SKIPPED }
    data class InstallCheck(
        val name: String, val status: InstallStatus, val detail: String,
        val key: String = name,
        val actionLabel: String? = null, val actionPackage: String? = null,
    )
    val installChecks = MutableStateFlow<List<InstallCheck>>(emptyList())
    val installDialogVisible = MutableStateFlow(false)
    /** Rapporto finale ricezione: fatto/non fatto/saltato con motivo. */
    val receivedReport = MutableStateFlow<List<String>>(emptyList())
    /** Esito collocazione WhatsApp sul ricevente (null = nessun file WhatsApp). */
    val whatsappResult = MutableStateFlow<String?>(null)
    @Synchronized private fun addReport(line: String) {
        if (line !in receivedReport.value) receivedReport.value = receivedReport.value + line
    }
    private val installMutex = kotlinx.coroutines.sync.Mutex()

    fun showInstallDialog() { if (installChecks.value.isNotEmpty()) installDialogVisible.value = true }
    fun dismissInstallDialog() { installDialogVisible.value = false }
    fun clearInstallChecks() { installChecks.value = emptyList(); installDialogVisible.value = false }

    @Synchronized
    private fun updateInstallCheck(
        name: String, status: InstallStatus, detail: String,
        key: String = name, actionLabel: String? = null, actionPackage: String? = null,
    ) {
        val entry = InstallCheck(name, status, detail, key, actionLabel, actionPackage)
        val current = installChecks.value
        installChecks.value = if (current.any { it.key == key })
            current.map { if (it.key == key) entry else it }
        else current + entry
        installDialogVisible.value = true
    }

    // ------------------------------------------------------------------
    // App split APK: gruppo completo Applicazioni/<package>/base.apk +
    // split_*.apk + manifest.json, installato in un'unica sessione senza
    // Play Store. Con Shizuku pronto: pm install-create/write/commit.
    // Senza Shizuku: pulsante nella checklist, PackageInstaller Session
    // con conferma utente. Niente fusione in un unico APK.
    // ------------------------------------------------------------------

    private enum class SplitState { COLLECTING, AWAITING_USER, INSTALLING, DONE, FAILED }

    private class SplitGroup(val packageName: String) {
        var label: String = packageName
        var versionCode: Long = 0L
        var senderAbis: List<String> = emptyList()
        /** File attesi dal manifest del gruppo: nome -> dimensione. */
        var expected: Map<String, Long>? = null
        /** File arrivati e verificati (copie in cache splitinstall/<package>/). */
        val received = mutableMapOf<String, File>()
        var state: SplitState = SplitState.COLLECTING
    }

    private val splitGroups = java.util.concurrent.ConcurrentHashMap<String, SplitGroup>()
    private val splitLock = Any()

    /** Riconosce i file di un gruppo split: Applicazioni/<package>/<file>.
     *  Restituisce package to nomeFile, null per tutto il resto. */
    private fun splitGroupParts(name: String): Pair<String, String>? {
        val parts = name.replace('\\', '/').split('/').filter { it.isNotBlank() }
        if (parts.size != 3 || parts[0] != "Applicazioni") return null
        val pkg = parts[1]; val file = parts[2]
        if (!pkg.contains('.') || !pkg.matches(Regex("[A-Za-z0-9_.]+"))) return null
        if (file != "manifest.json" && !file.lowercase().endsWith(".apk")) return null
        if (!file.matches(Regex("[A-Za-z0-9._-]+"))) return null
        return pkg to file
    }

    private fun splitWaitingDetail(group: SplitGroup): String {
        val expected = group.expected
        return if (expected == null)
            "Ricevuti ${group.received.size} file del gruppo split · in attesa del manifest"
        else {
            val done = expected.keys.count { group.received[it]?.length() == expected[it] }
            "Ricevuti $done/${expected.size} file (base + split) · " +
                "installazione completa a gruppo intero, senza Play Store"
        }
    }

    /**
     * Registra un file verificato di un gruppo split (base, split o manifest).
     * Quando TUTTI i file del manifest sono arrivati e verificati, avvia
     * l'installazione in un'unica sessione. L'ordine di arrivo è libero:
     * il manifest può arrivare prima o dopo gli APK.
     */
    private fun registerSplitFile(name: String, source: File) {
        val (pkg, fileName) = splitGroupParts(name) ?: return
        val dir = File(appCtx.cacheDir, "splitinstall/$pkg").apply { mkdirs() }
        val dest = File(dir, fileName)
        runCatching {
            if (source.absolutePath != dest.absolutePath) {
                source.copyTo(dest, overwrite = true)
                if (source.name.startsWith("install_")) source.delete()
            }
        }.onFailure {
            addLog("✖ Copia gruppo split $pkg/$fileName fallita: ${it.message}")
            return
        }
        var toInstall: SplitGroup? = null
        synchronized(splitLock) {
            val group = splitGroups.getOrPut(pkg) { SplitGroup(pkg) }
            if (fileName == "manifest.json") {
                val json = runCatching { org.json.JSONObject(dest.readText()) }.getOrNull()
                if (json != null) {
                    val filesJson = json.optJSONArray("files")
                    val newExpected = mutableMapOf<String, Long>()
                    if (filesJson != null) {
                        for (i in 0 until filesJson.length()) {
                            val item = filesJson.optJSONObject(i) ?: continue
                            val n = item.optString("name")
                            if (n.matches(Regex("[A-Za-z0-9._-]+")) && n.lowercase().endsWith(".apk"))
                                newExpected[n] = item.optLong("size")
                        }
                    }
                    val newVersion = json.optLong("versionCode")
                    // Manifest di un nuovo tentativo (o versione diversa): riparti,
                    // tenendo solo i file già presenti con dimensione identica.
                    if (group.state == SplitState.DONE || group.state == SplitState.FAILED ||
                        group.state == SplitState.AWAITING_USER ||
                        (group.versionCode != 0L && newVersion != 0L &&
                            group.versionCode != newVersion)) {
                        group.received.entries.removeIf { (n, f) -> newExpected[n] != f.length() }
                        group.state = SplitState.COLLECTING
                    }
                    group.label = json.optString("label").ifBlank { pkg }
                    group.versionCode = newVersion
                    val abis = json.optJSONArray("senderAbis")
                    group.senderAbis = if (abis == null) emptyList()
                        else (0 until abis.length()).map { abis.optString(it) }
                    group.expected = newExpected
                    group.received.entries.removeIf { (n, f) -> newExpected[n] != f.length() }
                }
            } else {
                // File arrivato dopo un esito terminale = nuovo trasferimento
                // della stessa app: riparti da questo file.
                if (group.state == SplitState.DONE || group.state == SplitState.FAILED ||
                    group.state == SplitState.AWAITING_USER) {
                    group.received.clear()
                    group.state = SplitState.COLLECTING
                }
                val expectedSize = group.expected?.get(fileName)
                if (expectedSize == null || expectedSize == dest.length()) {
                    group.received[fileName] = dest
                } else {
                    addLog("✖ File split con dimensione diversa dal manifest: " +
                        "$pkg/$fileName ${dest.length()}/$expectedSize byte, non conteggiato")
                }
            }
            val expected = group.expected
            if (group.state == SplitState.COLLECTING && expected != null &&
                expected.isNotEmpty() &&
                expected.keys.all { group.received[it]?.length() == expected[it] }) {
                group.state = SplitState.INSTALLING
                toInstall = group
            } else if (group.state == SplitState.COLLECTING) {
                updateInstallCheck(group.label, InstallStatus.WAITING,
                    splitWaitingDetail(group), key = pkg)
            }
        }
        toInstall?.let { group ->
            CoroutineScope(Dispatchers.IO).launch {
                installMutex.withLock { installSplitGroup(group, manual = false) }
            }
        }
    }

    /** ABI dichiarata dal nome di uno split di configurazione, se presente. */
    private fun abiOfSplit(fileName: String): String? {
        val n = fileName.lowercase()
        return when {
            n.contains("arm64_v8a") || n.contains("arm64-v8a") -> "arm64-v8a"
            n.contains("armeabi_v7a") || n.contains("armeabi-v7a") -> "armeabi-v7a"
            n.contains("x86_64") -> "x86_64"
            Regex("(^|[._-])x86([._-]|$)").containsMatchIn(n) -> "x86"
            n.contains("armeabi") -> "armeabi"
            else -> null
        }
    }

    /** Pulsante nella checklist: installa il gruppo split senza Shizuku
     *  (o con Shizuku, se nel frattempo è diventato pronto). */
    fun installSplitManually(packageName: String) {
        val group = splitGroups[packageName] ?: return
        synchronized(splitLock) {
            if (group.state == SplitState.INSTALLING || group.state == SplitState.DONE) return
            group.state = SplitState.INSTALLING
        }
        updateInstallCheck(group.label, InstallStatus.INSTALLING,
            "Installazione completa (base + split) in preparazione…", key = packageName)
        CoroutineScope(Dispatchers.IO).launch {
            installMutex.withLock { installSplitGroup(group, manual = true) }
        }
    }

    /**
     * Installa il gruppo completo in un'unica sessione.
     * manual=false: solo con Shizuku pronto e installazione automatica attiva,
     * altrimenti lascia il pulsante nella checklist.
     * manual=true: pulsante toccato dall'utente, PackageInstaller se serve.
     */
    private suspend fun installSplitGroup(group: SplitGroup, manual: Boolean) {
        val pkg = group.packageName
        val expected = group.expected
        if (expected == null || expected.isEmpty()) {
            failSplitGroup(group, "manifest del gruppo mancante o vuoto")
            return
        }
        val files = expected.keys
            .sortedWith(compareBy({ it != "base.apk" }, { it }))
            .map { it to group.received[it] }
        if (files.any { it.second == null || it.second!!.length() != expected[it.first] }) {
            failSplitGroup(group, "gruppo incompleto: mancano file verificati")
            return
        }
        @Suppress("UNCHECKED_CAST")
        val apkFiles = files as List<Pair<String, File>>
        // Compatibilità ABI: uno split nativo per un'altra architettura non
        // può essere installato su questo telefono.
        val incompatible = apkFiles.mapNotNull { (fileName, _) ->
            abiOfSplit(fileName)?.takeIf { it !in Build.SUPPORTED_ABIS }
                ?.let { fileName to it }
        }
        if (incompatible.isNotEmpty()) {
            val (fileName, abi) = incompatible.first()
            synchronized(splitLock) { group.state = SplitState.FAILED }
            val reason = "split ABI $abi incompatibile con questo telefono " +
                "(${Build.SUPPORTED_ABIS.joinToString(", ")})"
            updateInstallCheck(group.label, InstallStatus.FAILED,
                "Non installata: $reason · $fileName · file salvati in " +
                    "Download/AllTheWayTransfer/Applicazioni/$pkg · " +
                    "aggiunta all'elenco Play Store di riserva",
                key = pkg)
            addLog("✖ Non installata ${group.label} ($pkg): $reason")
            addReport("✖ ${group.label}: $reason")
            addToPlayStoreFallback(group.label, pkg, reason)
            return
        }
        // Split densità/lingua: trasferiti così come sono, Android usa quelli
        // adatti a questo telefono. Solo nota nel log.
        val configSplits = apkFiles.map { it.first }
            .filter { it.startsWith("split_config.") && abiOfSplit(it) == null }
        if (configSplits.isNotEmpty())
            addLog("Split densità/lingua di ${group.label} trasferiti così come sono: " +
                configSplits.joinToString(", "))
        val dynamicSplits = apkFiles.map { it.first }
            .filter { it.startsWith("split_") && !it.startsWith("split_config.") }
        if (dynamicSplits.isNotEmpty())
            addLog("Moduli dinamici inclusi per ${group.label}: " +
                dynamicSplits.joinToString(", "))

        val shizukuState = ShizukuManager.refresh()
        val shizukuReady = shizukuState == ShizukuManager.State.READY
        if (!manual && !(autoInstallEnabled(appCtx) && shizukuReady)) {
            // Senza Shizuku (o automatica disattivata): pulsante nella checklist,
            // installazione PackageInstaller con conferma utente, niente Play Store.
            synchronized(splitLock) { group.state = SplitState.AWAITING_USER }
            val why = when {
                !autoInstallEnabled(appCtx) -> "installazione automatica disattivata"
                shizukuState == ShizukuManager.State.NOT_INSTALLED -> "Shizuku non installato"
                shizukuState == ShizukuManager.State.NOT_RUNNING -> "Shizuku non avviato"
                else -> "permesso Shizuku non concesso"
            }
            updateInstallCheck(group.label, InstallStatus.WAITING,
                "Gruppo completo ricevuto (base + ${apkFiles.size - 1} split) · $why · " +
                    "tocca il pulsante per installarla in un'unica sessione: " +
                    "Android chiederà conferma, niente Play Store né account Google",
                key = pkg,
                actionLabel = "Installa ${group.label} (split)",
                actionPackage = pkg)
            addLog("Gruppo split completo in attesa di installazione manuale: " +
                "${group.label} ($pkg) · $why")
            return
        }
        updateInstallCheck(group.label, InstallStatus.INSTALLING,
            if (shizukuReady) "Installazione completa tramite Shizuku " +
                "(base + ${apkFiles.size - 1} split, un'unica sessione)…"
            else "Installazione completa (base + ${apkFiles.size - 1} split): " +
                "conferma nella finestra di sistema…",
            key = pkg)
        addLog("Installazione gruppo split: ${group.label} ($pkg), ${apkFiles.size} APK…")
        if (shizukuReady) {
            val (ok, detail) = installSplitViaShizuku(group, apkFiles)
            if (ok) {
                synchronized(splitLock) { group.state = SplitState.DONE }
                updateInstallCheck(group.label, InstallStatus.DONE,
                    "Installata completa ✔ (base + ${apkFiles.size - 1} split, senza Play Store)",
                    key = pkg)
                addLog("✔ Installata completa: ${group.label} ($pkg)")
                addReport("✔ ${group.label}: installata completa (split)")
                removeFromPlayStoreFallback(pkg)
            } else {
                failSplitGroup(group, detail, retry = true)
            }
        } else {
            val (ok, detail) = installSplitViaPackageInstaller(group, apkFiles)
            if (!ok) failSplitGroup(group, detail, retry = true)
            // Se ok, l'esito arriva da InstallResultReceiver (conferma utente).
        }
    }

    private fun failSplitGroup(group: SplitGroup, detail: String, retry: Boolean = false) {
        synchronized(splitLock) { group.state = SplitState.FAILED }
        updateInstallCheck(group.label, InstallStatus.FAILED,
            "Non installata: $detail · file salvati in " +
                "Download/AllTheWayTransfer/Applicazioni/${group.packageName} · " +
                "aggiunta all'elenco Play Store di riserva",
            key = group.packageName,
            actionLabel = if (retry) "Riprova installazione ${group.label} (split)" else null,
            actionPackage = if (retry) group.packageName else null)
        addLog("✖ Installazione split fallita ${group.label} (${group.packageName}): $detail")
        addReport("✖ ${group.label}: non installata · $detail")
        addToPlayStoreFallback(group.label, group.packageName, detail)
    }

    /** Sessione pm via Shizuku: create, write di ogni APK da stdin, commit.
     *  In caso di errore la sessione viene abbandonata. */
    private suspend fun installSplitViaShizuku(
        group: SplitGroup, files: List<Pair<String, File>>,
    ): Pair<Boolean, String> {
        fun parseSessionId(result: com.davide.allthewaytransfer.shizuku.ExecResult): Int? =
            Regex("""\[(\d+)]""").find(result.out)?.groupValues?.get(1)?.toIntOrNull()
        val total = files.sumOf { it.second.length() }
        var create = ShizukuManager.exec("pm install-create -r -g -S $total")
        var sessionId = parseSessionId(create)
        if (sessionId == null) {
            create = ShizukuManager.exec("pm install-create -r -g")
            sessionId = parseSessionId(create)
        }
        if (sessionId == null) {
            create = ShizukuManager.exec("pm install-create")
            sessionId = parseSessionId(create)
        }
        if (sessionId == null)
            return false to "creazione sessione di installazione fallita: " +
                create.text.ifBlank { "codice ${create.code}" }
        for ((fileName, file) in files) {
            val write = ShizukuManager.execWithInput(
                "pm install-write -S ${file.length()} $sessionId $fileName -", file)
            if (write.code != 0 || !write.out.contains("Success")) {
                ShizukuManager.exec("pm install-abandon $sessionId")
                return false to "scrittura di $fileName fallita: " +
                    write.text.ifBlank { "codice ${write.code}" }
            }
        }
        val commit = ShizukuManager.exec("pm install-commit $sessionId")
        return if (commit.code == 0 && commit.out.contains("Success")) {
            true to ""
        } else {
            ShizukuManager.exec("pm install-abandon $sessionId")
            false to commit.text.ifBlank { "commit fallito, codice ${commit.code}" }
        }
    }

    /** Sessione PackageInstaller senza Shizuku: base + split in un'unica
     *  sessione MODE_FULL_INSTALL, conferma utente via InstallResultReceiver. */
    private fun installSplitViaPackageInstaller(
        group: SplitGroup, files: List<Pair<String, File>>,
    ): Pair<Boolean, String> {
        if (!ShizukuManager.canInstallPackages(appCtx)) {
            ShizukuManager.openUnknownSourcesSettings(appCtx)
            return false to "consenti a All the Way Transfer di installare app " +
                "sconosciute nella schermata aperta, poi riprova dalla checklist"
        }
        return runCatching {
            val installer = appCtx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(
                PackageInstaller.SessionParams.MODE_FULL_INSTALL)
            params.setAppPackageName(group.packageName)
            params.setSize(files.sumOf { it.second.length() })
            val sessionId = installer.createSession(params)
            installer.openSession(sessionId).use { session ->
                files.forEach { (fileName, file) ->
                    session.openWrite(fileName, 0, file.length()).use { output ->
                        file.inputStream().use { it.copyTo(output) }
                        session.fsync(output)
                    }
                }
                val intent = Intent(appCtx, InstallResultReceiver::class.java)
                    .setAction("com.davide.allthewaytransfer.INSTALL_RESULT")
                    .putExtra("package", group.packageName)
                    .putExtra("label", group.label)
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                    if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
                val pending = PendingIntent.getBroadcast(appCtx, sessionId, intent, flags)
                session.commit(pending.intentSender)
            }
            true to ""
        }.getOrElse { false to "${it.javaClass.simpleName}: ${it.message}" }
    }

    /** Esito della sessione PackageInstaller, da InstallResultReceiver. */
    fun onPackageInstallerResult(ctx: Context, packageName: String, success: Boolean, message: String) {
        if (!::appCtx.isInitialized) appCtx = ctx.applicationContext
        val group = splitGroups[packageName]
        val label = group?.label ?: packageName
        if (success) {
            if (group != null) synchronized(splitLock) { group.state = SplitState.DONE }
            updateInstallCheck(label, InstallStatus.DONE,
                "Installata completa ✔ (base + split, senza Play Store)", key = packageName)
            addLog("✔ Installata completa: $label ($packageName)")
            addReport("✔ $label: installata completa (split)")
            removeFromPlayStoreFallback(packageName)
        } else {
            val detail = message.ifBlank { "installazione rifiutata o fallita" }
            if (group != null) failSplitGroup(group, detail, retry = true)
            else {
                updateInstallCheck(label, InstallStatus.FAILED,
                    "Non installata: $detail", key = packageName)
                addToPlayStoreFallback(label, packageName, detail)
            }
        }
    }

    /** A trasferimento riuscito, i gruppi split rimasti incompleti sono
     *  segnalati come non installati e finiscono nell'elenco di riserva. */
    private fun finalizeIncompleteSplitGroups() {
        val incomplete = synchronized(splitLock) {
            splitGroups.values.filter { it.state == SplitState.COLLECTING }
        }
        incomplete.forEach { group ->
            synchronized(splitLock) {
                if (group.state != SplitState.COLLECTING) return@forEach
                group.state = SplitState.FAILED
            }
            val expected = group.expected
            val detail = if (expected == null)
                "trasferimento incompleto: manifest del gruppo mancante " +
                    "(${group.received.size} file ricevuti)"
            else {
                val missing = expected.keys
                    .filter { group.received[it]?.length() != expected[it] }
                "trasferimento incompleto: mancano ${missing.joinToString(", ")}"
            }
            updateInstallCheck(group.label, InstallStatus.FAILED,
                "Non installata: $detail · aggiunta all'elenco Play Store di riserva",
                key = group.packageName)
            addLog("✖ Gruppo split incompleto ${group.label} (${group.packageName}): $detail")
            addReport("✖ ${group.label}: $detail")
            addToPlayStoreFallback(group.label, group.packageName, detail)
        }
    }

    // Elenco Play Store di riserva: SOLO app non installate o incompatibili.
    // Rigenerato in Download/AllTheWayTransfer/Applicazioni a ogni cambiamento;
    // un'app installata in seguito viene rimossa dall'elenco.

    private fun playStoreFallbackEntries(): MutableSet<String> =
        appCtx.getSharedPreferences("transfer", Context.MODE_PRIVATE)
            .getStringSet("playstore_fallback", emptySet())!!.toMutableSet()

    private fun addToPlayStoreFallback(label: String, packageName: String, reason: String) {
        if (packageName.isBlank() || !::appCtx.isInitialized) return
        val entries = playStoreFallbackEntries()
        entries.removeIf { it.split("\t").getOrNull(1) == packageName }
        entries += "${label.replace("\t", " ")}\t$packageName\t${reason.replace("\t", " ")}"
        appCtx.getSharedPreferences("transfer", Context.MODE_PRIVATE).edit()
            .putStringSet("playstore_fallback", entries).apply()
        writePlayStoreFallbackFiles(entries)
    }

    private fun removeFromPlayStoreFallback(packageName: String) {
        if (packageName.isBlank() || !::appCtx.isInitialized) return
        val entries = playStoreFallbackEntries()
        if (entries.removeIf { it.split("\t").getOrNull(1) == packageName }) {
            appCtx.getSharedPreferences("transfer", Context.MODE_PRIVATE).edit()
                .putStringSet("playstore_fallback", entries).apply()
            writePlayStoreFallbackFiles(entries)
        }
    }

    private fun writePlayStoreFallbackFiles(entries: Set<String>) {
        val names = listOf("app-da-reinstallare-playstore.html",
            "app-da-reinstallare-playstore.txt")
        names.forEach { deleteExistingDownload(it) }
        if (entries.isEmpty()) return
        val sorted = entries.sortedBy { it.lowercase() }
        val html = buildString {
            append("<!doctype html><html lang=\"it\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">")
            append("<title>App da reinstallare dal Play Store</title><body style=\"font-family:sans-serif;max-width:640px;margin:32px auto;padding:20px\">")
            append("<h1>App da reinstallare dal Play Store</h1>")
            append("<p>Solo le app che non è stato possibile installare dal trasferimento " +
                "(errore o incompatibilità, motivo indicato). Tutte le altre, split incluse, " +
                "sono state installate senza Play Store.</p>")
            sorted.forEach { entry ->
                val parts = entry.split("\t")
                val label = parts.getOrNull(0).orEmpty()
                val pkg = parts.getOrNull(1).orEmpty()
                val reason = parts.getOrNull(2).orEmpty()
                append("<p><strong>${escape(label)}</strong><br><code>$pkg</code><br>")
                if (reason.isNotBlank()) append("Motivo: ${escape(reason)}<br>")
                append("<a href=\"https://play.google.com/store/apps/details?id=$pkg\">▶ Installa dal Play Store</a></p>")
            }
            append("</body></html>")
        }
        saveStreamDirect("Applicazioni/${names[0]}", html.toByteArray().inputStream())
        val txt = sorted.joinToString("\n") { entry ->
            val parts = entry.split("\t")
            "${parts.getOrNull(0).orEmpty()}\t${parts.getOrNull(1).orEmpty()}\t" +
                "https://play.google.com/store/apps/details?id=${parts.getOrNull(1).orEmpty()}" +
                "\t${parts.getOrNull(2).orEmpty()}"
        }
        saveStreamDirect("Applicazioni/${names[1]}", txt.toByteArray().inputStream())
        addLog("Elenco Play Store di riserva aggiornato: ${entries.size} app non installate")
    }

    /** Elimina una nostra copia precedente in Download/AllTheWayTransfer, così
     *  la rigenerazione dell'elenco non crea duplicati (1), (2), ecc. */
    private fun deleteExistingDownload(displayName: String) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            val file = File(Environment.getExternalStoragePublicDirectory(
                Environment.DIRECTORY_DOWNLOADS),
                "AllTheWayTransfer/Applicazioni/$displayName")
            runCatching { file.delete() }
            return
        }
        runCatching {
            val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
            appCtx.contentResolver.query(collection,
                arrayOf(MediaStore.Downloads._ID, MediaStore.Downloads.RELATIVE_PATH),
                "${MediaStore.Downloads.DISPLAY_NAME} = ?", arrayOf(displayName), null)?.use { c ->
                while (c.moveToNext()) {
                    val relative = c.getString(1).orEmpty()
                    if (relative.contains("AllTheWayTransfer")) {
                        val uri = android.content.ContentUris.withAppendedId(collection, c.getLong(0))
                        runCatching { appCtx.contentResolver.delete(uri, null, null) }
                    }
                }
            }
        }
    }

    /** Mette in coda l'installazione automatica di un APK (o degli APK in uno ZIP)
     *  appena ricevuto e verificato. Le installazioni sono sequenziali. */
    private fun queueAutoInstall(name: String, source: File) {
        // File di un gruppo split (base/split/manifest): accumulato finché il
        // gruppo è completo, poi installato in un'unica sessione.
        if (splitGroupParts(name) != null) {
            registerSplitFile(name, source)
            return
        }
        val lower = name.lowercase()
        if (!lower.endsWith(".apk") && !lower.endsWith(".zip")) return
        if (!autoInstallEnabled(appCtx)) {
            updateInstallCheck(name, InstallStatus.SKIPPED,
                "Non installata: installazione automatica disattivata nelle impostazioni")
            return
        }
        updateInstallCheck(name, InstallStatus.WAITING, "Ricevuta · in attesa di installazione")
        CoroutineScope(Dispatchers.IO).launch {
            installMutex.withLock {
                runCatching {
                    if (lower.endsWith(".zip")) {
                        var found = 0
                        java.util.zip.ZipInputStream(source.inputStream()).use { zip ->
                            var entry = zip.nextEntry
                            while (entry != null) {
                                val entryName = entry.name.replace('\\', '/')
                                if (!entry.isDirectory &&
                                    (entryName.lowercase().endsWith(".apk") ||
                                        splitGroupParts(entryName) != null)) {
                                    found++
                                    val apkName = File(entryName).name
                                    val apkFile = File(appCtx.cacheDir,
                                        "install_" + entryName.replace(Regex("[^A-Za-z0-9._-]+"), "_"))
                                    apkFile.outputStream().use { zip.copyTo(it) }
                                    if (splitGroupParts(entryName) != null) {
                                        // Gruppo split dentro lo ZIP: stessa
                                        // installazione in un'unica sessione.
                                        saveStreamDirect(entryName, apkFile.inputStream())
                                        registerSplitFile(entryName, apkFile)
                                    } else {
                                        saveStreamDirect(apkName, apkFile.inputStream())
                                        updateInstallCheck(apkName, InstallStatus.WAITING,
                                            "Ricevuta nello ZIP · in attesa di installazione")
                                        installApkFile(apkName, apkFile)
                                        apkFile.delete()
                                    }
                                }
                                entry = zip.nextEntry
                            }
                        }
                        updateInstallCheck(name,
                            if (found > 0) InstallStatus.DONE else InstallStatus.SKIPPED,
                            if (found > 0) "ZIP elaborato: $found app" else "Nessun APK nello ZIP")
                    } else {
                        installApkFile(name, source)
                    }
                }.onFailure {
                    updateInstallCheck(name, InstallStatus.FAILED, "Non installata: ${it.message}")
                    addLog("✖ Installazione fallita $name: ${it.message}")
                }
                if (source.name.startsWith("install_")) source.delete()
            }
        }
    }

    /** Import automatico contatti/calendario appena il file è ricevuto e verificato. */
    private fun queueAutoImport(name: String, source: File) {
        val base = name.substringAfterLast('/').lowercase()
        val kind = when (base) {
            "contatti.vcf" -> "Contatti"
            "calendario.ics" -> "Calendario"
            else -> return
        }
        updateInstallCheck(kind, InstallStatus.INSTALLING,
            "Import automatico in corso…")
        CoroutineScope(Dispatchers.IO).launch {
            installMutex.withLock {
                val result = runCatching {
                    if (kind == "Contatti") AutoImport.importContacts(appCtx, source)
                    else AutoImport.importCalendar(appCtx, source)
                }.getOrElse { ImportResult(errors = 1, detail = it.message.orEmpty()) }
                val line = when {
                    result.skippedReason != null ->
                        "✖ $kind: non importati · ${result.skippedReason}"
                    kind == "Contatti" ->
                        "✔ Contatti: ${result.imported} importati, " +
                            "${result.duplicates} già presenti, ${result.errors} errori"
                    else ->
                        "✔ Calendario: ${result.imported} eventi importati, " +
                            "${result.duplicates} già presenti, ${result.errors} errori" +
                            if (result.detail.isNotBlank()) " · ${result.detail}" else ""
                }
                updateInstallCheck(kind,
                    when {
                        result.skippedReason != null -> InstallStatus.FAILED
                        result.imported == 0 && result.errors > 0 -> InstallStatus.FAILED
                        else -> InstallStatus.DONE
                    }, line.removePrefix("✔ ").removePrefix("✖ "))
                addReport(line)
                addLog(line)
                if (source.name.startsWith("import_")) source.delete()
            }
        }
    }

    private fun maybeQueueAutoImport(name: String, copyFrom: () -> File) {
        val base = name.substringAfterLast('/').lowercase()
        if (base != "contatti.vcf" && base != "calendario.ics") return
        val copy = File(appCtx.cacheDir, "import_$base")
        copyFrom().copyTo(copy, overwrite = true)
        queueAutoImport(name, copy)
    }

    private suspend fun installApkFile(name: String, file: File) {
        // Package reale dall'APK: serve per l'elenco Play Store di riserva,
        // che contiene solo le app non installate.
        val pkg = runCatching {
            appCtx.packageManager.getPackageArchiveInfo(file.absolutePath, 0)?.packageName
        }.getOrNull().orEmpty()
        val label = name.substringAfterLast('/').removeSuffix(".apk")
        val shizukuState = ShizukuManager.refresh()
        if (shizukuState != ShizukuManager.State.READY) {
            val why = when (shizukuState) {
                ShizukuManager.State.NOT_INSTALLED -> "Shizuku non installato su questo telefono"
                ShizukuManager.State.NOT_RUNNING -> "Shizuku installato ma non avviato"
                ShizukuManager.State.NO_PERMISSION -> "permesso Shizuku non concesso a AllTheWayTransfer"
                ShizukuManager.State.READY -> ""
            }
            updateInstallCheck(name, InstallStatus.FAILED,
                "Non installata: $why · APK salvato in Download/AllTheWayTransfer")
            addLog("✖ Non installata $name: $why")
            addToPlayStoreFallback(label, pkg, why)
            return
        }
        updateInstallCheck(name, InstallStatus.INSTALLING, "Installazione tramite Shizuku in corso…")
        addLog("Installazione automatica: $name…")
        val result = ShizukuManager.execWithInput("pm install -r -g -S ${file.length()}", file)
        if (result.code == 0 && result.out.contains("Success")) {
            updateInstallCheck(name, InstallStatus.DONE, "Installata ✔")
            addLog("✔ Installata: $name")
            removeFromPlayStoreFallback(pkg)
        } else {
            val why = result.text.ifBlank { "codice ${result.code}" }
            updateInstallCheck(name, InstallStatus.FAILED, "Non installata: $why")
            addLog("✖ Installazione fallita $name: $why")
            addToPlayStoreFallback(label, pkg, why)
        }
    }

    fun localIp(): String? = runCatching {
        val candidates = NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { iface -> iface.inetAddresses.toList().filterIsInstance<Inet4Address>()
                .map { iface.name.lowercase() to it.hostAddress.orEmpty() } }
            .filter { (_, ip) -> ip.isNotBlank() && !ip.startsWith("127.") }
        // Wi-Fi Direct collegato (senza hotspot): il ricevente raggiunge solo l'IP dell'interfaccia p2p.
        if (LocalHotspot.ssid == null && WifiDirect.groupFormed) {
            val p2p = candidates.firstOrNull { (name, _) -> name.contains("p2p") }?.second
                ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("192.168.49.") }?.second
            if (p2p != null) return@runCatching p2p
        }
        // Con hotspot temporaneo attivo il QR deve portare l'IP dell'interfaccia AP
        // (spesso ap0/swlan0/wlan1, gateway tipo 192.168.43.1), non quello del modem:
        // il ricevente si collega all'hotspot e quell'IP del modem non lo raggiunge.
        if (LocalHotspot.ssid != null) {
            candidates.firstOrNull { (name, ip) ->
                (name.contains("ap") || name.contains("swlan") || name == "wlan1") && ip.startsWith("192.168.")
            }?.second
                ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("192.168.43.") || ip.startsWith("192.168.49.") }?.second
                ?: candidates.firstOrNull { (name, ip) -> name != "wlan0" && ip.startsWith("192.168.") }?.second
                ?: candidates.firstOrNull()?.second
        } else
        // Senza hotspot preferisci la rete del modem (wlan, non 192.168.49.x del Wi-Fi Direct).
        candidates.firstOrNull { (name, ip) -> name.startsWith("wlan") && !ip.startsWith("192.168.49.") }?.second
            ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("192.168.") && !ip.startsWith("192.168.49.") }?.second
            ?: candidates.firstOrNull { (_, ip) -> ip.startsWith("10.") || ip.startsWith("172.") }?.second
            ?: candidates.firstOrNull()?.second
    }.getOrNull()

    /** Diagnostica: registra nel registro dell'app indirizzo locale scelto e interfaccia attiva. */
    private fun logLocalAddress(label: String, ip: String?) {
        val iface = ip?.let { chosen ->
            runCatching {
                NetworkInterface.getNetworkInterfaces().toList()
                    .firstOrNull { it.isUp && !it.isLoopback &&
                        it.inetAddresses.toList().any { addr -> addr.hostAddress == chosen } }?.name
            }.getOrNull()
        }
        com.davide.allthewaytransfer.AppLog.info("Trasferimento",
            "$label · indirizzo locale scelto: ${ip ?: "nessuno"} · interfaccia attiva: ${iface ?: "sconosciuta"}")
    }

    fun startReceive(ctx: Context): String? = start(ctx, emptyList())
    fun startSend(ctx: Context, files: List<SharedFile>): String? = start(ctx, files)

    private fun start(ctx: Context, files: List<SharedFile>): String? {
        // Solo i server della sessione precedente: hotspot/gruppo già creati vanno riusati.
        closeServers(); sessionGeneration++
        appCtx = ctx.applicationContext; shared = files
        totalBytes = files.sumOf { it.size }; sentBytes = 0L; progress.value = 0f
        progressLabel.value = if (files.isEmpty()) null else "0 / ${formatSize(totalBytes)}"
        transferStart = System.currentTimeMillis()
        val ip = localIp() ?: run {
            logLocalAddress("Avvio trasferimento non riuscito", null)
            TransferService.stop(appCtx) // rilascia wake/Wi-Fi lock di un'eventuale sessione precedente
            return null
        }
        logLocalAddress(if (files.isEmpty()) "Ricezione pronta" else "Invio pronto", ip)
        token = UUID.randomUUID().toString().take(8)
        val socket = ServerSocket(0); server = socket; active = true; httpPort = socket.localPort; tcpPort = 0
        var address = "http://$ip:${socket.localPort}/?t=$token"
        val ssid = LocalHotspot.ssid ?: WifiDirect.groupSsid; val pass = LocalHotspot.passphrase ?: WifiDirect.groupPassphrase
        if (!ssid.isNullOrBlank() && !pass.isNullOrBlank()) {
            address += "&ssid=${java.net.URLEncoder.encode(ssid, "UTF-8")}&pass=${java.net.URLEncoder.encode(pass, "UTF-8")}&sec=${if (LocalHotspot.ssid != null) LocalHotspot.security else "wpa2"}"
        }
        if (files.isNotEmpty()) {
            fastQueue.clear(); fastQueue.addAll(files); fastTotalFiles = files.size; fastStreamFailures = 0
            val fast = ServerSocket(0); fastServer = fast
            tcpPort = fast.localPort; address += "&tcp=${fast.localPort}"
            thread(isDaemon = true, name = "fast-transfer") {
                while (active) {
                    val client = runCatching { fast.accept() }.getOrNull() ?: break
                    thread(isDaemon = true) { handleFast(client) }
                }
            }
        }
        url.value = address; running.value = true; sessionOpen = true; TransferService.start(ctx)
        LanDiscovery.announce(android.os.Build.MODEL, address)
        log.value = listOf(if (files.isEmpty()) "Pronto a ricevere" else "Pronto a inviare ${files.size} file")
        updateLinkMode(when {
            LocalHotspot.ssid != null -> LinkMode.HOTSPOT
            WifiDirect.groupFormed -> LinkMode.DIRECT
            else -> LinkMode.SAME_WIFI
        }, "pronto · $ip")
        thread(isDaemon = true, name = "local-transfer") {
            while (active) {
                val client = runCatching { socket.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { handle(client) }
            }
        }
        return address
    }

    /** L'hotspot parte in modo asincrono: quando e' pronto, rigenera il QR con
     *  nome/password hotspot e IP dell'interfaccia AP, stessi token e porte. */
    fun refreshAddressForHotspot() {
        if (!active || httpPort == 0) return
        val ip = localIp() ?: return
        var address = "http://$ip:$httpPort/?t=$token"
        val ssid = LocalHotspot.ssid ?: WifiDirect.groupSsid; val pass = LocalHotspot.passphrase ?: WifiDirect.groupPassphrase
        if (!ssid.isNullOrBlank() && !pass.isNullOrBlank()) {
            address += "&ssid=${java.net.URLEncoder.encode(ssid, "UTF-8")}&pass=${java.net.URLEncoder.encode(pass, "UTF-8")}&sec=${if (LocalHotspot.ssid != null) LocalHotspot.security else "wpa2"}"
        }
        if (tcpPort != 0) address += "&tcp=$tcpPort"
        if (address != url.value) {
            url.value = address
            LanDiscovery.announce(android.os.Build.MODEL, address)
            logLocalAddress("QR aggiornato", ip)
            updateLinkMode(when {
                LocalHotspot.ssid != null -> LinkMode.HOTSPOT
                WifiDirect.groupFormed -> LinkMode.DIRECT
                else -> LinkMode.SAME_WIFI
            }, "QR aggiornato · $ip")
            addLog("QR aggiornato: $ssid · $ip")
        }
    }

    private fun handleFast(client: Socket) {
        runCatching {
            client.tcpNoDelay = true; client.sendBufferSize = 4 * 1024 * 1024
            val input = java.io.DataInputStream(java.io.BufferedInputStream(client.getInputStream()))
            val receivedToken = input.readUTF()
            if (receivedToken != token) { client.close(); return }
            val output = java.io.DataOutputStream(java.io.BufferedOutputStream(client.getOutputStream(), 4 * 1024 * 1024))
            if (sentBytes == 0L) {
                totalBytes = shared.sumOf { it.size }; progress.value = 0f
                transferStart = System.currentTimeMillis(); running.value = true
                addLog("Ricevente collegato da ${client.inetAddress.hostAddress} · 4 flussi TCP")
            }
            output.writeInt(fastTotalFiles); output.writeLong(shared.sumOf { it.size }); output.flush()
            val buffer = ByteArray(1024 * 1024)
            while (true) {
                val file = fastQueue.poll() ?: break
                output.writeUTF(file.name); output.writeLong(file.size)
                appCtx.contentResolver.openInputStream(file.uri)?.use { stream ->
                    while (true) { val read = stream.read(buffer); if (read < 0) break
                        output.write(buffer, 0, read); addDownloaded(read) }
                }
                output.flush()
            }
            output.writeUTF(""); output.writeLong(0); output.flush(); client.close()
            if (fastQueue.isEmpty() && fastStreamFailures > 0) {
                // Un flusso è caduto: sessione e hotspot restano aperti, il ricevente
                // riprende i file mancanti sul canale compatibile con ripresa da Range.
                addLog("Canale veloce interrotto: sessione mantenuta aperta per la ripresa dei file mancanti")
            } else if (fastQueue.isEmpty()) {
                progress.value = 1f
                val seconds = (System.currentTimeMillis() - transferStart).coerceAtLeast(1) / 1000.0
                val average = "%.1f".format(totalBytes / 1e6 / seconds)
                progressLabel.value = "✔ Completato · media $average MB/s"
                running.value = false
                addLog("✔ Invio completato · media $average MB/s")
                // Chiudi la sessione: il prossimo invio deve generare un nuovo QR.
                stop()
            }
        }.onFailure {
            fastStreamFailures++
            addLog("Canale veloce interrotto: ${it.message}")
            com.davide.allthewaytransfer.AppLog.error("Trasferimento veloce", it.message ?: "errore")
        }
    }

    private fun downloadFast(senderUrl: String): Boolean {
        val query = senderUrl.substringAfter("?", "")
        val params = query.split("&").mapNotNull { part ->
            val kv = part.split("=", limit = 2); if (kv.size == 2) kv[0] to URLDecoder.decode(kv[1], "UTF-8") else null
        }.toMap()
        val tcpPort = params["tcp"]?.toIntOrNull() ?: return false
        val host = java.net.URI(senderUrl).host ?: return false
        val tokenPart = params["t"] ?: return false
        val failures = java.util.concurrent.ConcurrentLinkedQueue<Exception>()
        val completed = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()
        val expectedFiles = java.util.concurrent.atomic.AtomicInteger(-1)
        fastCompleted = emptySet()
        val threads = (1..4).map { streamId ->
            kotlin.concurrent.thread(isDaemon = true, name = "fast-download-$streamId") {
              runCatching {
                Socket().use { socket ->
                    socket.tcpNoDelay = true; socket.receiveBufferSize = 4 * 1024 * 1024
                    socket.connect(java.net.InetSocketAddress(host, tcpPort), 10000)
                    val output = java.io.DataOutputStream(socket.getOutputStream())
                    output.writeUTF(tokenPart); output.flush()
                    val input = java.io.DataInputStream(java.io.BufferedInputStream(socket.getInputStream(), 4 * 1024 * 1024))
                    val count = input.readInt(); val total = input.readLong()
                    expectedFiles.compareAndSet(-1, count)
                    synchronized(this) {
                        if (sentBytes == 0L) {
                            totalBytes = total; transferStart = System.currentTimeMillis()
                            addLog("Canale veloce TCP collegato a $host:$tcpPort · $count file · ${formatSize(total)} · 4 flussi")
                        }
                    }
                    while (true) {
                        val name = input.readUTF(); val size = input.readLong()
                        if (name.isEmpty()) break
                        // Turbo Wi-Fi+USB: se il cavo ha prenotato/completato
                        // questo file, i byte del canale veloce si scartano
                        // (protocollo a spinta) e si aspetta l'esito USB:
                        // niente duplicato, niente conflitto sullo stesso file.
                        if (TurboCoordinator.isCompleted(name, size) ||
                            TurboCoordinator.owner(name, size) == "usb") {
                            var remaining = size
                            val discard = ByteArray(1024 * 1024)
                            while (remaining > 0) {
                                val read = input.read(discard, 0,
                                    minOf(discard.size.toLong(), remaining).toInt())
                                if (read < 0) break
                                remaining -= read; addDownloaded(read)
                            }
                            check(remaining == 0L) { "File incompleto: $name" }
                            var waited = 0
                            while (!TurboCoordinator.isCompleted(name, size) &&
                                TurboCoordinator.owner(name, size) == "usb" &&
                                sessionOpen && waited < 3600) {
                                Thread.sleep(500); waited++
                            }
                            check(TurboCoordinator.isCompleted(name, size)) {
                                "Turbo: $name non completato via USB, riprendo via Wi-Fi"
                            }
                            completed.add("$name|$size")
                            addLog("Turbo: $name già importato via cavo USB, salto Wi-Fi")
                            continue
                        }
                        TurboCoordinator.claim(name, size, "wifi")
                        val received = saveStreamDirectCounting(name, input, size)
                        // Dimensione finale verificata PRIMA di considerare il file completato:
                        // se è incompleto resta il parziale in cache e si riprende da lì.
                        check(received == size) { "File incompleto: $name · $received/$size byte" }
                        finishPartialFile(name, size)
                        completed.add("$name|$size")
                        addLog("Ricevuto veloce: $name · dimensione verificata")
                    }
                }
              }.onFailure { failures.add(it as? Exception ?: Exception(it)) }
            }
        }
        threads.forEach { it.join() }
        fastCompleted = completed.toSet()
        val incomplete = expectedFiles.get() < 0 || completed.size < expectedFiles.get()
        if (incomplete) {
            // Caduta temporanea o canale non raggiungibile: i file già verificati si
            // saltano, gli altri si riprendono dal punto raggiunto sul canale compatibile.
            val error = failures.firstOrNull()
            updateLinkMode(currentLinkMode, "canale veloce interrotto · ripresa dei file mancanti")
            addLog("Canale veloce incompleto (${error?.message ?: "file mancanti"}): " +
                "${completed.size} file già verificati, riprendo gli altri dal punto raggiunto")
            if (error != null) com.davide.allthewaytransfer.AppLog.error("Trasferimento",
                "Canale veloce incompleto: ${error.message}")
            return false
        }
        progress.value = 1f
        val seconds = (System.currentTimeMillis() - transferStart).coerceAtLeast(1) / 1000.0
        val average = "%.1f".format(totalBytes / 1e6 / seconds)
        progressLabel.value = "✔ Completato · media $average MB/s"
        addLog("✔ Trasferimento veloce completato · media $average MB/s")
        WifiJoiner.release()
        return true
    }

    /** Parziale in cache condiviso tra canale veloce e ripresa HTTP: è il punto
     *  da cui il download riparte dopo una caduta temporanea. */
    private fun partialFile(name: String, size: Long): File =
        File(appCtx.cacheDir, "resume_${(name + "|" + size).hashCode()}.part")

    /** Solo dopo la verifica della dimensione finale il parziale diventa il file
     *  definitivo in Download/AllTheWayTransfer. */
    private fun finishPartialFile(name: String, size: Long) {
        val partial = partialFile(name, size)
        if (!partial.exists()) partial.createNewFile() // file vuoto
        check(partial.length() == size) {
            "Dimensione finale non valida: $name · ${partial.length()}/$size byte"
        }
        saveStreamDirect(name, partial.inputStream())
        TurboCoordinator.complete(name, size)
        // APK/ZIP verificato (o file di un gruppo split, manifest incluso):
        // copia per l'installazione con checklist.
        val lower = name.lowercase()
        if (lower.endsWith(".apk") || lower.endsWith(".zip") ||
            splitGroupParts(name) != null) {
            val installCopy = File(appCtx.cacheDir,
                "install_" + name.replace(Regex("[^A-Za-z0-9._-]+"), "_"))
            partial.copyTo(installCopy, overwrite = true)
            queueAutoInstall(name, installCopy)
        }
        // Contatti/calendario verificati: import automatico in rubrica/calendario.
        maybeQueueAutoImport(name) { partial }
        partial.delete()
    }

    /** Canale veloce: scrive nel parziale in cache e restituisce i byte ricevuti;
     *  se il flusso cade, il parziale resta per la ripresa dal punto raggiunto. */
    private fun saveStreamDirectCounting(name: String, input: InputStream, size: Long): Long {
        val partial = partialFile(name, size)
        val buffer = ByteArray(4 * 1024 * 1024)
        var remaining = size
        FileOutputStream(partial, false).use { output ->
            while (remaining > 0) {
                val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                if (read < 0) break
                output.write(buffer, 0, read); remaining -= read; addDownloaded(read)
            }
        }
        return size - remaining
    }

    /** Singolo file con ripetizione automatica: a ogni caduta temporanea riparte
     *  con Range dal byte già raggiunto nel parziale, fino a MAX_FILE_ATTEMPTS tentativi.
     *  Il file è completato solo dopo la verifica della dimensione finale. */
    private fun downloadResumable(base: String, index: Int, tokenPart: String, name: String, size: Long) {
        val partial = partialFile(name, size)
        if (partial.length() > size) partial.delete()
        var countedExisting = false
        var attempt = 0
        while (partial.length() < size) {
            check(sessionOpen) { "Trasferimento interrotto" }
            attempt++
            try {
                val offset = partial.length()
                val connection = java.net.URL("$base/file/$index?t=$tokenPart")
                    .openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 10000; connection.readTimeout = 60000
                connection.setRequestProperty("Connection", "close")
                if (offset > 0) connection.setRequestProperty("Range", "bytes=$offset-")
                val code = connection.responseCode
                check(code == 200 || code == 206) { "HTTP $code" }
                val append = offset > 0 && code == 206
                if (append && !countedExisting) { addDownloaded(offset.toInt()); countedExisting = true }
                if (!append && countedExisting) { addDownloaded(-offset.toInt()); countedExisting = false }
                connection.inputStream.use { input ->
                    FileOutputStream(partial, append).use { output ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val read = input.read(buffer); if (read < 0) break
                            output.write(buffer, 0, read); addDownloaded(read)
                        }
                    }
                }
                if (partial.length() < size) throw java.io.IOException(
                    "Caduta temporanea a ${partial.length()}/$size byte")
            } catch (e: Exception) {
                if (!sessionOpen || attempt >= MAX_FILE_ATTEMPTS) throw e
                addLog("Ripresa automatica $name: tentativo ${attempt + 1}/$MAX_FILE_ATTEMPTS " +
                    "da ${formatSize(partial.length())} (${e.message})")
                Thread.sleep(minOf(1000L * attempt, 5000L))
            }
        }
        // Verifica dimensione finale PRIMA di considerare il file completato.
        check(partial.length() == size) {
            "Dimensione finale non valida: $name · ${partial.length()}/$size byte"
        }
        finishPartialFile(name, size)
    }

    /** Scarica tutto dentro l'app, senza passare dal browser. */
    fun downloadInApp(ctx: Context, senderUrl: String, useWifiDirect: Boolean = true) {
        sessionGeneration++; sessionOpen = true
        appCtx = ctx.applicationContext; TransferService.start(ctx) // wake lock + Wi-Fi lock attivi
        lastSenderUrl = senderUrl; lastUseWifiDirect = useWifiDirect
        clearInstallChecks(); receivedReport.value = emptyList(); whatsappResult.value = null
        // Gruppi split completi in attesa del pulsante manuale: la loro riga
        // con pulsante resta disponibile anche dopo la pulizia checklist.
        synchronized(splitLock) {
            splitGroups.values.filter { it.state == SplitState.AWAITING_USER }
        }.forEach { group ->
            updateInstallCheck(group.label, InstallStatus.WAITING,
                "Gruppo completo ricevuto (base + split) · tocca il pulsante per " +
                    "installarla in un'unica sessione, niente Play Store",
                key = group.packageName,
                actionLabel = "Installa ${group.label} (split)",
                actionPackage = group.packageName)
        }
        running.value = true; progress.value = 0f; progressLabel.value = "Collegamento al telefono che invia…"
        LanDiscovery.markConnectedUrl(senderUrl)
        LanDiscovery.stopListen("connessione di trasferimento avviata")
        downloadJob = CoroutineScope(Dispatchers.IO).launch {
            var downloadOk = false
            runCatching {
                logLocalAddress("Tentativo di connessione del ricevente", localIp())
                val joined = WifiJoiner.ensureConnected(appCtx, senderUrl) { addLog(it) }
                com.davide.allthewaytransfer.AppLog.info("Trasferimento",
                    "Esito tentativo di connessione: ${if (joined.ok) "riuscito" else "fallito"} · ${joined.message}")
                logLocalAddress("Dopo il tentativo di connessione", localIp())
                updateLinkMode(when {
                    !joined.ok -> LinkMode.NONE
                    joined.message == "Wi-Fi Direct" ||
                        senderUrl.contains("://192.168.49.") -> LinkMode.DIRECT
                    senderUrl.contains("ssid=") -> LinkMode.HOTSPOT
                    else -> LinkMode.SAME_WIFI
                }, joined.message)
                if (!joined.ok) throw Exception(joined.message)
                if (downloadFast(senderUrl)) { downloadOk = true; return@runCatching }
                val base = senderUrl.substringBefore("/?")
                val tokenPart = senderUrl.substringAfter("t=", "").substringBefore("&")
                var manifestText: String? = null; var lastError: Exception? = null
                repeat(15) {
                    try { manifestText = java.net.URL("$base/manifest?t=$tokenPart").readText(); return@repeat }
                    catch (e: Exception) { lastError = e; Thread.sleep(1000) }
                }
                val manifestTextFinal = manifestText ?: throw (lastError ?: Exception("Telefono non raggiungibile"))
                val manifest = org.json.JSONArray(manifestTextFinal)
                totalBytes = (0 until manifest.length()).sumOf { manifest.getJSONObject(it).optLong("size") }
                // I file già ricevuti e verificati sul canale veloce contano come fatti:
                // qui si riprendono solo quelli mancanti o interrotti.
                sentBytes = (0 until manifest.length()).sumOf {
                    val item = manifest.getJSONObject(it)
                    if ("${item.getString("name")}|${item.optLong("size")}" in fastCompleted)
                        item.optLong("size") else 0L
                }
                progress.value = if (totalBytes > 0) sentBytes.toFloat() / totalBytes else 0f
                transferStart = System.currentTimeMillis(); running.value = true
                addLog("Download nell'app: ${manifest.length()} file · ${formatSize(totalBytes)}" +
                    if (fastCompleted.isEmpty()) "" else " · ${fastCompleted.size} già verificati")
                // 4 flussi paralleli, scrittura diretta su disco, buffer da 1 MB.
                val indices = (0 until manifest.length()).toList()
                val chunks = indices.chunked((indices.size + 3) / 4)
                kotlinx.coroutines.coroutineScope {
                    chunks.map { chunk ->
                        async(kotlinx.coroutines.Dispatchers.IO) {
                            for (i in chunk) {
                                val item = manifest.getJSONObject(i); val name = item.getString("name")
                                val size = item.optLong("size")
                                if ("$name|$size" in fastCompleted) {
                                    addLog("Già ricevuto e verificato: $name"); continue
                                }
                                // Turbo: aspetta l'eventuale import USB dello
                                // stesso file; se riesce, Wi-Fi lo salta del
                                // tutto (nessun byte scaricato due volte).
                                var waited = 0
                                while (!TurboCoordinator.isCompleted(name, size) &&
                                    TurboCoordinator.owner(name, size) == "usb" &&
                                    sessionOpen && waited < 3600) {
                                    kotlinx.coroutines.delay(500); waited++
                                }
                                if (TurboCoordinator.isCompleted(name, size)) {
                                    var counted = 0L
                                    while (counted < size) {
                                        val chunk = minOf(size - counted, 1024L * 1024).toInt()
                                        addDownloaded(chunk); counted += chunk
                                    }
                                    addLog("Turbo: $name già importato via cavo USB, salto Wi-Fi")
                                    continue
                                }
                                TurboCoordinator.claim(name, size, "wifi")
                                if (size > 8 * 1024 * 1024) {
                                    downloadParallelRanges(base, i, tokenPart, name, size)
                                } else {
                                    downloadResumable(base, i, tokenPart, name, size)
                                }
                                // Qui il file è completato solo perché la dimensione finale
                                // è già stata verificata dentro le due funzioni sopra.
                                addLog("Ricevuto nell'app: $name · dimensione verificata")
                                // APK/ZIP: installazione automatica già messa in coda
                                // con checklist al completamento verificato del file.
                            }
                        }
                    }.awaitAll()
                }
                progress.value = 1f; downloadOk = true
                addLog("✔ Trasferimento completato nell'app")
            }.onFailure {
                addLog("Errore download nell'app: ${it.message}")
                com.davide.allthewaytransfer.AppLog.error("Trasferimento", "Download nell'app fallito: ${it.message}")
            }
            // Trasferimento riuscito: i gruppi split rimasti incompleti vanno
            // segnalati in checklist e nell'elenco Play Store di riserva.
            if (downloadOk) finalizeIncompleteSplitGroups()
            // Fine operazione (riuscita o fallita): lock rilasciati dal servizio in onDestroy,
            // rete hotspot sganciata e gruppo locale chiuso, nessuna sessione aperta.
            running.value = false; sessionOpen = false
            TransferService.stop(appCtx); releaseHotspotNetwork()
            WifiDirect.disconnect(); WifiDirect.unregister(appCtx); LocalHotspot.stop()
        }
    }

    private suspend fun downloadParallelRanges(base: String, index: Int, tokenPart: String, name: String, size: Long) {
        val streams = 8
        val partSize = (size + streams - 1) / streams
        val partFiles = (0 until streams).map { part ->
            java.io.File(appCtx.cacheDir, "transfer_${index}_$part.part")
        }
        // Se esiste il parziale del canale veloce, la prima parte riparte da lì:
        // i byte già raggiunti non vengono riscaricati.
        val fastPartial = partialFile(name, size)
        if (fastPartial.length() in 1..size) {
            java.io.FileInputStream(fastPartial).use { input ->
                partFiles.forEach { partFile ->
                    val expected = minOf(partSize, size - partFiles.indexOf(partFile) * partSize)
                        .coerceAtLeast(0)
                    java.io.FileOutputStream(partFile).use { output ->
                        var remaining = expected
                        val buffer = ByteArray(1024 * 1024)
                        while (remaining > 0) {
                            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                            if (read < 0) break
                            output.write(buffer, 0, read); remaining -= read
                        }
                    }
                }
            }
            var alreadyCounted = fastPartial.length()
            while (alreadyCounted > 0) {
                val chunk = minOf(alreadyCounted, 1024L * 1024).toInt()
                addDownloaded(chunk); alreadyCounted -= chunk
            }
            addLog("Ripresa $name dal punto raggiunto: ${formatSize(fastPartial.length())} già presenti")
        } else partFiles.forEach { it.delete() }
        kotlinx.coroutines.coroutineScope {
            partFiles.mapIndexed { part, partFile ->
                async(kotlinx.coroutines.Dispatchers.IO) {
                    val start = part * partSize; val end = minOf(size - 1, start + partSize - 1)
                    val expected = if (start <= end) end - start + 1 else 0L
                    if (partFile.length() > expected) partFile.delete()
                    var attempt = 0
                    while (partFile.length() < expected) {
                        check(sessionOpen) { "Trasferimento interrotto" }
                        attempt++
                        try {
                            val already = partFile.length()
                            val connection = java.net.URL("$base/file/$index?t=$tokenPart")
                                .openConnection() as java.net.HttpURLConnection
                            connection.connectTimeout = 10000; connection.readTimeout = 120000
                            // Ripresa dal punto raggiunto dentro questa parte del file.
                            connection.setRequestProperty("Range", "bytes=${start + already}-$end")
                            connection.setRequestProperty("Connection", "close")
                            val code = connection.responseCode
                            check(code == 206 || (already == 0L && code == 200)) { "HTTP $code" }
                            connection.inputStream.use { input ->
                                java.io.FileOutputStream(partFile, already > 0).use { output ->
                                    val buffer = ByteArray(1024 * 1024)
                                    while (true) { val read = input.read(buffer); if (read < 0) break
                                        output.write(buffer, 0, read); addDownloaded(read) }
                                }
                            }
                            if (partFile.length() < expected) throw java.io.IOException(
                                "Caduta temporanea parte ${part + 1}: ${partFile.length()}/$expected byte")
                        } catch (e: Exception) {
                            if (!sessionOpen || attempt >= MAX_FILE_ATTEMPTS) throw e
                            addLog("Ripresa automatica $name parte ${part + 1}: " +
                                "tentativo ${attempt + 1}/$MAX_FILE_ATTEMPTS da ${formatSize(partFile.length())}")
                            Thread.sleep(minOf(1000L * attempt, 5000L))
                        }
                    }
                    check(partFile.length() == expected) {
                        "Parte ${part + 1} non valida: ${partFile.length()}/$expected byte"
                    }
                }
            }.awaitAll()
        }
        // Dimensione finale verificata PRIMA di ricomporre e considerare il file completato.
        val assembledSize = partFiles.sumOf { it.length() }
        check(assembledSize == size) {
            "Dimensione finale non valida: $name · $assembledSize/$size byte"
        }
        // Ricomponi in Download senza ricaricare in memoria.
        val sequence = java.io.SequenceInputStream(java.util.Collections.enumeration(
            partFiles.map { java.io.FileInputStream(it) }))
        // saveStreamToDownloads conta di nuovo i byte: usa salvataggio diretto.
        saveStreamDirect(name, sequence)
        TurboCoordinator.complete(name, size)
        // APK/ZIP grande verificato (o file di un gruppo split, manifest incluso):
        // copia assemblata per installazione con checklist.
        val lower = name.lowercase()
        if (lower.endsWith(".apk") || lower.endsWith(".zip") ||
            splitGroupParts(name) != null) {
            val installCopy = File(appCtx.cacheDir,
                "install_" + name.replace(Regex("[^A-Za-z0-9._-]+"), "_"))
            installCopy.outputStream().use { output ->
                partFiles.forEach { part -> part.inputStream().use { it.copyTo(output) } }
            }
            queueAutoInstall(name, installCopy)
        }
        // Contatti/calendario grandi verificati: copia assemblata per import automatico.
        val base = name.substringAfterLast('/').lowercase()
        if (base == "contatti.vcf" || base == "calendario.ics") {
            val importCopy = File(appCtx.cacheDir, "import_$base")
            importCopy.outputStream().use { output ->
                partFiles.forEach { part -> part.inputStream().use { it.copyTo(output) } }
            }
            queueAutoImport(name, importCopy)
        }
        partFiles.forEach { it.delete() }
        partialFile(name, size).delete()
    }

    /** Salva un file ricevuto rispettando il percorso relativo per categoria.
     *  WhatsApp: con accesso a tutti i file va direttamente in
     *  Android/media/com.whatsapp/WhatsApp/... (vecchia maniera), con copia di
     *  sicurezza di un msgstore già presente; senza permesso va in
     *  Download/AllTheWayTransfer/WhatsApp/... con istruzioni. */
    private fun saveStreamDirect(name: String, input: InputStream) {
        val cleanPath = name.replace("\\", "/").trimStart('/')
            .split("/").filter { it.isNotBlank() && it != "." && it != ".." }.joinToString("/")
        val buffer = ByteArray(1024 * 1024)
        fun copyTo(output: OutputStream) {
            while (true) { val read = input.read(buffer); if (read < 0) break; output.write(buffer, 0, read) }
        }
        val whatsappRoot = when {
            cleanPath.startsWith("WhatsApp/") ->
                "Android/media/com.whatsapp/WhatsApp" to cleanPath.removePrefix("WhatsApp/")
            cleanPath.startsWith("WhatsAppBusiness/") ->
                "Android/media/com.whatsapp.w4b/WhatsApp Business" to cleanPath.removePrefix("WhatsAppBusiness/")
            else -> null
        }
        if (whatsappRoot != null && CategoryScanner.allFilesAccess()) {
            val (root, rest) = whatsappRoot
            val target = File(android.os.Environment.getExternalStorageDirectory(), "$root/$rest")
            target.parentFile?.mkdirs()
            if (target.exists() && target.name.startsWith("msgstore.db.crypt")) {
                val stamp = java.text.SimpleDateFormat("yyyyMMdd-HHmmss", java.util.Locale.US)
                    .format(java.util.Date())
                val backup = File(target.parentFile, target.name + ".backup-$stamp")
                if (target.renameTo(backup)) {
                    addLog("Copia di sicurezza del database WhatsApp esistente: ${backup.name}")
                    addReport("WhatsApp: database precedente salvato come ${backup.name}")
                }
            }
            FileOutputStream(target).use { copyTo(it) }
            whatsappResult.value = "✔ File WhatsApp collocati in $root " +
                "(Databases + Media). Ora apri WhatsApp sul nuovo telefono PRIMA di " +
                "configurarlo, verifica lo stesso numero e tocca Ripristina; inserisci " +
                "password/chiave di crittografia end-to-end se richiesta."
            addReport("✔ WhatsApp: $rest collocato in $root")
            return
        }
        if (whatsappRoot != null) {
            whatsappResult.value = "File WhatsApp salvati in Download/AllTheWayTransfer/" +
                cleanPath.substringBefore('/') + "/ perché manca il permesso " +
                "\"accesso a tutti i file\". Per il ripristino alla vecchia maniera: " +
                "concedi quel permesso e ripeti, oppure sposta a mano Databases e Media in " +
                "Android/media/com.whatsapp/WhatsApp/, poi apri WhatsApp, verifica lo " +
                "stesso numero e tocca Ripristina."
        }
        val dirPart = cleanPath.substringBeforeLast('/', "")
        val baseName = cleanPath.substringAfterLast('/')
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val relative = Environment.DIRECTORY_DOWNLOADS + "/AllTheWayTransfer" +
                if (dirPart.isBlank()) "" else "/$dirPart"
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, baseName)
                put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
                put(MediaStore.Downloads.RELATIVE_PATH, relative)
            }
            val uri = appCtx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                appCtx.contentResolver.openOutputStream(uri)?.use { copyTo(it) }
                addReport("✔ Ricevuto: $cleanPath")
                return
            }
        }
        val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
            "AllTheWayTransfer" + if (dirPart.isBlank()) "" else "/$dirPart")
        dir.mkdirs(); FileOutputStream(File(dir, baseName)).use { copyTo(it) }
        addReport("✔ Ricevuto: $cleanPath")
    }

    private fun releaseHotspotNetwork() = WifiJoiner.release()

    /** QR 1 (WIFI:...): collega questo telefono all'hotspot temporaneo dell'altro. */
    fun joinHotspot(ctx: Context, ssid: String, pass: String, sec: String = "wpa2") {
        sessionGeneration++; sessionOpen = true
        appCtx = ctx.applicationContext
        TransferService.start(ctx) // wake lock + Wi-Fi lock anche durante il collegamento
        running.value = true; progress.value = 0f; progressLabel.value = "Collegamento all'hotspot $ssid…"
        LanDiscovery.stopListen("collegamento hotspot avviato")
        updateLinkMode(LinkMode.HOTSPOT, "collegamento a $ssid in corso…")
        addLog("Mi collego a $ssid… conferma la finestra di sistema se compare")
        CoroutineScope(Dispatchers.IO).launch {
            val r = WifiJoiner.join(ctx, ssid, pass, WifiSec.parse(sec))
            updateLinkMode(if (r.ok) LinkMode.HOTSPOT else LinkMode.NONE,
                if (r.ok) "collegato a $ssid · in attesa del QR 2" else r.message)
            if (r.ok) addLog("Collegato all'hotspot $ssid") else addLog(r.message)
            progressLabel.value = if (r.ok) "✔ Collegato all'hotspot $ssid · ora inquadra il QR 2"
                else "✖ ${r.message}"
            running.value = false
            // Se collegato, servizio e lock restano attivi in attesa del QR 2 (downloadInApp
            // li riusa); se fallito, rilascia tutto subito.
            if (!r.ok) { sessionOpen = false; TransferService.stop(appCtx); releaseHotspotNetwork() }
        }
    }

    /** @param dropLink true = chiude anche hotspot / Wi-Fi Direct (pulsante Interrompi,
     *  chiusura schermata); false = solo riavvio, il collegamento resta per riprovare. */
    fun cancelDownload(dropLink: Boolean = true) {
        sessionOpen = false
        downloadJob?.cancel(); downloadJob = null
        if (dropLink) stop() else {
            if (active) closeServers()
            if (::appCtx.isInitialized) TransferService.stop(appCtx) // lock rilasciati in onDestroy
            releaseHotspotNetwork()
        }
        running.value = false; progressLabel.value = "✖ Trasferimento interrotto"
        addLog("Trasferimento interrotto dall'utente")
    }
    fun restartDownload(ctx: Context) {
        val url = lastSenderUrl ?: return
        cancelDownload(dropLink = false); downloadInApp(ctx, url, lastUseWifiDirect)
    }

    /** Chiusura completa della sessione: server, annuncio LAN, servizio (wake/Wi-Fi lock
     *  rilasciati nel suo onDestroy), rete hotspot agganciata, gruppo Wi-Fi Direct
     *  (ricerca, connessione e gruppo fermati da WifiDirect.disconnect, poi ricevitore
     *  deregistrato da WifiDirect.unregister) e hotspot locale. */
    fun stop() {
        sessionOpen = false
        closeServers()
        if (::appCtx.isInitialized) TransferService.stop(appCtx)
        releaseHotspotNetwork()
        WifiDirect.disconnect()
        if (::appCtx.isInitialized) WifiDirect.unregister(appCtx)
        LocalHotspot.stop()
    }

    /** Solo server HTTP/TCP e annuncio LAN, senza toccare collegamento e lock:
     *  usato da start() per riusare hotspot/gruppo già creati. */
    private fun closeServers() {
        active = false; running.value = false; url.value = null; LanDiscovery.stopAnnounce()
        runCatching { server?.close() }; server = null
        runCatching { fastServer?.close() }; fastServer = null
    }

    private fun addLog(line: String) { log.value = (log.value + line).takeLast(30) }

    private fun handle(client: Socket) {
        // Una disconnessione del ricevente non deve mai far crashare l'app.
        runCatching {
        client.use { socket ->
            runCatching { socket.tcpNoDelay = true; socket.sendBufferSize = 1024 * 1024; socket.receiveBufferSize = 1024 * 1024 }
            val input = BufferedInputStream(socket.getInputStream(), 256 * 1024)
            val output = java.io.BufferedOutputStream(socket.getOutputStream(), 1024 * 1024)
            val header = readHeader(input) ?: return
            val lines = header.split("\r\n")
            val request = lines.firstOrNull().orEmpty().split(" ")
            val method = request.getOrNull(0).orEmpty(); val path = request.getOrNull(1).orEmpty()
            if (!path.contains("t=$token") && !path.startsWith("/file/")) {
                respond(output, 403, "text/plain", "Token non valido".toByteArray()); return
            }
            when {
                method == "GET" && path.startsWith("/manifest") -> respond(output, 200, "application/json",
                    org.json.JSONArray().apply { shared.forEach { f -> put(org.json.JSONObject()
                        .put("name", f.name).put("size", f.size)) } }.toString().toByteArray())
                method == "GET" && path.startsWith("/all.zip") -> serveZip(output)
                method == "GET" && path.startsWith("/file/") -> serveFile(path, output, lines)
                method == "GET" -> respond(output, 200, "text/html; charset=utf-8", page().toByteArray())
                method == "POST" -> receiveUpload(lines, input, output)
                else -> respond(output, 405, "text/plain", "Metodo non supportato".toByteArray())
            }
            runCatching { output.flush() }
        }
        }.onFailure {
            addLog("Connessione interrotta dal ricevente: ${it.message}")
            com.davide.allthewaytransfer.AppLog.error("Trasferimento", "Connessione interrotta: ${it.message}")
        }
    }

    private fun readHeader(input: InputStream): String? {
        val bytes = mutableListOf<Byte>(); var matched = 0
        val end = byteArrayOf(13, 10, 13, 10)
        while (bytes.size < 65536) {
            val b = input.read(); if (b < 0) return null
            bytes.add(b.toByte())
            matched = if (b.toByte() == end[matched]) matched + 1 else if (b.toByte() == end[0]) 1 else 0
            if (matched == 4) return String(bytes.toByteArray(), Charsets.UTF_8)
        }
        return null
    }

    private fun page(): String {
        val zipButton = if (shared.size > 1)
            "<p><a href=\"/all.zip?t=$token\" download style=\"display:block;padding:18px;background:#315ce8;color:white;text-align:center;border-radius:14px;font-size:20px\">⬇ Scarica tutto in un unico ZIP (${shared.size} file)</a></p>" else ""
        val downloads = zipButton + shared.mapIndexed { i, f ->
            "<p><a href=\"/file/$i?t=$token\" download>⬇ ${escape(f.name)} (${formatSize(f.size)})</a></p>"
        }.joinToString("")
        return """<!doctype html><html lang="it"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>Guided Debloat · Trasferimento locale</title>
<body style="font-family:sans-serif;max-width:640px;margin:32px auto;padding:20px">
<h1>Trasferimento locale</h1><p>Stessa rete Wi-Fi, nessuna pubblicità, nessun cloud.</p>
$downloads
<h2>Invia file a questo telefono</h2>
<form method="post" enctype="multipart/form-data" action="/?t=$token">
<input type="file" name="files" multiple style="width:100%;padding:16px">
<button style="width:100%;padding:16px;font-size:18px">Invia</button></form></body></html>"""
    }

    private fun serveFile(path: String, output: OutputStream, requestLines: List<String> = emptyList()) {
        val index = path.substringAfter("/file/").substringBefore("?").toIntOrNull()
        val file = index?.let { shared.getOrNull(it) } ?: run {
            respond(output, 404, "text/plain", "File non trovato".toByteArray()); return
        }
        val rangeHeader = requestLines.firstOrNull { it.startsWith("Range:", true) }
            ?.substringAfter(":")?.trim()
        var start = 0L; var end = file.size - 1
        if (rangeHeader != null && rangeHeader.startsWith("bytes=")) {
            val parts = rangeHeader.removePrefix("bytes=").split("-")
            start = parts.getOrNull(0)?.toLongOrNull() ?: 0L
            end = parts.getOrNull(1)?.toLongOrNull() ?: end
            end = minOf(end, file.size - 1)
        }
        val length = (end - start + 1).coerceAtLeast(0)
        val status = if (rangeHeader == null) "200 OK" else "206 Partial Content"
        val header = "HTTP/1.1 $status\r\nContent-Type: application/octet-stream\r\n" +
            "Accept-Ranges: bytes\r\n" +
            (if (rangeHeader == null) "" else "Content-Range: bytes $start-$end/${file.size}\r\n") +
            "Content-Disposition: attachment; filename=\"${file.name.replace("\"", "")}\"\r\n" +
            "Content-Length: $length\r\nConnection: close\r\n\r\n"
        output.write(header.toByteArray())
        appCtx.contentResolver.openInputStream(file.uri)?.use { input ->
            var skipped = 0L
            while (skipped < start) { val n = input.skip(start - skipped); if (n <= 0) break; skipped += n }
            countingCopyLimited(input, output, length)
        }
        output.flush(); if (rangeHeader == null) addLog("Inviato: ${file.name}")
    }

    private fun serveZip(output: OutputStream) {
        val header = "HTTP/1.1 200 OK\r\nContent-Type: application/zip\r\n" +
            "Content-Disposition: attachment; filename=\"allthewaytransfer-trasferimento.zip\"\r\n" +
            "Connection: close\r\n\r\n"
        output.write(header.toByteArray())
        val used = mutableSetOf<String>()
        java.util.zip.ZipOutputStream(output).use { zip ->
            shared.forEach { file ->
                var name = file.name; var n = 1
                while (!used.add(name)) { name = "${file.name.substringBeforeLast('.')}-${n++}.${file.name.substringAfterLast('.', "")}" }
                zip.putNextEntry(java.util.zip.ZipEntry(name))
                appCtx.contentResolver.openInputStream(file.uri)?.use { countingCopy(it, zip) }
                zip.closeEntry()
            }
        }
        addLog("Inviato ZIP con ${shared.size} file")
    }

    private fun countingCopyLimited(input: InputStream, output: OutputStream, limit: Long) {
        val buffer = ByteArray(1024 * 1024); var remaining = limit
        while (remaining > 0) {
            val read = input.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
            if (read < 0) break
            output.write(buffer, 0, read); remaining -= read
        }
    }

    private fun countingCopy(input: InputStream, output: OutputStream) {
        val buffer = ByteArray(1024 * 1024)
        var lastUi = 0L
        while (true) {
            val read = input.read(buffer); if (read < 0) break
            output.write(buffer, 0, read)
            sentBytes += read
            val now = System.currentTimeMillis()
            if (totalBytes > 0 && now - lastUi > 250) { lastUi = now
                progress.value = (sentBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
                val elapsed = (System.currentTimeMillis() - transferStart).coerceAtLeast(1)
                val speed = sentBytes * 1000 / elapsed
                val eta = if (speed > 0) (totalBytes - sentBytes) / speed else 0
                progressLabel.value = "${formatSize(sentBytes)} / ${formatSize(totalBytes)} · ${formatSize(speed)}/s · circa ${eta}s"
            }
        }
    }

    private fun receiveUpload(headers: List<String>, input: InputStream, output: OutputStream) {
        val contentType = headers.firstOrNull { it.lowercase().startsWith("content-type:") }.orEmpty()
        val boundary = contentType.substringAfter("boundary=").trim()
        val length = headers.firstOrNull { it.lowercase().startsWith("content-length:") }
            ?.substringAfter(":")?.trim()?.toLongOrNull() ?: 0L
        if (boundary.isBlank() || length <= 0) {
            respond(output, 400, "text/plain", "Upload non valido".toByteArray()); return
        }
        val body = input.readNBytesCompat(length.toInt())
        val marker = "--$boundary".toByteArray()
        var pos = indexOf(body, marker, 0); var saved = 0
        while (pos >= 0) {
            val headerEnd = indexOf(body, "\r\n\r\n".toByteArray(), pos)
            if (headerEnd < 0) break
            val partHeader = String(body, pos, headerEnd - pos, Charsets.UTF_8)
            val dataStart = headerEnd + 4
            val next = indexOf(body, marker, dataStart)
            if (next < 0) break
            val dataEnd = if (next >= 2 && body[next - 2] == 13.toByte()) next - 2 else next
            val filename = Regex("filename=\"([^\"]*)\"").find(partHeader)?.groupValues?.get(1).orEmpty()
            if (filename.isNotBlank() && dataEnd > dataStart) {
                val clean = File(URLDecoder.decode(filename, "UTF-8")).name
                val data = body.copyOfRange(dataStart, dataEnd)
                saveToDownloads(clean, data)
                saved++; addLog("Ricevuto: $clean (${formatSize(data.size.toLong())})")
                maybeAutoInstall(clean, data)
                val base = clean.lowercase()
                if (base == "contatti.vcf" || base == "calendario.ics") {
                    val importCopy = File(appCtx.cacheDir, "import_$base")
                    importCopy.writeBytes(data)
                    queueAutoImport(clean, importCopy)
                }
            }
            pos = next
            if (pos + marker.size + 2 <= body.size && body[pos + marker.size] == '-'.code.toByte()) break
        }
        respond(output, 200, "text/html; charset=utf-8",
            "<h1>✅ $saved file ricevuti</h1><p>Salvati in Download/AllTheWayTransfer.</p>".toByteArray())
    }

    private fun maybeAutoInstall(name: String, data: ByteArray) {
        val lower = name.lowercase()
        if (!lower.endsWith(".apk") && !lower.endsWith(".zip")) return
        val installCopy = File(appCtx.cacheDir,
            "install_" + name.replace(Regex("[^A-Za-z0-9._-]+"), "_"))
        installCopy.writeBytes(data)
        queueAutoInstall(name, installCopy)
    }

    @Synchronized private fun addDownloaded(bytes: Int) {
        sentBytes += bytes
        val now = System.currentTimeMillis()
        if (totalBytes > 0 && now - lastProgressUi > 250) {
            lastProgressUi = now
            progress.value = (sentBytes.toFloat() / totalBytes).coerceIn(0f, 1f)
            val elapsed = (now - transferStart).coerceAtLeast(1)
            val speed = sentBytes * 1000 / elapsed
            val eta = if (speed > 0) (totalBytes - sentBytes) / speed else 0
            progressLabel.value = "${formatSize(sentBytes)} / ${formatSize(totalBytes)} · ${formatSize(speed)}/s · circa ${eta}s"
        }
    }
    private var lastProgressUi = 0L

    private fun saveStreamToDownloads(name: String, input: InputStream) {
        // Conta i byte e salva con percorso per categoria.
        val counting = object : java.io.FilterInputStream(input) {
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                val r = super.read(b, off, len); if (r > 0) addDownloaded(r); return r
            }
        }
        saveStreamDirect(name, counting)
    }

    private fun saveToDownloads(name: String, data: ByteArray) =
        saveStreamDirect(name, data.inputStream())

    private fun respond(output: OutputStream, code: Int, type: String, body: ByteArray) {
        output.write("HTTP/1.1 $code OK\r\nContent-Type: $type\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n".toByteArray())
        output.write(body); output.flush()
    }
    private fun indexOf(data: ByteArray, needle: ByteArray, from: Int): Int {
        outer@ for (i in from..data.size - needle.size) {
            for (j in needle.indices) if (data[i + j] != needle[j]) continue@outer
            return i
        }
        return -1
    }
    private fun InputStream.readNBytesCompat(n: Int): ByteArray {
        val out = ByteArray(n); var read = 0
        while (read < n) { val r = read(out, read, n - read); if (r < 0) break; read += r }
        return if (read == n) out else out.copyOf(read)
    }
    private fun escape(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    fun formatSize(size: Long): String = when {
        size >= 1_000_000_000 -> "%.1f GB".format(size / 1e9)
        size >= 1_000_000 -> "%.1f MB".format(size / 1e6)
        size >= 1_000 -> "%.1f KB".format(size / 1e3)
        else -> "$size B"
    }
    fun describe(ctx: Context, uri: Uri): SharedFile {
        var name = "file"; var size = 0L
        ctx.contentResolver.query(uri, null, null, null, null)?.use { c ->
            if (c.moveToFirst()) {
                val ni = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val si = c.getColumnIndex(OpenableColumns.SIZE)
                if (ni >= 0) name = c.getString(ni) ?: name
                if (si >= 0) size = c.getLong(si)
            }
        }
        return SharedFile(uri, name, size)
    }
}
