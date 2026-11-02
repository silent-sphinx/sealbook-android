package com.sealbook.app.data.export

import com.sealbook.app.data.model.DeviceState
import com.sealbook.app.data.model.VaultExport
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreExportAccount
import uniffi.sealbook_core.CoreExportObject
import uniffi.sealbook_core.accountExportFilename
import uniffi.sealbook_core.accountExportParse
import uniffi.sealbook_core.accountExportWrite
import java.time.Instant

/**
 * The whole vault as one JSON document, written by `sealbook-core` so that an
 * export from here, from `sealbook-web` and from the CLI are the same document.
 */
object AccountExport {

    data class ExportData(val filename: String, val mime: String, val data: String)

    fun build(
        state: DeviceState,
        vault: VaultExport,
        exportedAt: String = Instant.now().toString(),
    ): String = accountExportWrite(
        CoreExportAccount(
            server = state.server,
            username = state.username,
            accountId = state.accountId,
            collectionId = state.collectionId,
            deviceId = state.deviceId,
        ),
        vault.objects.map { CoreExportObject(it.id, it.contentType, it.payload) },
        vault.unreadable.toUInt(),
        exportedAt,
    )

    fun filename(username: String, day: String = Instant.now().toString().take(10)): String =
        accountExportFilename(username, day)

    fun generate(state: DeviceState, vault: VaultExport): ExportData = ExportData(
        filename = filename(state.username),
        mime = "application/json",
        data = build(state, vault),
    )

    /**
     * An export file read back for a restore. [unreadable] counts objects the
     * exporting device could not open, which the file therefore does not hold.
     */
    data class Restore(
        val objects: List<CoreExportObject>,
        val source: String,
        val unreadable: Int,
    )

    /** Reads an export file, throwing [IllegalArgumentException] with core's reason it cannot be restored. */
    fun parse(document: String): Restore = try {
        accountExportParse(document).let { Restore(it.objects, it.source, it.unreadable.toInt()) }
    } catch (error: CoreException.Malformed) {
        throw IllegalArgumentException(error.detail)
    }
}
