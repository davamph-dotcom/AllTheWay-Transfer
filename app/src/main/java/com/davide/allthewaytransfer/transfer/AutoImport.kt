package com.davide.allthewaytransfer.transfer

import android.Manifest
import android.content.ContentProviderOperation
import android.content.ContentValues
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Color
import android.net.Uri
import android.provider.CalendarContract
import android.provider.ContactsContract
import androidx.core.content.ContextCompat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class ImportResult(
    val imported: Int = 0,
    val duplicates: Int = 0,
    val errors: Int = 0,
    val skippedReason: String? = null,
    val detail: String = "",
)

/** Import automatico sul ricevente di contatti (.vcf) e calendario (.ics)
 *  esportati da All the Way Transfer stessa. */
object AutoImport {

    private fun has(ctx: Context, permission: String) =
        ContextCompat.checkSelfPermission(ctx, permission) == PackageManager.PERMISSION_GRANTED

    private fun unfold(text: String): List<String> {
        val lines = mutableListOf<String>()
        text.replace("\r\n", "\n").replace('\r', '\n').split("\n").forEach { raw ->
            if ((raw.startsWith(" ") || raw.startsWith("\t")) && lines.isNotEmpty()) {
                lines[lines.lastIndex] = lines.last() + raw.drop(1)
            } else if (raw.isNotBlank()) lines += raw
        }
        return lines
    }

    private data class Prop(val name: String, val params: Map<String, String>, val value: String)

    private fun parseProp(line: String): Prop? {
        val colon = line.indexOf(':')
        if (colon <= 0) return null
        val head = line.substring(0, colon).split(";")
        val params = head.drop(1).mapNotNull {
            val eq = it.indexOf('=')
            if (eq > 0) it.substring(0, eq).uppercase() to it.substring(eq + 1).uppercase()
            else "TYPE" to it.uppercase()
        }.toMap()
        return Prop(head[0].uppercase().substringAfter('.'), params, line.substring(colon + 1))
    }

    private fun unescape(value: String): String = value
        .replace("\\n", "\n", ignoreCase = true)
        .replace("\\,", ",")
        .replace("\\;", ";")
        .replace("\\\\", "\\")
        .trim()

    private fun splitEscaped(value: String, separator: Char): List<String> {
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var escaped = false
        for (ch in value) {
            when {
                escaped -> { current.append(ch); escaped = false }
                ch == '\\' -> escaped = true
                ch == separator -> { parts += current.toString(); current.clear() }
                else -> current.append(ch)
            }
        }
        if (escaped) current.append('\\')
        parts += current.toString()
        return parts.map { it.trim() }
    }

    // ---------------- CONTATTI ----------------

    private data class ContactCard(
        var fn: String = "",
        var given: String = "",
        var family: String = "",
        val phones: MutableList<Pair<String, String>> = mutableListOf(),
        val emails: MutableList<Pair<String, String>> = mutableListOf(),
        var org: String = "",
        var note: String = "",
        var birthday: String = "",
        val addresses: MutableList<String> = mutableListOf(),
    )

    private fun parseVcf(text: String): List<ContactCard> {
        val cards = mutableListOf<ContactCard>()
        var current: ContactCard? = null
        unfold(text).forEach { line ->
            val upper = line.uppercase()
            when {
                upper == "BEGIN:VCARD" -> current = ContactCard()
                upper == "END:VCARD" -> { current?.let { cards += it }; current = null }
                current != null -> parseProp(line)?.let { prop ->
                    val card = current!!
                    when (prop.name) {
                        "FN" -> card.fn = unescape(prop.value)
                        "N" -> {
                            val parts = splitEscaped(prop.value, ';')
                            card.family = parts.getOrElse(0) { "" }
                            card.given = parts.getOrElse(1) { "" }
                        }
                        "TEL" -> unescape(prop.value).takeIf { it.isNotBlank() }
                            ?.let { card.phones += it to (prop.params["TYPE"] ?: "") }
                        "EMAIL" -> unescape(prop.value).takeIf { it.isNotBlank() }
                            ?.let { card.emails += it to (prop.params["TYPE"] ?: "") }
                        "ORG" -> card.org = splitEscaped(prop.value, ';')
                            .filter { it.isNotBlank() }.joinToString(", ")
                        "NOTE" -> card.note = unescape(prop.value)
                        "BDAY" -> card.birthday = prop.value.trim()
                        "ADR" -> {
                            val parts = splitEscaped(prop.value, ';')
                            val formatted = listOf(2, 3, 4, 5, 6)
                                .mapNotNull { parts.getOrNull(it)?.takeIf { p -> p.isNotBlank() } }
                                .joinToString(", ")
                            if (formatted.isNotBlank()) card.addresses += formatted
                        }
                    }
                }
            }
        }
        return cards
    }

