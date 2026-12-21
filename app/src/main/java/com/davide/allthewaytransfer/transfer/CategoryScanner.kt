package com.davide.allthewaytransfer.transfer

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.CalendarContract
import android.provider.CallLog
import android.provider.MediaStore
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import java.io.File

data class TransferCategory(
    val id: String,
    val title: String,
    val files: List<SharedFile>,
    val note: String? = null,
    val permissionMissing: Boolean = false,
) {
    val totalBytes: Long get() = files.sumOf { it.size }
}

/** Scansione reale delle categorie sul telefono mittente.
 *  Ogni categoria parte preselezionata in UI; qui si contano elementi e byte.
 *  Permesso mancante = riga segnalata e saltata, senza bloccare il resto. */
object CategoryScanner {

    fun hasPermission(ctx: Context, permission: String): Boolean =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    /** isExternalStorageManager esiste da API 30: su Android 8/9 (J6+ API 27)
     *  chiamarla senza guardia chiudeva l'app all'avvio (scansione iniziale).
     *  Prima di API 30 l'accesso legacy con READ_EXTERNAL_STORAGE basta. */
    fun allFilesAccess(): Boolean =
        android.os.Build.VERSION.SDK_INT < 30 || Environment.isExternalStorageManager()

    fun scan(ctx: Context): List<TransferCategory> {
        val categories = mutableListOf<TransferCategory>()
        categories += mediaCategory(ctx, "foto", "Foto",
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, "Foto", Manifest.permission.READ_MEDIA_IMAGES)
        categories += mediaCategory(ctx, "video", "Video",
            MediaStore.Video.Media.EXTERNAL_CONTENT_URI, "Video", Manifest.permission.READ_MEDIA_VIDEO)
        categories += mediaCategory(ctx, "audio", "Audio e registrazioni",
            MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, "Audio", Manifest.permission.READ_MEDIA_AUDIO)
        categories += documentsCategory(ctx)
        categories += contactsCategory(ctx)
        categories += calendarCategory(ctx)
        categories += smsCategory(ctx)
        categories += callLogCategory(ctx)
        categories += appsCategory(ctx)
        categories += whatsappCategory(ctx)
        categories += notesCategory(ctx)
        return categories
    }

