package com.sealbook.app.data.api

import android.content.Context
import android.content.SharedPreferences
import com.sealbook.app.data.model.Session
import uniffi.sealbook_core.LocalObject
import uniffi.sealbook_core.attachmentReferences

/**
 * Deletes stored files nothing in the vault references any more, at most once a
 * day per collection. The server is content-blind, so only a client can tell
 * which files are orphaned.
 */
object AttachmentSweep {

    const val SWEEP_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private const val PREFS = "sealbook_attachment_sweep"

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * Every attachment id the objects carry, whatever their kind, or null when
     * an entry could not be read, since it may name a file.
     */
    fun referencedIds(objects: List<LocalObject>): Set<String>? {
        val ids = HashSet<String>()
        for (obj in objects) {
            if (obj.tombstone) continue
            val found = attachmentReferences(obj.contentType, obj.payload)
            if (found.unread > 0u) return null
            ids += found.ids
        }
        return ids
    }

    /**
     * Sweeps if a day has passed since the last attempt. [objects] must be the
     * server's copy and this device's queued view together, so a write not yet
     * sent keeps its files. [uploading] gives the files of uploads that have no
     * object yet, and is only asked when a sweep is due. Returns the number removed, or null when skipped.
     */
    suspend fun sweepIfDue(
        session: Session,
        objects: List<LocalObject>,
        now: Long = System.currentTimeMillis(),
        uploading: suspend () -> Set<String> = { emptySet() },
        sweep: suspend (Set<String>, Long) -> Int = { referenced, nowSecs ->
            AttachmentClient(session).sweepOrphans(referenced, nowSecs)
        },
    ): Int? {
        val store = prefs ?: return null
        val key = session.state.collectionId
        if (now - store.getLong(key, 0L) < SWEEP_INTERVAL_MS) return null
        val referenced = referencedIds(objects) ?: return null
        store.edit().putLong(key, now).apply()
        return sweep(referenced + uploading(), now / 1000)
    }
}
