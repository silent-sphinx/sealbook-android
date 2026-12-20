package com.sealbook.app

import com.sealbook.app.data.offline.emptyOutbox
import org.json.JSONArray
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.TrashNode
import uniffi.sealbook_core.TrashRehome
import uniffi.sealbook_core.trashExpired
import uniffi.sealbook_core.trashHidden
import uniffi.sealbook_core.trashPurgePlan
import uniffi.sealbook_core.trashRestorePlan
import uniffi.sealbook_core.trashRestoreWrite
import uniffi.sealbook_core.trashRoots
import uniffi.sealbook_core.trashWrite
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.CoreAccountSettingsDraft
import uniffi.sealbook_core.CoreAddressBookDraft
import uniffi.sealbook_core.CoreBookmarkCollection
import uniffi.sealbook_core.CoreBookmarkCollectionDraft
import uniffi.sealbook_core.CoreChatConversationDraft
import uniffi.sealbook_core.CoreChatPartDraft
import uniffi.sealbook_core.CoreDriveFileDraft
import uniffi.sealbook_core.CoreDriveFolderDraft
import uniffi.sealbook_core.CoreBookmarkDraft
import uniffi.sealbook_core.CoreCalendarDraft
import uniffi.sealbook_core.CoreCalendarEventDraft
import uniffi.sealbook_core.CoreContactDraft
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.CoreNoteDraft
import uniffi.sealbook_core.CoreSealedRow
import uniffi.sealbook_core.CoreTaskDraft
import uniffi.sealbook_core.CoreTaskList
import uniffi.sealbook_core.CoreTaskListDraft
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.MergeOutcome
import uniffi.sealbook_core.Outbox
import uniffi.sealbook_core.PendingWrite
import uniffi.sealbook_core.flushPlan
import uniffi.sealbook_core.localView
import uniffi.sealbook_core.mergePayload
import uniffi.sealbook_core.outboxPush
import uniffi.sealbook_core.addressBookParse
import uniffi.sealbook_core.addressBookWrite
import uniffi.sealbook_core.payloadUpgrade
import uniffi.sealbook_core.bookmarkCollectionParse
import uniffi.sealbook_core.chatConversationParse
import uniffi.sealbook_core.chatConversationWrite
import uniffi.sealbook_core.chatPartParse
import uniffi.sealbook_core.chatPartWrite
import uniffi.sealbook_core.CoreDriveName
import uniffi.sealbook_core.CoreDriveRename
import uniffi.sealbook_core.driveGiveBack
import uniffi.sealbook_core.driveKeepApart
import uniffi.sealbook_core.fileKindLabel
import uniffi.sealbook_core.fileOpensAsProgram
import uniffi.sealbook_core.fileRunsPrograms
import uniffi.sealbook_core.freeFileName
import uniffi.sealbook_core.isNumberedFileName
import uniffi.sealbook_core.safeFileName
import uniffi.sealbook_core.driveFileParse
import uniffi.sealbook_core.driveFileWrite
import uniffi.sealbook_core.driveFolderParse
import uniffi.sealbook_core.driveFolderWrite
import uniffi.sealbook_core.bookmarkCollectionTone
import uniffi.sealbook_core.bookmarkCollectionWrite
import uniffi.sealbook_core.bookmarkParse
import uniffi.sealbook_core.bookmarkWrite
import uniffi.sealbook_core.calendarParse
import uniffi.sealbook_core.calendarWrite
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.contactWrite
import uniffi.sealbook_core.eventParse
import uniffi.sealbook_core.eventWrite
import uniffi.sealbook_core.normalizeDueDate
import uniffi.sealbook_core.noteParse
import uniffi.sealbook_core.noteWrite
import uniffi.sealbook_core.notebookParse
import uniffi.sealbook_core.notebookTone
import uniffi.sealbook_core.notebookWrite
import uniffi.sealbook_core.openRow
import uniffi.sealbook_core.RowOutcome
import uniffi.sealbook_core.UnreadableReason
import uniffi.sealbook_core.settingsParse
import uniffi.sealbook_core.settingsWrite
import uniffi.sealbook_core.taskListParse
import uniffi.sealbook_core.taskListTone
import uniffi.sealbook_core.taskListWrite
import uniffi.sealbook_core.taskParse
import uniffi.sealbook_core.taskWrite
import uniffi.sealbook_core.unreadableRows

/**
 * Runs every case table named by the corpus manifest through core.
 *
 * A new case in a listed table needs no code here; a new operation needs one
 * entry in [operations].
 */
class CorpusTest {

    private inline fun <reified T> record(json: Any?): T = CoreJson.build(T::class.java, json)

    private inline fun <reified T> records(json: Any?): List<T> {
        val array = json as JSONArray
        return (0 until array.length()).map { record<T>(array.get(it)) }
    }

    private fun text(value: Any?): String? = if (value == null || value == JSONObject.NULL) null else value as String