    private fun phoneKey(number: String): String {
        val digits = number.filter { it.isDigit() }
        return if (digits.length >= 9) digits.takeLast(9) else digits
    }

    fun importContacts(ctx: Context, file: File): ImportResult {
        if (!has(ctx, Manifest.permission.WRITE_CONTACTS)) {
            return ImportResult(skippedReason =
                "permesso scrittura contatti negato: file .vcf salvato in " +
                    "Download/AllTheWayTransfer/Dati, importalo a mano dall'app Contatti")
        }
        val cards = parseVcf(file.readText())
        if (cards.isEmpty()) return ImportResult(errors = 1, detail = "nessun contatto nel file")

        // Deduplica: numeri già in rubrica, oppure email+nome già presenti.
        val existingPhones = mutableSetOf<String>()
        val existingEmailName = mutableSetOf<String>()
        if (has(ctx, Manifest.permission.READ_CONTACTS)) {
            runCatching {
                ctx.contentResolver.query(
                    ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER), null, null, null,
                )?.use { c -> while (c.moveToNext()) c.getString(0)?.let { existingPhones += phoneKey(it) } }
                ctx.contentResolver.query(
                    ContactsContract.CommonDataKinds.Email.CONTENT_URI,
                    arrayOf(ContactsContract.CommonDataKinds.Email.ADDRESS,
                        ContactsContract.CommonDataKinds.Email.DISPLAY_NAME), null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        val email = c.getString(0)?.lowercase().orEmpty()
                        val name = c.getString(1)?.lowercase().orEmpty()
                        if (email.isNotBlank()) existingEmailName += "$email|$name"
                    }
                }
            }
        }

        var imported = 0; var duplicates = 0; var errors = 0
        cards.forEach { card ->
            val displayName = card.fn.ifBlank {
                listOf(card.given, card.family).filter { it.isNotBlank() }.joinToString(" ")
            }.ifBlank { card.phones.firstOrNull()?.first ?: card.emails.firstOrNull()?.first ?: card.org }
            if (displayName.isBlank()) { errors++; return@forEach }
            val isDuplicate = card.phones.any { phoneKey(it.first) in existingPhones } ||
                card.emails.any { "${it.first.lowercase()}|${displayName.lowercase()}" in existingEmailName }
            if (isDuplicate) { duplicates++; return@forEach }

            val ops = arrayListOf<ContentProviderOperation>()
            ops += ContentProviderOperation.newInsert(ContactsContract.RawContacts.CONTENT_URI)
                .withValue(ContactsContract.RawContacts.ACCOUNT_TYPE, null)
                .withValue(ContactsContract.RawContacts.ACCOUNT_NAME, null)
                .build()
            fun data(mime: String, vararg values: Pair<String, Any?>) {
                val builder = ContentProviderOperation.newInsert(ContactsContract.Data.CONTENT_URI)
                    .withValueBackReference(ContactsContract.Data.RAW_CONTACT_ID, 0)
                    .withValue(ContactsContract.Data.MIMETYPE, mime)
                values.forEach { (k, v) -> if (v != null) builder.withValue(k, v) }
                ops += builder.build()
            }
            data(ContactsContract.CommonDataKinds.StructuredName.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.StructuredName.DISPLAY_NAME to displayName,
                ContactsContract.CommonDataKinds.StructuredName.GIVEN_NAME to card.given.ifBlank { null },
                ContactsContract.CommonDataKinds.StructuredName.FAMILY_NAME to card.family.ifBlank { null })
            card.phones.distinctBy { phoneKey(it.first) }.forEach { (number, type) ->
                data(ContactsContract.CommonDataKinds.Phone.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Phone.NUMBER to number,
                    ContactsContract.CommonDataKinds.Phone.TYPE to when {
                        type.contains("CELL") || type.contains("MOBILE") ->
                            ContactsContract.CommonDataKinds.Phone.TYPE_MOBILE
                        type.contains("HOME") -> ContactsContract.CommonDataKinds.Phone.TYPE_HOME
                        type.contains("WORK") -> ContactsContract.CommonDataKinds.Phone.TYPE_WORK
                        else -> ContactsContract.CommonDataKinds.Phone.TYPE_OTHER
                    })
            }
            card.emails.distinctBy { it.first.lowercase() }.forEach { (email, type) ->
                data(ContactsContract.CommonDataKinds.Email.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.Email.ADDRESS to email,
                    ContactsContract.CommonDataKinds.Email.TYPE to when {
                        type.contains("HOME") -> ContactsContract.CommonDataKinds.Email.TYPE_HOME
                        type.contains("WORK") -> ContactsContract.CommonDataKinds.Email.TYPE_WORK
                        else -> ContactsContract.CommonDataKinds.Email.TYPE_OTHER
                    })
            }
            if (card.org.isNotBlank()) data(
                ContactsContract.CommonDataKinds.Organization.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Organization.COMPANY to card.org)
            if (card.note.isNotBlank()) data(
                ContactsContract.CommonDataKinds.Note.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Note.NOTE to card.note)
            if (card.birthday.isNotBlank()) data(
                ContactsContract.CommonDataKinds.Event.CONTENT_ITEM_TYPE,
                ContactsContract.CommonDataKinds.Event.START_DATE to card.birthday,
                ContactsContract.CommonDataKinds.Event.TYPE to
                    ContactsContract.CommonDataKinds.Event.TYPE_BIRTHDAY)
            card.addresses.forEach { address ->
                data(ContactsContract.CommonDataKinds.StructuredPostal.CONTENT_ITEM_TYPE,
                    ContactsContract.CommonDataKinds.StructuredPostal.FORMATTED_ADDRESS to address,
                    ContactsContract.CommonDataKinds.StructuredPostal.TYPE to
                        ContactsContract.CommonDataKinds.StructuredPostal.TYPE_HOME)
            }
            runCatching {
                ctx.contentResolver.applyBatch(ContactsContract.AUTHORITY, ops)
                imported++
                card.phones.forEach { existingPhones += phoneKey(it.first) }
                card.emails.forEach {
                    existingEmailName += "${it.first.lowercase()}|${displayName.lowercase()}"
                }
            }.onFailure { errors++ }
        }
        return ImportResult(imported, duplicates, errors)
    }

    // ---------------- CALENDARIO ----------------

    private data class CalEvent(
        var title: String = "",
        var start: Long = 0,
        var end: Long = 0,
        var allDay: Boolean = false,
        var timeZoneId: String = TimeZone.getDefault().id,
        var location: String = "",
        var description: String = "",
        var rrule: String = "",
        var durationMs: Long = 0,
    )

    private fun parseIcsDate(prop: Prop): Triple<Long, Boolean, String>? {
        val value = prop.value.trim()
        val tzid = prop.params["TZID"]
        return try {
            when {
                prop.params["VALUE"] == "DATE" || value.matches(Regex("\\d{8}")) -> {
                    val fmt = SimpleDateFormat("yyyyMMdd", Locale.US)
                        .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    Triple(fmt.parse(value)!!.time, true, "UTC")
                }
                value.endsWith("Z") -> {
                    val fmt = SimpleDateFormat("yyyyMMdd'T'HHmmss'Z'", Locale.US)
                        .apply { timeZone = TimeZone.getTimeZone("UTC") }
                    Triple(fmt.parse(value)!!.time, false, TimeZone.getDefault().id)
                }
                else -> {
                    val zone = tzid?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault()
                    val pattern = if (value.length > 13) "yyyyMMdd'T'HHmmss" else "yyyyMMdd'T'HHmm"
                    val fmt = SimpleDateFormat(pattern, Locale.US).apply { timeZone = zone }
                    Triple(fmt.parse(value)!!.time, false, zone.id)
                }
            }
        } catch (e: Exception) { null }
    }

    private fun parseDurationMs(value: String): Long {
        val match = Regex("P(?:(\\d+)W)?(?:(\\d+)D)?(?:T(?:(\\d+)H)?(?:(\\d+)M)?(?:(\\d+)S)?)?")
            .matchEntire(value.trim().uppercase()) ?: return 0
        val (weeks, days, hours, minutes, seconds) = match.destructured
        return (((weeks.toLongOrNull() ?: 0) * 7 + (days.toLongOrNull() ?: 0)) * 24 +
            (hours.toLongOrNull() ?: 0)) * 3600_000 +
            (minutes.toLongOrNull() ?: 0) * 60_000 + (seconds.toLongOrNull() ?: 0) * 1000
    }

    private fun parseIcs(text: String): List<CalEvent> {
        val events = mutableListOf<CalEvent>()
        var current: CalEvent? = null
        unfold(text).forEach { line ->
            val upper = line.uppercase()
            when {
                upper == "BEGIN:VEVENT" -> current = CalEvent()
                upper == "END:VEVENT" -> { current?.let { events += it }; current = null }
                current != null -> parseProp(line)?.let { prop ->
                    val event = current!!
                    when (prop.name) {
                        "SUMMARY" -> event.title = unescape(prop.value)
                        "DTSTART" -> parseIcsDate(prop)?.let { (millis, allDay, zone) ->
                            event.start = millis; event.allDay = allDay; event.timeZoneId = zone
                        }
                        "DTEND" -> parseIcsDate(prop)?.let { event.end = it.first }
                        "DURATION" -> event.durationMs = parseDurationMs(prop.value)
                        "LOCATION" -> event.location = unescape(prop.value)
                        "DESCRIPTION" -> event.description = unescape(prop.value)
                        "RRULE" -> event.rrule = prop.value.trim()
                    }
                }
            }
        }
        return events
    }

    private fun chooseCalendar(ctx: Context): Pair<Long, String>? {
        data class Cal(val id: Long, val name: String, val access: Int,
                       val primary: Boolean, val accountType: String)
        val calendars = mutableListOf<Cal>()
        runCatching {
            ctx.contentResolver.query(
                CalendarContract.Calendars.CONTENT_URI,
                arrayOf(CalendarContract.Calendars._ID,
                    CalendarContract.Calendars.CALENDAR_DISPLAY_NAME,
                    CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                    CalendarContract.Calendars.IS_PRIMARY,
                    CalendarContract.Calendars.ACCOUNT_TYPE),
                null, null, null,
            )?.use { c ->
                while (c.moveToNext()) calendars += Cal(
                    c.getLong(0), c.getString(1).orEmpty(), c.getInt(2),
                    c.getInt(3) != 0, c.getString(4).orEmpty())
            }
        }
        val writable = calendars.filter {
            it.access >= CalendarContract.Calendars.CAL_ACCESS_CONTRIBUTOR
        }
        val chosen = writable.firstOrNull { it.primary }
            ?: writable.firstOrNull { it.accountType == CalendarContract.ACCOUNT_TYPE_LOCAL }
            ?: writable.firstOrNull()
        if (chosen != null) return chosen.id to chosen.name

        // Nessun calendario scrivibile: creane uno locale dell'app.
        return runCatching {
            val uri: Uri = CalendarContract.Calendars.CONTENT_URI.buildUpon()
                .appendQueryParameter(CalendarContract.CALLER_IS_SYNCADAPTER, "true")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_NAME, "AllTheWayTransfer")
                .appendQueryParameter(CalendarContract.Calendars.ACCOUNT_TYPE,
                    CalendarContract.ACCOUNT_TYPE_LOCAL)
                .build()
            val values = ContentValues().apply {
                put(CalendarContract.Calendars.NAME, "AllTheWayTransfer")
                put(CalendarContract.Calendars.ACCOUNT_NAME, "AllTheWayTransfer")
                put(CalendarContract.Calendars.ACCOUNT_TYPE, CalendarContract.ACCOUNT_TYPE_LOCAL)
                put(CalendarContract.Calendars.CALENDAR_DISPLAY_NAME, "All the Way Transfer")
                put(CalendarContract.Calendars.CALENDAR_COLOR, Color.rgb(0, 121, 107))
                put(CalendarContract.Calendars.CALENDAR_ACCESS_LEVEL,
                    CalendarContract.Calendars.CAL_ACCESS_OWNER)
                put(CalendarContract.Calendars.OWNER_ACCOUNT, "AllTheWayTransfer")
                put(CalendarContract.Calendars.SYNC_EVENTS, 1)
                put(CalendarContract.Calendars.VISIBLE, 1)
                put(CalendarContract.Calendars.CALENDAR_TIME_ZONE, TimeZone.getDefault().id)
            }
            val inserted = ctx.contentResolver.insert(uri, values)
            val id = inserted?.lastPathSegment?.toLongOrNull()
            if (id != null) id to "All the Way Transfer (locale)" else null
        }.getOrNull()
    }

    fun importCalendar(ctx: Context, file: File): ImportResult {
        if (!has(ctx, Manifest.permission.WRITE_CALENDAR)) {
            return ImportResult(skippedReason =
                "permesso scrittura calendario negato: file .ics salvato in " +
                    "Download/AllTheWayTransfer/Dati, importalo a mano dall'app Calendario")
        }
        val events = parseIcs(file.readText())
        if (events.isEmpty()) return ImportResult(errors = 1, detail = "nessun evento nel file")
        val (calendarId, calendarName) = chooseCalendar(ctx)
            ?: return ImportResult(skippedReason =
                "nessun calendario scrivibile su questo telefono e creazione del " +
                    "calendario locale non riuscita: file .ics salvato in Download/AllTheWayTransfer/Dati")

        val existing = mutableSetOf<String>()
        if (has(ctx, Manifest.permission.READ_CALENDAR)) {
            runCatching {
                ctx.contentResolver.query(
                    CalendarContract.Events.CONTENT_URI,
                    arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART,
                        CalendarContract.Events.DTEND),
                    null, null, null,
                )?.use { c ->
                    while (c.moveToNext()) {
                        existing += "${c.getString(0)?.lowercase().orEmpty()}|${c.getLong(1)}|${c.getLong(2)}"
                        existing += "${c.getString(0)?.lowercase().orEmpty()}|${c.getLong(1)}"
                    }
                }
            }
        }

        var imported = 0; var duplicates = 0; var errors = 0
        val ops = arrayListOf<ContentProviderOperation>()
        fun flush() {
            if (ops.isEmpty()) return
            runCatching {
                ctx.contentResolver.applyBatch(CalendarContract.AUTHORITY, ops)
                imported += ops.size
            }.onFailure {
                // Riprova uno a uno per isolare l'evento problematico.
                ops.forEach { op ->
                    runCatching {
                        ctx.contentResolver.applyBatch(CalendarContract.AUTHORITY, arrayListOf(op))
                        imported++
                    }.onFailure { errors++ }
                }
            }
            ops.clear()
        }
        events.forEach { event ->
            if (event.title.isBlank() || event.start <= 0) { errors++; return@forEach }
            val end = when {
                event.end > event.start -> event.end
                event.durationMs > 0 -> event.start + event.durationMs
                event.allDay -> event.start + 24 * 3600_000L
                else -> event.start + 3600_000L
            }
            val keyFull = "${event.title.lowercase()}|${event.start}|$end"
            val keyStart = "${event.title.lowercase()}|${event.start}"
            if (keyFull in existing || (event.rrule.isNotBlank() && keyStart in existing)) {
                duplicates++; return@forEach
            }
            val builder = ContentProviderOperation.newInsert(CalendarContract.Events.CONTENT_URI)
                .withValue(CalendarContract.Events.CALENDAR_ID, calendarId)
                .withValue(CalendarContract.Events.TITLE, event.title)
                .withValue(CalendarContract.Events.DTSTART, event.start)
                .withValue(CalendarContract.Events.ALL_DAY, if (event.allDay) 1 else 0)
                .withValue(CalendarContract.Events.EVENT_TIMEZONE,
                    if (event.allDay) "UTC" else event.timeZoneId)
            if (event.rrule.isNotBlank()) {
                builder.withValue(CalendarContract.Events.RRULE, event.rrule)
                builder.withValue(CalendarContract.Events.DURATION,
                    if (event.allDay) "P1D" else "PT${maxOf(1, (end - event.start) / 60_000)}M")
            } else {
                builder.withValue(CalendarContract.Events.DTEND, end)
            }
            if (event.location.isNotBlank())
                builder.withValue(CalendarContract.Events.EVENT_LOCATION, event.location)
            if (event.description.isNotBlank())
                builder.withValue(CalendarContract.Events.DESCRIPTION, event.description)
            ops += builder.build()
            existing += keyFull; existing += keyStart
            if (ops.size >= 100) flush()
        }
        flush()
        return ImportResult(imported, duplicates, errors,
            detail = "calendario «$calendarName»")
    }
}
