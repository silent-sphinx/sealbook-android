package com.sealbook.app.data.api

import android.content.Context
import android.content.SharedPreferences
import com.sealbook.app.data.model.JSCONTACT_CONTENT_TYPE
import com.sealbook.app.data.model.NOTE_CONTENT_TYPE
import com.sealbook.app.data.model.Session
import org.json.JSONArray
import org.json.JSONObject
import uniffi.sealbook_core.LocalObject

/**
 * Deletes stored photos no note or contact references any more, at most once a
 * day per collection, as the web client's `attachmentSweep.ts` does. The server
 * is content-blind, so only a client can tell which photos are orphaned.
 */
object AttachmentSweep {

    const val SWEEP_INTERVAL_MS = 24 * 60 * 60 * 1000L

    private const val PREFS = "sealbook_attachment_sweep"

    private var prefs: SharedPreferences? = null

    fun init(context: Context) {
        prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    }

    /**
     * Every attachment id the objects carry, or null when a note or contact
     * could not be read as JSON, since it may reference a photo.
     */
    fun referencedIds(objects: List<LocalObject>): Set<String>? {
        val ids = HashSet<String>()
        for (obj in objects) {
            if (obj.tombstone) continue
            val key = when (obj.contentType) {
                NOTE_CONTENT_TYPE -> "attachments"
                JSCONTACT_CONTENT_TYPE -> "sealbook:attachments"
                else -> continue
            }
            val entries = try {
                JSONObject(obj.payload).optJSONArray(key) ?: JSONArray()
            } catch (_: Exception) {
                return null
            }
            for (index in 0 until entries.length()) {
                val id = entries.optJSONObject(index)?.optString("id").orEmpty()
                if (id.isNotEmpty()) ids += id
            }
        }
        return ids
    }

    /**
     * Sweeps if a day has passed since the last attempt. [objects] must be the
     * server's copy and this device's queued view together, so a write not yet
     * sent keeps its photos. Returns the number removed, or null when skipped.
     */
    suspend fun sweepIfDue(
        session: Session,
        objects: List<LocalObject>,
        now: Long = System.currentTimeMillis(),
        sweep: suspend (Set<String>, Long) -> Int = { referenced, nowSecs ->
            AttachmentClient(session).sweepOrphans(referenced, nowSecs)
        },
    ): Int? {
        val store = prefs ?: return null
        val key = session.state.collectionId
        if (now - store.getLong(key, 0L) < SWEEP_INTERVAL_MS) return null
        val referenced = referencedIds(objects) ?: return null
        store.edit().putLong(key, now).apply()
        return sweep(referenced, now / 1000)
    }
}