    /** A row's outcome in serde's tagged form, which is how the fixture states it. */
    private fun outcome(result: RowOutcome): Any = when (result) {
        is RowOutcome.Object -> mapOf(
            "Object" to mapOf("content_type" to result.contentType, "payload" to result.payload),
        )
        is RowOutcome.Deleted -> "Deleted"
        is RowOutcome.Unreadable -> mapOf(
            "Unreadable" to mapOf("reason" to result.reason.name.lowercase().replaceFirstChar { it.uppercase() }),
        )
    }

    /** Row outcomes from serde's tagged form, the inverse of [outcome]. */
    private fun rowOutcomes(array: JSONArray): List<RowOutcome> = (0 until array.length()).map { index ->
        when (val item = array.get(index)) {
            "Deleted" -> RowOutcome.Deleted
            is JSONObject -> item.optJSONObject("Object")?.let {
                RowOutcome.Object(it.getString("content_type"), it.getString("payload"))
            } ?: RowOutcome.Unreadable(
                UnreadableReason.valueOf(item.getJSONObject("Unreadable").getString("reason").uppercase())
            )
            else -> error("not a row outcome: $item")
        }
    }

    /** A merge's outcome in serde's tagged form, which is how the fixture states it. */
    private fun merged(result: MergeOutcome): Any = when (result) {
        is MergeOutcome.Same -> "Same"
        is MergeOutcome.Merged -> mapOf(
            "Merged" to mapOf("payload" to result.payload, "overwrote" to result.overwrote),
        )
        is MergeOutcome.Conflict -> mapOf(
            "Conflict" to mapOf("payload" to result.payload, "copy" to result.copy),
        )
    }

