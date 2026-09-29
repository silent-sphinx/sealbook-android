package com.sealbook.app.data.crypto

import android.util.Base64
import java.nio.ByteBuffer
import java.security.MessageDigest
import java.util.UUID

private const val ALPHABET = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"

/**
 * Characters in the code, matching `PAIR_CONFIRMATION_LEN` on the server.
 *
 * Five bits each, so the code carries 130 bits of the digest. The server rejects
 * anything shorter at compile time: a code the two sides disagree about the length
 * of never matches, and the mismatch looks like a failed handshake rather than the
 * version skew it is.
 */
private const val PAIR_CONFIRMATION_LEN = 26

fun pairConfirmationCode(
    pairId: String,
    deviceId: String,
    mldsaPk: String,
    ed25519Pk: String,
    hpkePk: String,
): String {
    val pairBytes = uuidBytes(UUID.fromString(pairId))
    val deviceBytes = uuidBytes(UUID.fromString(deviceId))
    val digest = MessageDigest.getInstance("SHA-256").digest(
        "sealbook-pair-confirm-v1".toByteArray(Charsets.UTF_8) +
            pairBytes + deviceBytes +
            decode(mldsaPk) + decode(ed25519Pk) + decode(hpkePk)
    )
    return buildString(PAIR_CONFIRMATION_LEN) {
        repeat(PAIR_CONFIRMATION_LEN) { index ->
            var value = 0
            repeat(5) { bit ->
                val bitIndex = index * 5 + bit
                value = value or (((digest[bitIndex / 8].toInt() ushr (bitIndex % 8)) and 1) shl bit)
            }
            append(ALPHABET[value])
        }
    }
}

private fun uuidBytes(value: UUID): ByteArray = ByteBuffer.allocate(16)
    .putLong(value.mostSignificantBits)
    .putLong(value.leastSignificantBits)
    .array()

private fun decode(value: String): ByteArray =
    Base64.decode(value, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
