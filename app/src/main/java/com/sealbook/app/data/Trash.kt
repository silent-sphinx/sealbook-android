package com.sealbook.app.data

import com.sealbook.app.data.drive.putKeepingApart
import com.sealbook.app.data.model.VaultObject
import com.sealbook.app.data.offline.Queued
import com.sealbook.app.data.payload.KINDS_BY_CONTENT_TYPE
import com.sealbook.app.data.payload.kindOf
import com.sealbook.app.data.repository.ParseMemo
import com.sealbook.app.data.repository.VaultRepository
import uniffi.sealbook_core.CoreDriveRename
import uniffi.sealbook_core.CorePayloadKind
import uniffi.sealbook_core.TrashNode
import uniffi.sealbook_core.TrashRoot
import uniffi.sealbook_core.addressBookParse
import uniffi.sealbook_core.bookmarkCollectionParse
import uniffi.sealbook_core.bookmarkParse
import uniffi.sealbook_core.calendarParse
import uniffi.sealbook_core.contactParse
import uniffi.sealbook_core.driveFileParse
import uniffi.sealbook_core.driveFolderParse
import uniffi.sealbook_core.eventParse
import uniffi.sealbook_core.noteParse
import uniffi.sealbook_core.notebookParse
import uniffi.sealbook_core.taskListParse
import uniffi.sealbook_core.taskParse
import uniffi.sealbook_core.trashExpired
import uniffi.sealbook_core.trashHidden
import uniffi.sealbook_core.trashNode
import uniffi.sealbook_core.trashPurgePlan
import uniffi.sealbook_core.trashRestorePlan
import uniffi.sealbook_core.trashRestoreWrite
import uniffi.sealbook_core.trashRoots
import uniffi.sealbook_core.trashWrite
import java.time.Instant

/** What the trash holds: the trashed objects with everything inside them, and core's nodes for the vault. */
data class TrashState(
    val objects: List<VaultObject> = emptyList(),
    val nodes: List<TrashNode> = emptyList(),
)

/** Which tab's trash an item belongs in. */
enum class TrashTab(val kinds: Set<CorePayloadKind>) {
    CONTACTS(setOf(CorePayloadKind.CONTACT, CorePayloadKind.ADDRESS_BOOK)),
    CALENDAR(setOf(CorePayloadKind.CALENDAR_EVENT, CorePayloadKind.CALENDAR)),
    NOTES(setOf(CorePayloadKind.NOTE, CorePayloadKind.NOTEBOOK)),
    BOOKMARKS(setOf(CorePayloadKind.BOOKMARK, CorePayloadKind.BOOKMARK_COLLECTION)),
    TASKS(setOf(CorePayloadKind.TASK, CorePayloadKind.TASK_LIST)),
    DRIVE(setOf(CorePayloadKind.DRIVE_FILE, CorePayloadKind.DRIVE_FOLDER)),
}

/** One row of a tab's trash. */
data class TrashEntry(val root: TrashRoot, val title: String)

/**
 * The trash, applied with core's rules: an item is out of every view while it,
 * a parent or its container carries a `trashedAt` stamp. Trashing and
 * restoring are ordinary writes; deleting for good is the tombstone write.
 */
object TrashRules {
    /** Every stamped payload carries this, `sealbook:trashedAt` on a card included. */
    private const val MARK = "trashedAt"

    /** Every client recreates a default container it cannot find, so one in the trash would come back empty. */
    private val DEFAULT_CONTAINER_IDS = setOf(
        "00000000-0000-0000-0000-000000000001",
        "00000000-0000-0000-0000-000000000002",
        "00000000-0000-0000-0000-000000000003",
        "00000000-0000-0000-0000-000000000005",
        "00000000-0000-0000-0000-000000000006",
        "00000000-0000-0000-0000-000000000007",
    )

    private val CONTENT_TYPES = KINDS_BY_CONTENT_TYPE.entries.associate { (type, kind) -> kind to type }

    fun contentTypeOf(kind: CorePayloadKind): String = CONTENT_TYPES.getValue(kind)

    fun isDefaultContainer(id: String): Boolean = id in DEFAULT_CONTAINER_IDS

    private fun node(obj: VaultObject, memo: ParseMemo?): TrashNode? {
        val build = { o: VaultObject -> Optional(trashNode(o.id, kindOf(o.contentType, o.payload), o.payload)) }
        return (memo?.of("trash", obj, build) ?: build(obj)).value
    }

    /** Boxes a nullable parse, since [ParseMemo] holds only non-null values. */
    private class Optional(val value: TrashNode?)

    /**
     * Splits listed objects into the live ones and the trash. The common case,
     * nothing stamped, is one substring scan and no call into core.
     */
    fun split(objects: List<VaultObject>, memo: ParseMemo? = null): Pair<List<VaultObject>, TrashState> {
        if (objects.none { it.payload.contains(MARK) }) return objects to TrashState()
        val nodes = objects.mapNotNull { node(it, memo) }
        val hidden = trashHidden(nodes).toHashSet()
        if (hidden.isEmpty()) return objects to TrashState(nodes = nodes)
        val (trashed, live) = objects.partition { it.id in hidden }
        return live to TrashState(trashed, nodes)
    }

    /** Ids out of every view, for a reader that lists objects itself, such as the contact sync. */
    fun hidden(objects: List<VaultObject>): Set<String> {
        if (objects.none { it.payload.contains(MARK) }) return emptySet()
        return trashHidden(objects.mapNotNull { node(it, null) }).toHashSet()
    }