    private val operations: Map<String, (List<Any?>) -> Any?> = mapOf(
        "sealed.open_row" to { a -> outcome(openRow(a[0] as String, a[1] as String, record<CoreSealedRow>(a[2]))) },
        "sealed.unreadable_rows" to { a ->
            try {
                mapOf("unreadable" to unreadableRows(rowOutcomes(a[0] as JSONArray)).toLong())
            } catch (error: CoreException) {
                mapOf("error" to error::class.simpleName)
            }
        },
        "task.write" to { a -> taskWrite(record<CoreTaskDraft>(a[0]), a[1] as String) },
        "task.parse" to { a -> taskParse(a[0] as String, a[1] as String) },
        "task.normalize_due" to { a -> normalizeDueDate(a[0] as String) },
        "task_list.write" to { a -> taskListWrite(record<CoreTaskListDraft>(a[0]), a[1] as String) },
        "task_list.parse" to { a -> taskListParse(a[0] as String, a[1] as String) },
        "task_list.tone" to { a -> taskListTone(records<CoreTaskList>(a[0]), a[1] as String) },
        "bookmark.write" to { a -> bookmarkWrite(record<CoreBookmarkDraft>(a[0]), a[1] as String) },
        "bookmark.parse" to { a -> bookmarkParse(a[0] as String, a[1] as String) },
        "bookmark_collection.write" to { a -> bookmarkCollectionWrite(record<CoreBookmarkCollectionDraft>(a[0]), a[1] as String) },
        "bookmark_collection.parse" to { a -> bookmarkCollectionParse(a[0] as String, a[1] as String) },
        "bookmark_collection.tone" to { a ->
            bookmarkCollectionTone(records<CoreBookmarkCollection>(a[0]), a[1] as String)
        },
        "note.write" to { a -> noteWrite(record<CoreNoteDraft>(a[0]), a[1] as String) },
        "note.parse" to { a -> noteParse(a[0] as String, a[1] as String) },
        "notebook.tone" to { a -> notebookTone(a[0] as String, text(a[1])) },
        "notebook.write" to { a -> notebookWrite(a[0] as String, text(a[1]), text(a[2]), a[3] as Boolean, a[4] as Boolean, text(a[5]), a[6] as String) },
        "notebook.parse" to { a -> notebookParse(a[0] as String, a[1] as String) },
        "calendar.write" to { a -> calendarWrite(record<CoreCalendarDraft>(a[0]), a[1] as String) },
        "calendar.parse" to { a -> calendarParse(a[0] as String, a[1] as String) },
        "event.write" to { a -> eventWrite(record<CoreCalendarEventDraft>(a[0]), a[1] as String) },
        "event.parse" to { a -> eventParse(a[0] as String, a[1] as String) },
        "contact.write" to { a -> contactWrite(record<CoreContactDraft>(a[0]), a[1] as String) },
        "contact.parse" to { a -> contactParse(a[0] as String, a[1] as String) },
        "address_book.write" to { a -> addressBookWrite(record<CoreAddressBookDraft>(a[0]), a[1] as String) },
        "drive_file.write" to { a -> driveFileWrite(record<CoreDriveFileDraft>(a[0]), a[1] as String) },
        "drive_file.parse" to { a -> driveFileParse(a[0] as String, a[1] as String) },
        "drive_folder.write" to { a -> driveFolderWrite(record<CoreDriveFolderDraft>(a[0]), a[1] as String) },
        "drive_folder.parse" to { a -> driveFolderParse(a[0] as String, a[1] as String) },
        "drive.keep_apart" to { a -> driveKeepApart(records<CoreDriveName>(a[0]), records<CoreDriveName>(a[1])) },
        "drive.give_back" to { a -> driveGiveBack(records<CoreDriveName>(a[0]), records<CoreDriveRename>(a[1])) },
        "file_name.free" to { a -> freeFileName(a[0] as String, records<String>(a[1])) },
        "file_name.is_numbered" to { a -> isNumberedFileName(a[0] as String, a[1] as String) },
        "file_name.safe" to { a -> safeFileName(a[0] as String) },
        "file_name.kind" to { a -> fileKindLabel(a[0] as String) },
        "file_name.runs_programs" to { a -> fileRunsPrograms(a[0] as String) },
        "file_name.opens_as_program" to { a -> fileOpensAsProgram(a[0] as String) },
        "chat_conversation.write" to { a -> chatConversationWrite(record<CoreChatConversationDraft>(a[0]), a[1] as String) },
        "chat_conversation.parse" to { a -> chatConversationParse(a[0] as String, a[1] as String) },
        "chat_part.write" to { a -> chatPartWrite(record<CoreChatPartDraft>(a[0]), a[1] as String) },
        "chat_part.parse" to { a -> chatPartParse(a[0] as String, a[1] as String) },
        "payload.upgrade" to { a -> payloadUpgrade(a[0] as String, a[1] as String) },
        "address_book.parse" to { a -> addressBookParse(a[0] as String, a[1] as String) },
        "settings.write" to { a -> settingsWrite(record<CoreAccountSettingsDraft>(a[0])) },
        "settings.parse" to { a -> settingsParse(a[0] as String) },
        "offline.outbox_push" to { a -> records<PendingWrite>(a[0]).fold(emptyOutbox(), ::outboxPush) },
        "offline.local_view" to { a -> localView(record<LocalVault>(a[0]), record<Outbox>(a[1])) },
        "offline.merge" to { a ->
            merged(mergePayload(a[0] as String, text(a[1]), a[2] as String, a[3] as String, a[4] as String))
        },
        "offline.flush_plan" to { a -> flushPlan(record<Outbox>(a[0]), record<LocalVault>(a[1]), a[2] as String, a[3] as String) },
        "trash.write" to { a -> trashWrite(record<CorePayloadKind>(a[0]), a[1] as String, a[2] as String) },
        "trash.restore_write" to { a ->
            trashRestoreWrite(record<CorePayloadKind>(a[0]), a[1] as String, a[2].takeIf { it != JSONObject.NULL }?.let { record<TrashRehome>(it) })
        },
        "trash.hidden" to { a -> trashHidden(records<TrashNode>(a[0])) },
        "trash.roots" to { a -> trashRoots(records<TrashNode>(a[0]), (a[1] as Number).toLong()) },
        "trash.restore_plan" to { a -> trashRestorePlan(records<TrashNode>(a[0]), a[1] as String) },
        "trash.purge_plan" to { a -> trashPurgePlan(records<TrashNode>(a[0]), records<String>(a[1])) },
        "trash.expired" to { a -> trashExpired(records<TrashNode>(a[0]), (a[1] as Number).toLong()) },
    )

    @Test
    fun `every listed case table matches core`() {
        val corpus = JSONObject(SharedFixtures.read("corpus.json"))
        val files = corpus.getJSONArray("fixtures")
        var ran = 0
        for (f in 0 until files.length()) {
            val entry = files.getJSONObject(f)
            val file = entry.getString("file")
            val fixture = JSONObject(SharedFixtures.read(file))
            val tables = entry.getJSONArray("tables")
            for (t in 0 until tables.length()) {
                val table = tables.getJSONObject(t)
                val name = table.getString("table")
                val operation = operations[table.getString("op")]
                assertNotNull("no operation ${table.getString("op")}", operation)
                val args = table.getJSONArray("args")
                val rows = fixture.getJSONArray(name)
                for (r in 0 until rows.length()) {
                    val row = rows.getJSONObject(r)
                    val given = (0 until args.length()).map {
                        when (val arg = args.get(it)) {
                            is JSONObject -> arg.get("value")
                            "\$now" -> fixture.getString("now")
                            else -> row.opt(arg as String)
                        }
                    }
                    assertEquals(
                        // Rows of one-line rules carry no case name, so the row stands in for it.
                        "$file $name: ${row.optString("case", row.toString())}",
                        CoreJson.canon(row.opt(table.getString("expect"))),
                        CoreJson.canon(CoreJson.tree(operation!!(given))),
                    )
                    ran++
                }
            }
        }
        assertTrue(ran > 0)
    }
}
