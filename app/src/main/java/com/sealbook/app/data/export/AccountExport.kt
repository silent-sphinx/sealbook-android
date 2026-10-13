package com.sealbook.app.data.export

import com.sealbook.app.data.model.VaultExport
import com.sealbook.app.data.model.DeviceState
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant

/**
 * The whole vault as one JSON document.
 *
 * Mirrors `ACCOUNT_EXPORT_TYPE` and `ACCOUNT_EXPORT_VERSION` in
 * `sealbook/crates/sealbook-protocol/src/lib.rs`, so an export written here, one
 * written by `sealbook-web` and one written by the CLI are the same document.
 * Bump the version in all of them or none.
 */
object AccountExport {

    const val ACCOUNT_EXPORT_TYPE = "SealbookAccountExport"
    const val ACCOUNT_EXPORT_VERSION = "1.0"

    data class ExportData(val filename: String, val mime: String, val data: String)

    /**
     * Payloads go out as stored, not as the fields a view reads, so an object
     * written by a newer build is in the backup intact. Sorted by content type
     * then id, so two exports of an unchanged vault are the same bytes.
     */
    fun build(
        state: DeviceState,
        vault: VaultExport,
        exportedAt: String = Instant.now().toString(),
    ): JSONObject {
        val sorted = vault.objects.sortedWith(
            compareBy({ it.contentType }, { it.id }),
        )
        val objects = JSONArray()
        for (entry in sorted) {
            val row = JSONObject()
            row.put("id", entry.id)
            row.put("contentType", entry.contentType)
            // `payload` holds the parsed JSON; `text` holds the plaintext
            // verbatim when it is not JSON, which no content type in use
            // produces but which keeps an unreadable object in the backup
            // rather than dropping it.
            val parsed = parseJson(entry.payload)
            if (parsed != null) row.put("payload", parsed) else row.put("text", entry.payload)
            objects.put(row)
        }

        val root = JSONObject()
        root.put("@type", ACCOUNT_EXPORT_TYPE)
        root.put("version", ACCOUNT_EXPORT_VERSION)
        root.put("exportedAt", exportedAt)
        root.put("account", JSONObject().apply {
            put("server", state.server)
            put("username", state.username)
            put("accountId", state.accountId)
            put("collectionId", state.collectionId)
            put("deviceId", state.deviceId)
        })
        root.put("objectCount", objects.length())
        root.put("objects", objects)
        // Omitted when there were none. A reader that sees it knows the backup
        // is short of the vault by that many objects.
        if (vault.unreadable > 0) root.put("unreadable", vault.unreadable)
        return root
    }

    private fun parseJson(payload: String): Any? {
        val trimmed = payload.trim()
        return try {
            when {
                trimmed.startsWith("{") -> JSONObject(trimmed)
                trimmed.startsWith("[") -> JSONArray(trimmed)
                else -> null
            }
        } catch (_: Exception) {
            null
        }
    }

    /** A filename carrying the account and the day, safe on every filesystem. */
    fun filename(username: String, date: String = Instant.now().toString().take(10)): String {
        val slug = username.lowercase()
            .replace(Regex("[^a-z0-9]+"), "-")
            .trim('-')
            .ifEmpty { "export" }
        return "sealbook-account-$slug-$date.json"
    }

    fun generate(state: DeviceState, vault: VaultExport): ExportData = ExportData(
        filename = filename(state.username),
        mime = "application/json",
        data = build(state, vault).toString(2),
    )
}
