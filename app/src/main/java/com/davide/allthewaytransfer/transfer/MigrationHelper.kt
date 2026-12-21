package com.davide.allthewaytransfer.transfer

import android.content.Context
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import androidx.core.content.FileProvider
import java.io.File

data class InstalledAppInfo(
    val label: String,
    val packageName: String,
    val apkPath: String,
    /** Dimensione totale: base + tutti gli split installati. */
    val size: Long,
    val splitApk: Boolean = false,
    /** Percorsi di tutti gli split installati (splitSourceDirs). */
    val splitPaths: List<String> = emptyList(),
    val versionCode: Long = 0L,
    val versionName: String = "",
)

object MigrationHelper {
    /** Export VCF ricco raggruppato per contatto: nome, telefoni con tipo,
     *  email, organizzazione, note, compleanno, indirizzi. */
    fun exportContactsVcf(ctx: Context): SharedFile? {
        data class Card(
            var fn: String = "", var given: String = "", var family: String = "",
            val phones: MutableSet<Pair<String, String>> = mutableSetOf(),
            val emails: MutableSet<Pair<String, String>> = mutableSetOf(),
            var org: String = "", var note: String = "", var birthday: String = "",
            val addresses: MutableSet<String> = mutableSetOf(),
        )
        val cards = linkedMapOf<Long, Card>()
        fun card(id: Long) = cards.getOrPut(id) { Card() }
        val data = ContactsContract.Data.CONTENT_URI
        val idCol = ContactsContract.Data.CONTACT_ID
        fun query(mime: String, columns: Array<String>, block: (android.database.Cursor) -> Unit) {
            runCatching {
                ctx.contentResolver.query(data, arrayOf(idCol) + columns,
                    "${ContactsContract.Data.MIMETYPE} = ?", arrayOf(mime), null)?.use { c ->
                    while (c.moveToNext()) block(c)
                }
            }
        }
        query(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME,
            ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME)) { c ->
            val card = card(c.getLong(0))
            card.fn = c.getString(1)?.trim().orEmpty()
            card.given = c.getString(2)?.trim().orEmpty()
            card.family = c.getString(3)?.trim().orEmpty()
        }
        query(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.Phone.NUMBER,
            ContactsContract.CommonDataKinds.Phone.TYPE)) { c ->
            val number = c.getString(1)?.trim().orEmpty()
            if (number.isNotBlank()) card(c.getLong(0)).phones += number to when (c.getInt(2)) {
                ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE -> "CELL"
                ContactsContract.CommonDataKinds.Phone.TYPE_HOME -> "HOME"
                ContactsContract.CommonDataKinds.Phone.TYPE_WORK -> "WORK"
                else -> "VOICE"
            }
        }
        query(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.Email.ADDRESS,
            ContactsContract.CommonDataKinds.Email.TYPE)) { c ->
            val email = c.getString(1)?.trim().orEmpty()
            if (email.isNotBlank()) card(c.getLong(0)).emails += email to when (c.getInt(2)) {
                ContactsContract.CommonDataKinds.Email.TYPE_HOME -> "HOME"
                ContactsContract.CommonDataKinds.Email.TYPE_WORK -> "WORK"
                else -> "INTERNET"
            }
        }
        query(ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.Organization.COMPANY)) { c ->
            c.getString(1)?.trim()?.takeIf { it.isNotBlank() }
                ?.let { card(c.getLong(0)).org = it }
        }
        query(ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.Note.NOTE)) { c ->
            c.getString(1)?.trim()?.takeIf { it.isNotBlank() }
                ?.let { card(c.getLong(0)).note = it }
        }
        query(ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.Event.START_DATE,
            ContactsContract.CommonDataKinds.Event.TYPE)) { c ->
            if (c.getInt(2) == ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY) {
                c.getString(1)?.trim()?.takeIf { it.isNotBlank() }
                    ?.let { card(c.getLong(0)).birthday = it }
            }
        }
        query(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE, arrayOf(
            ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS)) { c ->
            c.getString(1)?.trim()?.takeIf { it.isNotBlank() }
                ?.let { card(c.getLong(0)).addresses += it }
        }
        val usable = cards.values.filter {
            it.fn.isNotBlank() || it.phones.isNotEmpty() || it.emails.isNotEmpty()
        }.sortedBy { it.fn.lowercase() }
        if (usable.isEmpty()) return null
        val vcf = buildString {
            usable.forEach { card ->
                append("BEGIN:VCARD\r\nVERSION:3.0\r\n")
                if (card.fn.isNotBlank()) append("FN:${escape(card.fn)}\r\n")
                if (card.given.isNotBlank() || card.family.isNotBlank())
                    append("N:${escape(card.family)};${escape(card.given)};;;\r\n")
                card.phones.forEach { (number, type) ->
                    append("TEL;TYPE=$type:${escape(number)}\r\n") }
                card.emails.forEach { (email, type) ->
                    append("EMAIL;TYPE=$type:${escape(email)}\r\n") }
                if (card.org.isNotBlank()) append("ORG:${escape(card.org)}\r\n")
                if (card.note.isNotBlank()) append("NOTE:${escape(card.note)}\r\n")
                if (card.birthday.isNotBlank()) append("BDAY:${card.birthday}\r\n")
                card.addresses.forEach { append("ADR;TYPE=HOME:;;${escape(it)};;;;\r\n") }
                append("END:VCARD\r\n")
            }
        }
        val dir = File(ctx.cacheDir, "migration").apply { mkdirs() }
        val file = File(dir, "contatti.vcf"); file.writeText(vcf)
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
        return SharedFile(uri, file.name, file.length())
    }

    fun userApps(ctx: Context): List<InstalledAppInfo> =
        ctx.packageManager.getInstalledApplications(0)
            .filter { (it.flags and ApplicationInfo.FLAG_SYSTEM) == 0 && it.packageName != ctx.packageName }
            .map { info ->
                val splitPaths = info.splitSourceDirs?.toList().orEmpty()
                    .filter { File(it).isFile }
                val pkgInfo = runCatching {
                    ctx.packageManager.getPackageInfo(info.packageName, 0)
                }.getOrNull()
                InstalledAppInfo(
                    label = ctx.packageManager.getApplicationLabel(info).toString(),
                    packageName = info.packageName,
                    apkPath = info.sourceDir,
                    // Totale checklist: base + tutti gli split, così il peso
                    // mostrato è quello reale del trasferimento completo.
                    size = File(info.sourceDir).length() +
                        splitPaths.sumOf { File(it).length() },
                    splitApk = splitPaths.isNotEmpty(),
                    splitPaths = splitPaths,
                    versionCode = pkgInfo?.let {
                        if (Build.VERSION.SDK_INT >= 28) it.longVersionCode
                        else @Suppress("DEPRECATION") it.versionCode.toLong()
                    } ?: 0L,
                    versionName = pkgInfo?.versionName.orEmpty(),
                )
            }.sortedBy { it.label.lowercase() }

    /**
     * File da trasferire per le app selezionate.
     * - App monolitica: singolo APK come prima.
     * - App split: gruppo completo <package>/base.apk + <package>/split_*.apk
     *   (nomi originali) + <package>/manifest.json con package, nome, versione,
     *   elenco file+dimensioni e ABI del mittente. Sul ricevente il gruppo viene
     *   installato in un'unica sessione, senza Play Store.
     * Nessun elenco Play Store preventivo: lo crea il ricevente solo per le
     * installazioni fallite o incompatibili.
     */
    fun appFiles(ctx: Context, apps: List<InstalledAppInfo>): List<SharedFile> {
        val files = mutableListOf<SharedFile>()
        val dir = File(ctx.cacheDir, "migration").apply { mkdirs() }
        apps.forEach { app ->
            if (!app.splitApk) {
                val safe = app.label.replace(Regex("[^A-Za-z0-9._-]+"), "_")
                files += SharedFile(Uri.fromFile(File(app.apkPath)), "$safe.apk",
                    File(app.apkPath).length())
                return@forEach
            }
            val group = mutableListOf<Pair<String, File>>()
            group += "base.apk" to File(app.apkPath)
            val usedNames = mutableSetOf("base.apk", "manifest.json")
            app.splitPaths.forEach { path ->
                val splitFile = File(path)
                var name = splitFile.name
                if (!usedNames.add(name)) {
                    var n = 1
                    while (!usedNames.add("${name.removeSuffix(".apk")}-$n.apk")) n++
                    name = "${name.removeSuffix(".apk")}-$n.apk"
                }
                group += name to splitFile
            }
            group.forEach { (name, file) ->
                files += SharedFile(Uri.fromFile(file),
                    "${app.packageName}/$name", file.length())
            }
            val manifest = org.json.JSONObject()
                .put("package", app.packageName)
                .put("label", app.label)
                .put("versionCode", app.versionCode)
                .put("versionName", app.versionName)
                .put("senderAbis", org.json.JSONArray(Build.SUPPORTED_ABIS.toList()))
                .put("files", org.json.JSONArray().apply {
                    group.forEach { (name, file) ->
                        put(org.json.JSONObject()
                            .put("name", name)
                            .put("size", file.length())
                            .put("role", if (name == "base.apk") "base" else "split"))
                    }
                })
            val manifestFile = File(dir, "${app.packageName}-manifest.json")
            manifestFile.writeText(manifest.toString())
            files += SharedFile(
                FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", manifestFile),
                "${app.packageName}/manifest.json", manifestFile.length())
        }
        return files
    }

    private fun escape(s: String) = s.replace("\\", "\\\\").replace(",", "\\,").replace(";", "\\;").replace("\n", "\\n")
}

