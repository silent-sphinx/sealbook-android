package com.sealbook.app

import com.sealbook.app.data.bookmark.BookmarkSerialization
import com.sealbook.app.data.calendar.CalendarSerialization
import com.sealbook.app.data.contact.ContactSerialization
import com.sealbook.app.data.note.NoteSerialization
import com.sealbook.app.data.settings.AccountSettingsSerialization
import java.io.File
import java.lang.reflect.Modifier
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * What this tree's readers make of every payload core's write tables produce.
 *
 * Run by `scripts/check-older-reader.sh`, once in a worktree of the last release
 * with READER_DUMP set, and once here with READER_DUMP_OLDER pointing at that
 * dump. Only readers both trees have are named, since the file is copied
 * unchanged into the older tree, and each result is turned into JSON by
 * reflection so the two trees' model classes need not match.
 */
class ReaderDumpTest {
    private val fixtures = System.getenv("SEALBOOK_FIXTURES")
    private val id = "00000000-0000-4000-8000-000000000001"

    private val readers: Map<String, (String) -> Any?> = mapOf(
        "contact.write" to { raw -> ContactSerialization.parseCard(id, raw) },
        "address_book.write" to { raw -> ContactSerialization.parseAddressBook(id, raw) },
        "note.write" to { raw -> NoteSerialization.parseNote(id, raw) },
        "notebook.write" to { raw -> NoteSerialization.parseNotebook(id, raw) },
        "bookmark.write" to { raw -> BookmarkSerialization.parseBookmark(id, raw) },
        "bookmark_collection.write" to { raw -> BookmarkSerialization.parseCollection(id, raw) },
        "calendar.write" to { raw -> CalendarSerialization.parseCalendar(id, raw) },
        "event.write" to { raw -> CalendarSerialization.parseEvent(id, raw) },
        "settings.write" to { raw -> AccountSettingsSerialization.parse(raw) },
    )

    @Test
    fun readsEveryPayloadCoreWrites() {
        val dumpTo = System.getenv("READER_DUMP")
        val older = System.getenv("READER_DUMP_OLDER")
        assumeTrue(fixtures != null && (dumpTo != null || older != null))
        val views = dump()
        if (dumpTo != null) File(dumpTo).writeText(views.toString())
        if (older != null) {
            val report = compare(JSONObject(File(older).readText()), views)
            System.getenv("READER_DUMP_REPORT")?.let { File(it).writeText(report.joinToString("\n")) }
            assertEquals(report.last(), 0, report.size - 1)
        }
    }

    private fun dump(): JSONObject {
        val manifest = JSONObject(File(fixtures, "corpus.json").readText())
        val views = JSONObject()
        val files = manifest.getJSONArray("fixtures")
        for (f in 0 until files.length()) {
            val entry = files.getJSONObject(f)
            val file = entry.getString("file")
            val doc = JSONObject(File(fixtures, file).readText())
            val tables = entry.getJSONArray("tables")
            for (t in 0 until tables.length()) {
                val table = tables.getJSONObject(t)
                val read = readers[table.getString("op")] ?: continue
                val rows = doc.getJSONArray(table.getString("table"))
                for (i in 0 until rows.length()) {
                    val row = rows.getJSONObject(i)
                    val raw = row.opt(table.getString("expect")) as? String ?: continue
                    val key = "$file#${table.getString("table")}[$i] ${row.optString("case")}".trim()
                    val view = try {
                        toJson(read(raw), 0)
                    } catch (error: Throwable) {
                        JSONObject().put("threw", error.toString())
                    }
                    views.put(key, JSONObject().put("view", view))
                }
            }
        }
        return views
    }

    private fun toJson(value: Any?, depth: Int): Any = when {
        value == null -> JSONObject.NULL
        depth > 16 -> value.toString()
        value is String || value is Boolean || value is Number -> value
        value is Char -> value.toString()
        value is Enum<*> -> value.name
        value is JSONObject -> JSONObject().also { out ->
            value.keys().forEach { key -> out.put(key, toJson(value.opt(key), depth + 1)) }
        }
        value is JSONArray -> JSONArray((0 until value.length()).map { toJson(value.opt(it), depth + 1) })
        value is Map<*, *> -> JSONObject().also { out ->
            value.forEach { (key, item) -> out.put(key.toString(), toJson(item, depth + 1)) }
        }
        value is Iterable<*> -> JSONArray(value.map { toJson(it, depth + 1) })
        value is Array<*> -> JSONArray(value.map { toJson(it, depth + 1) })
        value.javaClass.name.startsWith("java.") -> value.toString()
        else -> JSONObject().also { out ->
            var type: Class<*>? = value.javaClass
            while (type != null && type != Any::class.java) {
                for (field in type.declaredFields) {
                    if (Modifier.isStatic(field.modifiers) || field.isSynthetic || '$' in field.name) continue
                    field.isAccessible = true
                    out.put(field.name, toJson(field.get(value), depth + 1))
                }
                type = type.superclass
            }
        }
    }

    /** The older tree's dump against this one's: a line per difference, then the summary. */
    private fun compare(older: JSONObject, newer: JSONObject): List<String> {
        val release = System.getenv("READER_DUMP_RELEASE").orEmpty()
        val accepted = System.getenv("READER_DUMP_ACCEPTED")?.let { File(it).readLines() }.orEmpty()
            .filter { it.isNotBlank() && !it.startsWith("#") }
            .map { it.split("\t") }
            .filter { it.size == 3 && it[0] == release }
            .map { it[1] to it[2] }
            .toSet()
        val lines = mutableListOf<String>()
        var failures = 0
        for (key in older.keys().asSequence().sorted()) {
            val was = older.getJSONObject(key).get("view")
            val now = newer.optJSONObject(key)?.get("view")
            val problems = when {
                was is JSONObject && was.has("threw") -> listOf("older reader threw: ${was.get("threw")}")
                now == null -> listOf("missing from this tree's dump")
                was is JSONObject -> was.keys().asSequence()
                    .filter { field -> (field to caseName(key)) !in accepted }
                    .filter { field -> !covers(was.get(field), (now as? JSONObject)?.opt(field)) }
                    .map { field -> "$field: older ${was.get(field)}, now ${(now as? JSONObject)?.opt(field)}" }
                    .toList()
                else -> if (covers(was, now)) emptyList() else listOf("older $was, now $now")
            }
            if (problems.isNotEmpty()) {
                failures += 1
                lines += "$key\n  ${problems.joinToString("\n  ")}"
            }
        }
        lines += "$failures of ${older.length()} payloads read differently by the older release"
        return lines
    }

    private fun caseName(key: String): String =
        key.substring(key.indexOf("] ") + 2)
            .replace(Regex(" \\(mutant \\d+\\)$"), "")
            .removeSurrounding("\"")

    /** Whether `now` reads every field `was` has, at every depth. Ids below the top are made up per reader. */
    private fun covers(was: Any?, now: Any?): Boolean = when (was) {
        is JSONArray -> now is JSONArray && was.length() == now.length() &&
            (0 until was.length()).all { covers(was.get(it), now.get(it)) }
        is JSONObject -> now is JSONObject &&
            was.keys().asSequence().all { it == "id" || covers(was.get(it), now.opt(it)) }
        is Number -> now is Number && was.toDouble() == now.toDouble()
        else -> was == now
    }
}
