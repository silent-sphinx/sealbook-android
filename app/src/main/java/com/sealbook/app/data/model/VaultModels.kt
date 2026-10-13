package com.sealbook.app.data.model

/** One live object, opened. */
data class VaultObject(
    val id: String,
    val contentType: String,
    val payload: String,
    /**
     * The sealed bytes this object was opened from, and their padded size, for
     * the one view that reports how much of the vault a record occupies. Absent
     * for an object read back from the offline snapshot, which holds plaintext.
     */
    val ciphertext: String = "",
    val paddedSize: Long = 0L,
)

/** Every live object this device could open, and how many it could not. */
data class VaultExport(
    val objects: List<VaultObject>,
    val unreadable: Int,
)
