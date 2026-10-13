package com.sealbook.app.data.payload

import org.json.JSONObject

/** Mirrors `version` in `sealbook/crates/sealbook-protocol/src/version.rs`. */
const val PAYLOAD_SCHEMA_VERSION = "1.0"

/**
 * Whether a payload declaring [declared] can be read by this build.
 *
 * Any minor within this major is readable, since a minor bump may only add a
 * field an older reader can leave alone. A missing or unparsable version is
 * readable too: every field is optional, so the parse degrades rather than
 * refusing. A newer major is not, because that is the case where a field this
 * build does understand may have changed meaning.
 */
fun payloadSchemaReadable(declared: String?): Boolean {
    if (declared == null) return true
    val major = declared.substringBefore('.').toIntOrNull() ?: return true
    return major <= PAYLOAD_SCHEMA_VERSION.substringBefore('.').toInt()
}

/**
 * Serialises a payload, carrying through any field of [previousRaw] that this
 * build does not own.
 *
 * [owned] is every key this build manages, not just the ones being written this
 * time: a serialiser omits an empty optional field rather than writing null, so
 * deriving the set from [fields] would carry the previous value of a field the
 * user has just cleared back in and resurrect it.
 *
 * Without this, a field written by a newer client is destroyed the first time an
 * older one saves over it, which is silent data loss rather than a version error
 * anyone would see.
 */
fun mergePayload(
    previousRaw: String?,
    fields: JSONObject,
    owned: Collection<String>,
): String {
    val merged = JSONObject()
    for ((key, value) in carriedFields(previousRaw, owned)) {
        merged.put(key, value)
    }
    val keys = fields.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        merged.put(key, fields.get(key))
    }
    return merged.toString()
}

private fun carriedFields(
    previousRaw: String?,
    owned: Collection<String>,
): Map<String, Any> {
    if (previousRaw.isNullOrBlank()) return emptyMap()
    val parsed = try {
        JSONObject(previousRaw)
    } catch (_: Exception) {
        return emptyMap()
    }
    val ours = owned.toSet()
    val carried = linkedMapOf<String, Any>()
    val keys = parsed.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        if (key !in ours && !parsed.isNull(key)) {
            carried[key] = parsed.get(key)
        }
    }
    return carried
}
