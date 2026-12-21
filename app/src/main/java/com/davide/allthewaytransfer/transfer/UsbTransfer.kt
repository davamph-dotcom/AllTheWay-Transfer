package com.davide.allthewaytransfer.transfer

import android.Manifest
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.mtp.MtpDevice
import android.os.Build
import android.os.Environment
import androidx.core.content.ContextCompat
import com.davide.allthewaytransfer.AppLog
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Coordinamento "turbo" Wi-Fi + USB.
 *
 * Chiave = nome file + dimensione. Il canale che prenota per primo un file
 * lo trasferisce; l'altro lo salta (USB) oppure lo aspetta e lo considera
 * già ricevuto (Wi-Fi), senza duplicati e senza scrivere sullo stesso file.
 * I completamenti USB sono registrati anche in un manifest su disco
 * (Download/AllTheWayTransfer/USB/turbo-manifest.tsv) per le sessioni dopo.
 */
object TurboCoordinator {
    private val claims = mutableMapOf<String, String>() // chiave -> canale
    private val completed = mutableSetOf<String>()

    fun key(name: String, size: Long): String =
        name.substringAfterLast('/').lowercase(Locale.ROOT) + "|" + size

    /** true se [channel] ha prenotato il file (o lo aveva già prenotato). */
    @Synchronized fun claim(name: String, size: Long, channel: String): Boolean {
        val k = key(name, size)
        if (k in completed) return false
        val owner = claims[k]
        if (owner != null && owner != channel) return false
        claims[k] = channel
        return true
    }

    @Synchronized fun owner(name: String, size: Long): String? = claims[key(name, size)]

    @Synchronized fun isCompleted(name: String, size: Long): Boolean =
        key(name, size) in completed

    @Synchronized fun complete(name: String, size: Long) {
        val k = key(name, size)
        claims.remove(k)
        completed += k
    }

    @Synchronized fun release(name: String, size: Long, channel: String) {
        val k = key(name, size)
        if (claims[k] == channel) claims.remove(k)
    }

    /** Carica i completamenti registrati nelle sessioni USB precedenti. */
    @Synchronized fun loadManifest(ctx: Context) {
        runCatching {
            val manifest = File(usbRoot(), "turbo-manifest.tsv")
            if (!manifest.exists()) return
            manifest.readLines().forEach { line ->
                val parts = line.split("\t")
                if (parts.size >= 2) {
                    val size = parts[1].toLongOrNull() ?: return@forEach
                    // Conta solo se il file è ancora davvero presente.
                    val dest = File(usbRoot(), parts.getOrNull(2).orEmpty())
                    if (dest.exists() && dest.length() == size) {
                        completed += key(parts[0], size)
                    }
                }
            }
        }
    }

    @Synchronized fun appendManifest(name: String, size: Long, relativeDest: String) {
        runCatching {
            val root = usbRoot().apply { mkdirs() }
            File(root, "turbo-manifest.tsv").appendText(
                "${name.replace("\t", " ")}\t$size\t$relativeDest\n")
        }
    }

    fun usbRoot(): File = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS),
        "AllTheWayTransfer/USB",
    )
}

/**
 * Importazione via cavo USB/OTG da un altro telefono in modalità MTP
 * (Trasferimento file). Questo telefono fa da host USB: è il ruolo del
 * telefono NUOVO (es. TCL 50 NXTPAPER) che riceve; il telefono VECCHIO
 * (es. Galaxy J6+) va impostato su "Trasferimento file". Se il nuovo non
 * supporta host OTG si invertono i ruoli, dichiarato in interfaccia.
 * Funzione portata da GuidedDebloat (UsbTransfer.kt) e adattata: categorie,
 * progresso byte/MB/s/ETA, salto già presenti, verifica finale, turbo.
 */
/**
 * Stato cavo di un dispositivo USB collegato, distinto per interfaccia:
 * MTP (Trasferimento file) e Debug USB (ADB) sono interfacce diverse dello
 * stesso telefono e possono essere presenti insieme o da sole.
 */
data class CableDeviceInfo(
    val name: String,
    val manufacturer: String?,
    val mtp: Boolean,
    val adb: Boolean,
    val interfacesLabel: String,
)

