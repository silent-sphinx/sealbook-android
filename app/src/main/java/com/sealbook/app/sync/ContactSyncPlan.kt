package com.sealbook.app.sync

import java.security.MessageDigest

/** A raw contact already on the phone under one Sealbook account. */
data class DeviceRawContact(
    val rawId: Long,
    val sourceId: String?,
    val fingerprint: String?,
    val deleted: Boolean = false,
)

data class ContactSyncPlan<T>(
    val inserts: List<T>,
    val updates: List<Pair<Long, T>>,
    val deletes: List<Long>,
    val unchanged: Int,
    val kept: Int = 0,
) {
    val writes: Int get() = inserts.size + updates.size + deletes.size
}

/**
 * Diffs the phone's rows for one account against the vault's contacts for that
 * book. The vault is the source of truth: rows the phone marked deleted, rows
 * with no source id, and duplicates of a source id are all removed, and a
 * contact whose fingerprint differs is rewritten in place so its raw contact id
 * (and anything the phone hangs off it, like favourites) survives.
 *
 * With [keepMissing], a contact absent from [vault] stays on the phone: the
 * vault read was incomplete, so absence does not mean it was deleted.
 */
fun <T> planContactSync(
    device: List<DeviceRawContact>,
    vault: List<T>,
    idOf: (T) -> String,
    fingerprintOf: (T) -> String,
    keepMissing: Boolean = false,
): ContactSyncPlan<T> {
    val deletes = mutableListOf<Long>()
    val bySource = LinkedHashMap<String, DeviceRawContact>()
    for (row in device) {
        val source = row.sourceId
        if (row.deleted || source.isNullOrEmpty() || source in bySource) {
            deletes += row.rawId
        } else {
            bySource[source] = row
        }
    }

    val inserts = mutableListOf<T>()
    val updates = mutableListOf<Pair<Long, T>>()
    var unchanged = 0
    val seen = HashSet<String>()
    for (item in vault) {
        val id = idOf(item)
        if (!seen.add(id)) continue
        val row = bySource.remove(id)
        when {
            row == null -> inserts += item
            row.fingerprint == fingerprintOf(item) -> unchanged++
            else -> updates += row.rawId to item
        }
    }
    if (!keepMissing) bySource.values.mapTo(deletes) { it.rawId }
    val kept = if (keepMissing) bySource.size else 0
    return ContactSyncPlan(inserts, updates, deletes, unchanged, kept)
}

/** Bump when the phone-side mapping changes, so every contact is rewritten once. */
private const val CONTACT_MAPPING_VERSION = 3

/** [fieldsKey] is part of the hash so changing which fields sync rewrites every contact once. */
fun contactFingerprint(payload: String, fieldsKey: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
        .digest("$CONTACT_MAPPING_VERSION:$fieldsKey:$payload".toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(it) }
}