enum class MediaKind { PHOTOS, VIDEOS, ALL }
data class MediaSummary(val photos: List<SharedFile>, val videos: List<SharedFile>) {
    val photoBytes get() = photos.sumOf { it.size }
    val videoBytes get() = videos.sumOf { it.size }
}

object MediaLibrary {
    fun scan(ctx: Context): MediaSummary = MediaSummary(
        photos = query(ctx, android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI),
        videos = query(ctx, android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI),
    )
    private fun query(ctx: Context, collection: Uri): List<SharedFile> {
        val projection = arrayOf(
            android.provider.MediaStore.MediaColumns._ID,
            android.provider.MediaStore.MediaColumns.DISPLAY_NAME,
            android.provider.MediaStore.MediaColumns.SIZE,
        )
        val result = mutableListOf<SharedFile>()
        ctx.contentResolver.query(collection, projection, null, null,
            android.provider.MediaStore.MediaColumns.DATE_MODIFIED + " DESC")?.use { c ->
            val idCol = c.getColumnIndexOrThrow(projection[0])
            val nameCol = c.getColumnIndexOrThrow(projection[1])
            val sizeCol = c.getColumnIndexOrThrow(projection[2])
            while (c.moveToNext()) {
                val uri = android.content.ContentUris.withAppendedId(collection, c.getLong(idCol))
                result += SharedFile(uri, c.getString(nameCol) ?: "media", c.getLong(sizeCol))
            }
        }
        return result
    }
}