    /** What one tab's trash lists, newest first. */
    fun entries(trash: TrashState, tab: TrashTab, nowSecs: Long = Instant.now().epochSecond): List<TrashEntry> {
        if (trash.objects.isEmpty()) return emptyList()
        val byId = trash.objects.associateBy { it.id }
        return trashRoots(trash.nodes, nowSecs)
            .filter { it.kind in tab.kinds }
            .map { root -> TrashEntry(root, byId[root.id]?.let { titleOf(root.kind, it) } ?: root.id) }
    }

    fun titleOf(kind: CorePayloadKind, obj: VaultObject): String = when (kind) {
        CorePayloadKind.CONTACT -> contactParse(obj.id, obj.payload).displayName
        CorePayloadKind.ADDRESS_BOOK -> addressBookParse(obj.id, obj.payload).name
        CorePayloadKind.CALENDAR -> calendarParse(obj.id, obj.payload).name
        CorePayloadKind.CALENDAR_EVENT -> eventParse(obj.id, obj.payload).title
        CorePayloadKind.NOTEBOOK -> notebookParse(obj.id, obj.payload).name
        CorePayloadKind.NOTE -> noteParse(obj.id, obj.payload).title
        CorePayloadKind.TASK_LIST -> taskListParse(obj.id, obj.payload).name
        CorePayloadKind.TASK -> taskParse(obj.id, obj.payload).title
        CorePayloadKind.BOOKMARK_COLLECTION -> bookmarkCollectionParse(obj.id, obj.payload).name
        CorePayloadKind.BOOKMARK -> bookmarkParse(obj.id, obj.payload).title
        CorePayloadKind.DRIVE_FOLDER -> driveFolderParse(obj.id, obj.payload).name
        CorePayloadKind.DRIVE_FILE -> driveFileParse(obj.id, obj.payload).name
        else -> obj.id
    }

    /** The writes that put [objects] in the trash, each taking what is inside it along. */
    fun trashWrites(objects: List<VaultObject>, now: String = Instant.now().toString()): List<Queued> {
        require(objects.none { isDefaultContainer(it.id) }) { "A default container cannot be deleted." }
        return objects.map { obj ->
            val kind = kindOf(obj.contentType, obj.payload)
            Queued(obj.id, obj.contentType, trashWrite(kind, obj.payload, now))
        }
    }

    /** The write that takes [id] out of the trash, out of a parent or container still in there. */
    fun restoreWrite(trash: TrashState, id: String): Queued {
        val obj = trash.objects.first { it.id == id }
        val kind = kindOf(obj.contentType, obj.payload)
        val rehome = trashRestorePlan(trash.nodes, id)
        return Queued(obj.id, obj.contentType, trashRestoreWrite(kind, obj.payload, rehome))
    }

    /** The tombstones that delete [ids], and everything inside them, for good. */
    fun purgeWrites(trash: TrashState, ids: List<String>): List<Queued> {
        val kinds = trash.nodes.associate { it.id to it.kind }
        return trashPurgePlan(trash.nodes, ids).mapNotNull { id ->
            kinds[id]?.let { Queued(id, contentTypeOf(it), "", tombstone = true) }
        }
    }

    /** The roots past the retention period. */
    fun expired(trash: TrashState, nowSecs: Long = Instant.now().epochSecond): List<String> =
        if (trash.objects.isEmpty()) emptyList() else trashExpired(trash.nodes, nowSecs)
}

/** Moves [objects] to the trash in one batch. */
suspend fun VaultRepository.trash(objects: List<VaultObject>) = putAll(TrashRules.trashWrites(objects))

/** Moves the listed objects with these ids to the trash. */
suspend fun VaultRepository.trashIds(ids: Collection<String>) {
    val wanted = ids.toSet()
    trash(state.value.objects.filter { it.id in wanted })
}

/** Takes [id] out of the trash. A drive item whose name was taken meanwhile gets another, which is returned. */
suspend fun VaultRepository.restore(id: String): List<CoreDriveRename> =
    putKeepingApart(listOf(TrashRules.restoreWrite(state.value.trash, id)))

suspend fun VaultRepository.purge(ids: List<String>) = putAll(TrashRules.purgeWrites(state.value.trash, ids))

/**
 * Deletes for good, at most once a day per collection, whatever has been in
 * the trash past the retention period. Any client may run it: the server
 * cannot read a stamp, and tombstoning twice is harmless.
 */
object TrashSweep {
    const val SWEEP_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private const val PREFS = "sealbook_trash_sweep"

    private var prefs: android.content.SharedPreferences? = null

    fun init(context: android.content.Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, android.content.Context.MODE_PRIVATE)
    }

    /** Returns how many objects were deleted, or null when skipped. */
    suspend fun sweepIfDue(repository: VaultRepository, now: Long = System.currentTimeMillis()): Int? {
        val store = prefs ?: return null
        val key = repository.session.state.collectionId
        if (now - store.getLong(key, 0L) < SWEEP_INTERVAL_MS) return null
        store.edit().putLong(key, now).apply()
        val trash = repository.state.value.trash
        val writes = TrashRules.purgeWrites(trash, TrashRules.expired(trash, now / 1000))
        repository.putAll(writes)
        return writes.size
    }
}