object UsbTransfer {
    val status = MutableStateFlow<String?>(null)
    val log = MutableStateFlow<List<String>>(emptyList())
    val progress = MutableStateFlow(0f)
    val progressLabel = MutableStateFlow<String?>(null)
    val running = MutableStateFlow(false)
    val devicesLabel = MutableStateFlow<String?>(null)
    /** Dispositivi cavo con stato MTP/ADB distinto, per la sezione cavo. */
    val cableDevices = MutableStateFlow<List<CableDeviceInfo>>(emptyList())
    val cableHostSupported = MutableStateFlow<Boolean?>(null)

    /** Comando ufficiale Shizuku (v11.2.0+) da eseguire su PC via adb.
     *  Verificato sulla documentazione ufficiale shizuku.rikka.app/guide/setup.
     *  Questa app NON lo esegue: vedi nota in interfaccia. */
    const val SHIZUKU_PC_COMMAND =
        "adb shell sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh"

    /** Interfaccia ADB: classe vendor-specific 0xFF, sottoclasse 0x42, protocollo 0x01. */
    fun isAdbInterface(interfaceClass: Int, interfaceSubclass: Int, interfaceProtocol: Int): Boolean =
        interfaceClass == 0xFF && interfaceSubclass == 0x42 && interfaceProtocol == 0x01

    /** Interfaccia MTP/PTP: classe 6 (still image), sottoclasse 1, protocollo 1,
     *  oppure nome interfaccia MTP/PTP dichiarato dal dispositivo. */
    fun isMtpInterface(
        interfaceClass: Int, interfaceSubclass: Int, interfaceProtocol: Int, name: String?,
    ): Boolean =
        (interfaceClass == 6 && interfaceSubclass == 1 && interfaceProtocol == 1) ||
            (name != null && (name.contains("mtp", ignoreCase = true) ||
                name.contains("ptp", ignoreCase = true)))

    /** Classifica un dispositivo dalle sue interfacce. Solo descrittori USB:
     *  nessun permesso richiesto, nessuna apertura, nessun seriale letto/loggato. */
    fun describeDevice(device: UsbDevice): CableDeviceInfo {
        var mtp = false
        var adb = false
        val parts = mutableListOf<String>()
        for (i in 0 until device.interfaceCount) {
            val intf = runCatching { device.getInterface(i) }.getOrNull() ?: continue
            val cls = intf.interfaceClass
            val sub = intf.interfaceSubclass
            val proto = intf.interfaceProtocol
            // getName() è API 21+: sicuro da minSdk 26, anche su Android 8.1.
            val name = runCatching { intf.name }.getOrNull()
            if (isAdbInterface(cls, sub, proto)) adb = true
            if (isMtpInterface(cls, sub, proto, name)) mtp = true
            parts += "#$i classe 0x%02X sottoclasse 0x%02X protocollo 0x%02X".format(cls, sub, proto) +
                (name?.takeIf { it.isNotBlank() }?.let { " ($it)" } ?: "")
        }
        return CableDeviceInfo(
            name = runCatching { device.productName }.getOrNull()?.takeIf { it.isNotBlank() }
                ?: device.deviceName,
            manufacturer = runCatching { device.manufacturerName }.getOrNull()
                ?.takeIf { it.isNotBlank() },
            mtp = mtp,
            adb = adb,
            interfacesLabel = if (parts.isEmpty()) "nessuna interfaccia dichiarata"
                else parts.joinToString(" · "),
        )
    }
    private const val ACTION_PERMISSION = "com.davide.allthewaytransfer.USB_PERMISSION"
    private var receiver: BroadcastReceiver? = null
    @Volatile private var cancelRequested = false

    private fun addLog(line: String) {
        log.value = (log.value + line).takeLast(30)
        AppLog.info("USB", line)
    }