    private fun mediaCategory(
        ctx: Context, id: String, title: String, collection: Uri,
        folder: String, permission: String,
    ): TransferCategory {
        val legacy = android.os.Build.VERSION.SDK_INT <= 32 &&
            hasPermission(ctx, Manifest.permission.READ_EXTERNAL_STORAGE)
        if (!hasPermission(ctx, permission) && !legacy) {
            return TransferCategory(id, title, emptyList(),
                "Permesso non concesso: tocca «Concedi permessi» oppure deseleziona.", true)
        }
        val files = runCatching {
            val projection = arrayOf(
                MediaStore.MediaColumns._ID,
                MediaStore.MediaColumns.DISPLAY_NAME,
                MediaStore.MediaColumns.SIZE,
            )
            val result = mutableListOf<SharedFile>()
            ctx.contentResolver.query(collection, projection, null, null,
                MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { c ->
                val idCol = c.getColumnIndexOrThrow(projection[0])
                val nameCol = c.getColumnIndexOrThrow(projection[1])
                val sizeCol = c.getColumnIndexOrThrow(projection[2])
                while (c.moveToNext()) {
                    val uri = android.content.ContentUris.withAppendedId(collection, c.getLong(idCol))
                    val name = c.getString(nameCol) ?: "$id-${c.getLong(idCol)}"
                    result += SharedFile(uri, "$folder/$name", c.getLong(sizeCol))
                }
            }
            result
        }.getOrDefault(emptyList())
        return TransferCategory(id, title, files)
    }

    private val documentExtensions = setOf(
        "pdf", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "odt", "ods", "odp",
        "zip", "rar", "7z", "csv", "epub", "apk",
    )
    private val noteExtensions = setOf("txt", "md", "rtf", "note", "notes", "log", "json", "xml")

    private fun sharedDirs(): List<File> {
        val root = Environment.getExternalStorageDirectory()
        return listOf("Documents", "Download", "Recordings")
            .map { File(root, it) }.filter { it.isDirectory }
    }

    private fun walkFiles(dir: File, maxDepth: Int = 4): List<File> {
        if (!dir.isDirectory || maxDepth < 0) return emptyList()
        val result = mutableListOf<File>()
        runCatching {
            dir.listFiles()?.forEach { child ->
                when {
                    child.isFile -> result += child
                    child.isDirectory && child.name !in setOf("AllTheWayTransfer", "AllTheWayTransfer") ->
                        result += walkFiles(child, maxDepth - 1)
                }
            }
        }
        return result
    }

    private fun documentsCategory(ctx: Context): TransferCategory {
        val files = sharedDirs()
            .filter { it.name == "Documents" || it.name == "Download" }
            .flatMap { walkFiles(it) }
            .filter { it.extension.lowercase() in documentExtensions }
            .map { SharedFile(Uri.fromFile(it), "Documenti/${it.name}", it.length()) }
        val note = if (!allFilesAccess())
            "Senza «accesso a tutti i file» vedo solo i documenti accessibili: concedilo per l'elenco completo."
        else null
        return TransferCategory("documenti", "Documenti e Download", files, note, !allFilesAccess())
    }

    private fun notesCategory(ctx: Context): TransferCategory {
        val root = Environment.getExternalStorageDirectory()
        val noteDirs = listOf("Notes", "Note", "Keep", "Memo", "Documents/Notes", "Download/Notes")
            .map { File(root, it) }.filter { it.isDirectory }
        val fromDirs = noteDirs.flatMap { walkFiles(it) }
        val fromShared = sharedDirs().flatMap { walkFiles(it) }
            .filter { it.extension.lowercase() in noteExtensions }
        val files = (fromDirs + fromShared).distinctBy { it.absolutePath }
            .map { SharedFile(Uri.fromFile(it), "Note/${it.name}", it.length()) }
        return TransferCategory("note", "Note e altri file", files,
            "Le note private delle app del produttore (Samsung/Xiaomi/ecc.) richiedono export o cloud: qui trasferisco i file nota rilevabili in memoria condivisa.")
    }

    private fun exportFile(ctx: Context, name: String, content: String): SharedFile {
        val dir = File(ctx.cacheDir, "migration").apply { mkdirs() }
        val file = File(dir, name); file.writeText(content)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return SharedFile(uri, "Dati/$name", file.length())
    }

    private fun contactsCategory(ctx: Context): TransferCategory {
        if (!hasPermission(ctx, Manifest.permission.READ_CONTACTS)) {
            return TransferCategory("contatti", "Contatti", emptyList(),
                "Permesso contatti non concesso: riga saltata.", true)
        }
        val vcf = runCatching { MigrationHelper.exportContactsVcf(ctx) }.getOrNull()
        val files = if (vcf == null) emptyList()
            else listOf(SharedFile(vcf.uri, "Dati/contatti.vcf", vcf.size))
        return TransferCategory("contatti", "Contatti", files,
            if (files.isEmpty()) "Nessun contatto trovato." else "Sul nuovo telefono i contatti vengono importati in rubrica automaticamente.")
    }

    private fun calendarCategory(ctx: Context): TransferCategory {
        if (!hasPermission(ctx, Manifest.permission.READ_CALENDAR)) {
            return TransferCategory("calendario", "Calendario", emptyList(),
                "Permesso calendario non concesso: riga saltata.", true)
        }
        val ics = runCatching {
            fun esc(v: String) = v.replace("\\", "\\\\").replace(",", "\\,")
                .replace(";", "\\;").replace("\n", "\\n")
            val sb = StringBuilder("BEGIN:VCALENDAR\r\nVERSION:2.0\r\nPRODID:-//AllTheWayTransfer//IT\r\n")
            var count = 0
            ctx.contentResolver.query(
                CalendarContract.Events.CONTENT_URI,
                arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
                    CalendarContract.Events.DTEND, CalendarContract.Events.EVENT_LOCATION,
                    CalendarContract.Events.DESCRIPTION, CalendarContract.Events.ALL_DAY,
                    CalendarContract.Events.RRULE, CalendarContract.Events.DURATION,
                    CalendarContract.Events.EVENT_TIMEZONE),
                null, null, CalendarContract.Events.DTSTART + " ASC",
            )?.use { c ->
                val fmtUtc = java.text.SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                val fmtDate = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US)
                    .apply { timeZone = java.util.TimeZone.getTimeZone("UTC") }
                while (c.moveToNext()) {
                    val title = c.getString(0)?.trim().orEmpty()
                    if (title.isBlank()) continue
                    val start = c.getLong(1); val end = c.getLong(2)
                    val allDay = c.getInt(5) != 0
                    val rrule = c.getString(6)?.trim().orEmpty()
                    val duration = c.getString(7)?.trim().orEmpty()
                    sb.append("BEGIN:VEVENT\r\n")
                    sb.append("SUMMARY:${esc(title)}\r\n")
                    if (start > 0) {
                        if (allDay) sb.append("DTSTART;VALUE=DATE:${fmtDate.format(java.util.Date(start))}\r\n")
                        else sb.append("DTSTART:${fmtUtc.format(java.util.Date(start))}\r\n")
                    }
                    when {
                        end > start && allDay ->
                            sb.append("DTEND;VALUE=DATE:${fmtDate.format(java.util.Date(end))}\r\n")
                        end > start ->
                            sb.append("DTEND:${fmtUtc.format(java.util.Date(end))}\r\n")
                        duration.isNotBlank() -> sb.append("DURATION:$duration\r\n")
                    }
                    if (rrule.isNotBlank()) sb.append("RRULE:$rrule\r\n")
                    c.getString(8)?.takeIf { it.isNotBlank() }
                        ?.let { sb.append("X-ALLTHEWAY-TIMEZONE:$it\r\n") }
                    c.getString(3)?.takeIf { it.isNotBlank() }
                        ?.let { sb.append("LOCATION:${esc(it)}\r\n") }
                    c.getString(4)?.takeIf { it.isNotBlank() }
                        ?.let { sb.append("DESCRIPTION:${esc(it)}\r\n") }
                    sb.append("END:VEVENT\r\n"); count++
                }
            }
            sb.append("END:VCALENDAR\r\n")
            if (count == 0) null else sb.toString()
        }.getOrNull()
        val files = if (ics == null) emptyList() else listOf(exportFile(ctx, "calendario.ics", ics))
        return TransferCategory("calendario", "Calendario", files,
            if (files.isEmpty()) "Nessun evento trovato." else "Sul nuovo telefono gli eventi vengono importati nel calendario automaticamente.")
    }

    private fun smsCategory(ctx: Context): TransferCategory {
        if (!hasPermission(ctx, Manifest.permission.READ_SMS)) {
            return TransferCategory("sms", "SMS", emptyList(),
                "Permesso SMS non concesso: riga saltata.", true)
        }
        val text = runCatching {
            val sb = StringBuilder()
            ctx.contentResolver.query(Uri.parse("content://sms"),
                arrayOf("address", "date", "type", "body"), null, null, "date ASC")?.use { c ->
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ITALY)
                while (c.moveToNext()) {
                    val kind = if (c.getInt(2) == 2) "Inviato a" else "Ricevuto da"
                    sb.append("[$kind ${c.getString(0) ?: "?"} · ${fmt.format(java.util.Date(c.getLong(1)))}]\n")
                    sb.append(c.getString(3) ?: "").append("\n\n")
                }
            }
            sb.toString().ifBlank { null }
        }.getOrNull()
        val files = if (text == null) emptyList() else listOf(exportFile(ctx, "sms.txt", text))
        return TransferCategory("sms", "SMS", files,
            if (files.isEmpty()) "Nessun SMS trovato." else "Export leggibile .txt (il ripristino SMS richiede il ruolo di app SMS predefinita).")
    }

    private fun callLogCategory(ctx: Context): TransferCategory {
        if (!hasPermission(ctx, Manifest.permission.READ_CALL_LOG)) {
            return TransferCategory("chiamate", "Registro chiamate", emptyList(),
                "Permesso registro chiamate non concesso: riga saltata.", true)
        }
        val text = runCatching {
            val sb = StringBuilder()
            ctx.contentResolver.query(CallLog.Calls.CONTENT_URI,
                arrayOf(CallLog.Calls.NUMBER, CallLog.Calls.DATE, CallLog.Calls.TYPE,
                    CallLog.Calls.DURATION, CallLog.Calls.CACHED_NAME),
                null, null, CallLog.Calls.DATE + " ASC")?.use { c ->
                val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", java.util.Locale.ITALY)
                while (c.moveToNext()) {
                    val kind = when (c.getInt(2)) {
                        CallLog.Calls.INCOMING_TYPE -> "Ricevuta"
                        CallLog.Calls.OUTGOING_TYPE -> "Effettuata"
                        CallLog.Calls.MISSED_TYPE -> "Persa"
                        else -> "Chiamata"
                    }
                    sb.append("${fmt.format(java.util.Date(c.getLong(1)))} · $kind · " +
                        "${c.getString(4) ?: ""} ${c.getString(0) ?: "?"} · ${c.getLong(3)}s\n")
                }
            }
            sb.toString().ifBlank { null }
        }.getOrNull()
        val files = if (text == null) emptyList() else listOf(exportFile(ctx, "registro-chiamate.txt", text))
        return TransferCategory("chiamate", "Registro chiamate", files,
            if (files.isEmpty()) "Nessuna chiamata trovata." else "Export leggibile .txt.")
    }

    private fun appsCategory(ctx: Context): TransferCategory {
        val apps = runCatching { MigrationHelper.userApps(ctx) }.getOrDefault(emptyList())
        val split = apps.count { it.splitApk }
        // App split trasferite complete: base + tutti gli split + manifest del
        // gruppo, installati sul ricevente in un'unica sessione senza Play Store.
        // Nessun elenco Play Store preventivo: il ricevente lo crea solo per le
        // installazioni fallite o incompatibili.
        val files = runCatching {
            MigrationHelper.appFiles(ctx, apps).map {
                SharedFile(it.uri, "Applicazioni/${it.name}", it.size)
            }
        }.getOrDefault(emptyList())
        val note = when {
            apps.isEmpty() -> "Nessuna app utente trovata."
            split > 0 ->
                "${apps.size} app ($split con split, trasferite complete) · " +
                    "sul nuovo telefono si installano senza Play Store: con Shizuku da sole, " +
                    "altrimenti con il pulsante nella checklist. Dati interni/login non trasferiti."
            else ->
                "${apps.size} app · APK delle app utente; i dati interni/login non si trasferiscono."
        }
        return TransferCategory("app", "Applicazioni", files, note)
    }

    /** WhatsApp alla vecchia maniera: backup locale più recente + Media (+Backups). */
    private fun whatsappCategory(ctx: Context): TransferCategory {
        val root = Environment.getExternalStorageDirectory()
        val candidates = listOf(
            File(root, "Android/media/com.whatsapp/WhatsApp") to "WhatsApp",
            File(root, "WhatsApp") to "WhatsApp",
            File(root, "Android/media/com.whatsapp.w4b/WhatsApp Business") to "WhatsAppBusiness",
        )
        val found = candidates.firstOrNull { (dir, _) ->
            File(dir, "Databases").listFiles()?.any {
                it.name.startsWith("msgstore") && it.name.contains(".db.crypt")
            } == true
        }
        if (found == null) {
            val note = if (!allFilesAccess())
                "WhatsApp non rilevato: concedi «accesso a tutti i file» per trovare backup e media. Prima fai un backup locale aggiornato in WhatsApp e annota password/chiave E2E se attiva."
            else
                "Nessun backup WhatsApp trovato (msgstore.db.crypt14/15). In WhatsApp: Impostazioni → Chat → Backup delle chat, fai il backup e annota password/chiave E2E se attiva, poi aggiorna la scansione."
            return TransferCategory("whatsapp", "WhatsApp: chat + media", emptyList(), note, !allFilesAccess())
        }
        val (base, prefix) = found
        val databases = File(base, "Databases").listFiles()
            ?.filter { it.name.startsWith("msgstore") && it.name.contains(".db.crypt") }
            .orEmpty()
        // Il più recente: preferisci msgstore.db.crypt*, altrimenti il datato più nuovo.
        val newest = databases.maxByOrNull { it.lastModified() }
        val files = mutableListOf<SharedFile>()
        if (newest != null) {
            val suffix = newest.name.substringAfter(".db.", "") // crypt14 / crypt15, mai cambiarlo
            val destName = if (suffix.startsWith("crypt")) "msgstore.db.$suffix" else newest.name
            files += SharedFile(Uri.fromFile(newest), "$prefix/Databases/$destName", newest.length())
            // Copie datate conservate a parte, senza rinominarle.
            databases.filter { it != newest }.forEach {
                files += SharedFile(Uri.fromFile(it), "$prefix/Databases/${it.name}", it.length())
            }
        }
        listOf("Media", "Backups").forEach { sub ->
            val dir = File(base, sub)
            if (dir.isDirectory) {
                walkFiles(dir, maxDepth = 6).forEach { file ->
                    val relative = file.relativeTo(base).path.replace('\\', '/')
                    files += SharedFile(Uri.fromFile(file), "$prefix/$relative", file.length())
                }
            }
        }
        val business = if (prefix == "WhatsAppBusiness") " (WhatsApp Business rilevato)" else ""
        return TransferCategory("whatsapp", "WhatsApp: chat + media$business", files,
            "Backup più recente: ${newest?.name ?: "?"} → a destinazione msgstore.db.crypt* con lo stesso suffisso. Prima del trasferimento fai un backup locale aggiornato in WhatsApp e annota password/chiave E2E se attiva; sul nuovo telefono serve lo stesso numero.")
    }
}