    fun hostSupported(ctx: Context): Boolean =
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_USB_HOST)

    fun connectedDevices(ctx: Context): List<UsbDevice> {
        val manager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
            ?: return emptyList()
        return runCatching { manager.deviceList.values.toList() }.getOrDefault(emptyList())
    }

    /** Aggiorna l'elenco dispositivi mostrato in interfaccia, con stato
     *  MTP e Debug USB (ADB) distinti per ogni dispositivo. */
    fun refreshDevices(ctx: Context) {
        val host = hostSupported(ctx)
        cableHostSupported.value = host
        if (!host) {
            cableDevices.value = emptyList()
            devicesLabel.value = "Questo telefono non dichiara supporto host USB/OTG: " +
                "prova a invertire i ruoli (host = telefono con OTG, altro = Trasferimento file)"
            return
        }
        val infos = connectedDevices(ctx).map { describeDevice(it) }
        cableDevices.value = infos
        devicesLabel.value = if (infos.isEmpty())
            "Nessun dispositivo USB rilevato: collega il cavo OTG e imposta l'altro " +
                "telefono su Trasferimento file (MTP), sbloccato"
        else infos.joinToString("\n") { info ->
            "USB rilevato: ${info.name}" +
                (info.manufacturer?.let { " · $it" } ?: "") +
                " · MTP: ${if (info.mtp) "sì" else "no"}" +
                " · Debug USB (ADB): ${if (info.adb) "rilevato" else "non rilevato"}"
        }
        infos.forEach { info ->
            AppLog.info("USB", "Cavo: ${info.name} · MTP=${if (info.mtp) "sì" else "no"} · " +
                "ADB=${if (info.adb) "rilevato" else "non rilevato"} · interfacce: ${info.interfacesLabel}")
        }
    }

    fun cancel() {
        cancelRequested = true
        status.value = "Interruzione importazione USB richiesta…"
    }

    fun importFromFirstDevice(ctx: Context) {
        if (running.value) {
            status.value = "Importazione USB già in corso"
            return
        }
        if (!hostSupported(ctx)) {
            status.value = "Host USB/OTG non supportato su questo telefono: inverti i ruoli " +
                "(l'altro telefono fa da host, questo va su Trasferimento file)"
            return
        }
        // Android 8/9: scrivere in Download pubblico richiede il permesso classico.
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.WRITE_EXTERNAL_STORAGE) !=
            PackageManager.PERMISSION_GRANTED) {
            status.value = "Su Android 8/9 serve prima il permesso di scrittura file: " +
                "tocca «Concedi permessi» in Invia, poi riprova"
            return
        }
        val manager = ctx.getSystemService(Context.USB_SERVICE) as? UsbManager
        if (manager == null) {
            status.value = "Servizio USB non disponibile su questo telefono"
            return
        }
        val allDevices = manager.deviceList.values.toList()
        // Preferisci un dispositivo con interfaccia MTP: il solo Debug USB
        // (ADB) non trasporta file con questa funzione.
        val device = allDevices.firstOrNull { describeDevice(it).mtp }
            ?: allDevices.firstOrNull()
        if (device != null && !describeDevice(device).mtp) {
            val info = describeDevice(device)
            status.value = if (info.adb)
                "Debug USB (ADB) rilevato su ${info.name}, ma Trasferimento file (MTP) no: " +
                    "sull'altro telefono apri la notifica USB e scegli «Trasferimento file», " +
                    "poi tocca di nuovo «Importa via cavo». Il Debug USB da solo non copia i file."
            else
                "Dispositivo USB rilevato (${info.name}) senza interfaccia MTP né Debug USB: " +
                    "sull'altro telefono scegli «Trasferimento file» nella notifica USB e sbloccalo"
            refreshDevices(ctx)
            return
        }
        if (device == null) {
            status.value = "Nessun dispositivo USB rilevato: collega il cavo OTG e imposta " +
                "l'altro telefono su Trasferimento file (MTP), sbloccato"
            refreshDevices(ctx)
            return
        }
        if (!manager.hasPermission(device)) {
            status.value = "Richiesta permesso USB per ${device.productName ?: device.deviceName}…"
            registerReceiver(ctx, manager, device)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0
            val intent = PendingIntent.getBroadcast(
                ctx, 0, Intent(ACTION_PERMISSION).setPackage(ctx.packageName), flags)
            manager.requestPermission(device, intent)
            return
        }
        importDevice(ctx, manager, device)
    }

    private fun registerReceiver(ctx: Context, manager: UsbManager, device: UsbDevice) {
        receiver?.let { runCatching { ctx.unregisterReceiver(it) } }
        receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                if (intent.action == ACTION_PERMISSION) {
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted) importDevice(context, manager, device)
                    else status.value = "Permesso USB negato: riprova e accetta la richiesta"
                }
            }
        }
        val filter = IntentFilter(ACTION_PERMISSION)
        if (Build.VERSION.SDK_INT >= 33) {
            ctx.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            ctx.registerReceiver(receiver, filter)
        }
    }

    private data class MtpEntry(
        val handle: Int, val name: String, val size: Long, val category: String,
    )

    private fun categoryOf(name: String): String? {
        val ext = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return when (ext) {
            "jpg", "jpeg", "png", "webp", "gif", "heic", "heif", "bmp" -> "Foto"
            "mp4", "mov", "mkv", "avi", "webm", "3gp" -> "Video"
            "mp3", "ogg", "opus", "m4a", "aac", "wav", "flac" -> "Audio"
            "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods",
                "zip", "rar", "7z", "csv", "epub", "txt", "md" -> "Documenti"
            "vcf" -> "Contatti"
            "ics" -> "Calendario"
            "apk" -> "Applicazioni"
            "crypt14", "crypt15" -> "WhatsApp"
            else -> null
        }
    }

    private fun importDevice(ctx: Context, manager: UsbManager, device: UsbDevice) {
        if (running.value) return
        running.value = true
        cancelRequested = false
        status.value = "Lettura dispositivo USB ${device.productName ?: device.deviceName}…"
        progress.value = 0f
        progressLabel.value = "USB: scansione oggetti MTP…"
        thread(isDaemon = true, name = "usb-mtp-import") {
            var connection: android.hardware.usb.UsbDeviceConnection? = null
            var mtp: MtpDevice? = null
            try {
                TurboCoordinator.loadManifest(ctx)
                connection = manager.openDevice(device)
                if (connection == null) {
                    status.value = "Impossibile aprire il dispositivo USB: ricollega il cavo e riprova"
                    return@thread
                }
                mtp = MtpDevice(device)
                if (!mtp.open(connection)) {
                    status.value = "MTP non disponibile: sull'altro telefono scegli " +
                        "Trasferimento file (non solo ricarica) e sbloccalo"
                    return@thread
                }
                val root = TurboCoordinator.usbRoot().apply { mkdirs() }
                // Prima scansione completa: totale byte reale per progresso/ETA.
                val entries = mutableListOf<MtpEntry>()
                val storageIds = mtp.storageIds ?: intArrayOf()
                addLog("Archivi USB trovati: ${storageIds.size}")
                storageIds.forEach { storageId ->
                    collectEntries(mtp, storageId, 0, 0, entries)
                }
                val totalBytes = entries.sumOf { it.size }
                addLog("Oggetti importabili: ${entries.size} · ${LocalTransfer.formatSize(totalBytes)}")
                if (entries.isEmpty()) {
                    status.value = "Nessun file importabile trovato via USB: controlla che " +
                        "l'altro telefono sia su Trasferimento file e sbloccato"
                    progressLabel.value = null
                    return@thread
                }
                var imported = 0
                var skippedPresent = 0
                var skippedTurbo = 0
                var failed = 0
                var doneBytes = 0L
                var importedBytes = 0L
                val start = System.currentTimeMillis()
                for (entry in entries) {
                    if (cancelRequested) {
                        status.value = "Importazione USB interrotta: $imported file importati, " +
                            "gli altri restano sul telefono di origine"
                        break
                    }
                    val categoryDir = File(root, entry.category).apply { mkdirs() }
                    val safeName = File(entry.name).name
                    var dest = File(categoryDir, safeName)
                    // Già presente stessa dimensione (anche da Wi-Fi/turbo): salta.
                    if (TurboCoordinator.isCompleted(entry.name, entry.size) ||
                        (dest.exists() && dest.length() == entry.size)) {
                        skippedPresent++
                        doneBytes += entry.size
                        TurboCoordinator.complete(entry.name, entry.size)
                        updateProgress(doneBytes, totalBytes, importedBytes, start,
                            imported, skippedPresent + skippedTurbo, entries.size)
                        continue
                    }
                    // Prenotato dal Wi-Fi: lo consegna lui, niente duplicato.
                    if (!TurboCoordinator.claim(entry.name, entry.size, "usb")) {
                        skippedTurbo++
                        doneBytes += entry.size
                        addLog("Turbo: ${entry.name} già in arrivo via Wi-Fi, salto USB")
                        updateProgress(doneBytes, totalBytes, importedBytes, start,
                            imported, skippedPresent + skippedTurbo, entries.size)
                        continue
                    }
                    // Nome occupato da file diverso: suffisso, mai sovrascrivere.
                    if (dest.exists()) {
                        val base = safeName.substringBeforeLast('.')
                        val ext = safeName.substringAfterLast('.', "")
                        var n = 2
                        while (dest.exists()) {
                            dest = File(categoryDir,
                                if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext")
                            n++
                        }
                    }
                    val partial = File(categoryDir, dest.name + ".part")
                    partial.delete()
                    val ok = runCatching { mtp.importFile(entry.handle, partial.absolutePath) }
                        .getOrDefault(false)
                    // Verifica finale dimensione prima di considerare il file fatto.
                    if (ok && partial.exists() && partial.length() == entry.size) {
                        if (partial.renameTo(dest)) {
                            imported++
                            importedBytes += entry.size
                            TurboCoordinator.complete(entry.name, entry.size)
                            TurboCoordinator.appendManifest(
                                entry.name, entry.size, "${entry.category}/${dest.name}")
                            addLog("Importato via USB: ${entry.category}/${dest.name} · " +
                                LocalTransfer.formatSize(entry.size))
                        } else {
                            failed++
                            partial.delete()
                            TurboCoordinator.release(entry.name, entry.size, "usb")
                            addLog("✖ USB: impossibile finalizzare ${entry.name}")
                        }
                    } else {
                        failed++
                        partial.delete()
                        TurboCoordinator.release(entry.name, entry.size, "usb")
                        addLog("✖ USB: ${entry.name} non importato o dimensione diversa " +
                            "(${partial.length()}/${entry.size} byte)")
                    }
                    doneBytes += entry.size
                    updateProgress(doneBytes, totalBytes, importedBytes, start,
                        imported, skippedPresent + skippedTurbo, entries.size)
                }
                if (!cancelRequested) {
                    progress.value = 1f
                    val seconds = (System.currentTimeMillis() - start).coerceAtLeast(1) / 1000.0
                    val average = if (importedBytes > 0)
                        " · media ${"%.1f".format(Locale.US, importedBytes / 1e6 / seconds)} MB/s"
                    else ""
                    status.value = "Importazione USB completata: $imported file" +
                        " · ${LocalTransfer.formatSize(importedBytes)}$average" +
                        " · $skippedPresent già presenti saltati" +
                        (if (skippedTurbo > 0) " · $skippedTurbo lasciati al Wi-Fi (turbo)" else "") +
                        (if (failed > 0) " · $failed falliti (vedi log)" else "") +
                        " · in Download/AllTheWayTransfer/USB per categoria"
                    progressLabel.value = status.value
                }
            } catch (e: Exception) {
                status.value = "Errore USB/MTP: ${e.message ?: e.javaClass.simpleName}"
                addLog("✖ Errore USB/MTP: ${e.javaClass.simpleName}: ${e.message}")
            } finally {
                runCatching { mtp?.close() }
                runCatching { connection?.close() }
                running.value = false
            }
        }
    }

    private fun updateProgress(
        doneBytes: Long, totalBytes: Long, importedBytes: Long, start: Long,
        imported: Int, skipped: Int, totalFiles: Int,
    ) {
        progress.value = if (totalBytes > 0)
            (doneBytes.toFloat() / totalBytes).coerceIn(0f, 1f) else 0f
        val elapsed = (System.currentTimeMillis() - start).coerceAtLeast(1) / 1000.0
        val speed = importedBytes / 1e6 / elapsed
        val remaining = (totalBytes - doneBytes).coerceAtLeast(0)
        val eta = if (speed > 0.05) {
            val etaSeconds = (remaining / 1e6 / speed).toLong()
            " · mancano ~${etaSeconds / 60}:${"%02d".format(etaSeconds % 60)}"
        } else ""
        progressLabel.value = "USB: ${LocalTransfer.formatSize(doneBytes)} / " +
            "${LocalTransfer.formatSize(totalBytes)} · $imported importati, $skipped saltati" +
            " · ${"%.1f".format(Locale.US, speed)} MB/s$eta"
    }

    private fun collectEntries(
        mtp: MtpDevice, storageId: Int, parent: Int, depth: Int,
        out: MutableList<MtpEntry>,
    ) {
        if (depth > 8 || out.size > 30000 || cancelRequested) return
        val handles = runCatching { mtp.getObjectHandles(storageId, 0, parent) }
            .getOrNull()?.toList().orEmpty()
        handles.forEach { handle ->
            val info = runCatching { mtp.getObjectInfo(handle) }.getOrNull()
                ?: return@forEach
            if (info.format == 0x3001) { // cartella MTP
                collectEntries(mtp, storageId, handle, depth + 1, out)
            } else {
                val name = info.name ?: return@forEach
                val category = categoryOf(name) ?: return@forEach
                // compressedSize è Int in MtpObjectInfo: file >2 GB possono
                // risultare negativi su alcuni dispositivi, dichiarati nel log.
                val size = info.compressedSize.toLong() and 0xFFFFFFFFL
                if (size <= 0L) return@forEach
                out += MtpEntry(handle, name, size, category)
            }
        }
    }
}
