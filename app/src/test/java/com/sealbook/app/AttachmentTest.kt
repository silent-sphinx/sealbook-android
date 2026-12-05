package com.sealbook.app

import com.sealbook.app.data.api.chunkPlaintext
import com.sealbook.app.data.api.unpadded
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import uniffi.sealbook_core.AttachmentPlan
import uniffi.sealbook_core.AttachmentRefusal
import uniffi.sealbook_core.AttachmentRow
import uniffi.sealbook_core.CoreDeviceState
import uniffi.sealbook_core.CoreException
import uniffi.sealbook_core.SweepCursor
import uniffi.sealbook_core.attachmentChunkDigest
import uniffi.sealbook_core.attachmentChunkNonce
import uniffi.sealbook_core.attachmentChunkPath
import uniffi.sealbook_core.attachmentCommitAccept
import uniffi.sealbook_core.attachmentCommitRequest
import uniffi.sealbook_core.attachmentContentHash
import uniffi.sealbook_core.attachmentCreateRequest
import uniffi.sealbook_core.attachmentDeleteRequest
import uniffi.sealbook_core.attachmentLimits
import uniffi.sealbook_core.attachmentMetaAccept
import uniffi.sealbook_core.attachmentMetaRequest
import uniffi.sealbook_core.attachmentPlan
import uniffi.sealbook_core.attachmentRanges
import uniffi.sealbook_core.attachmentSweepOrphans
import uniffi.sealbook_core.attachmentSweepPage
import uniffi.sealbook_core.attachmentSweepRequest
import uniffi.sealbook_core.attachmentSweepStart
import uniffi.sealbook_core.attachmentVerify
import uniffi.sealbook_core.openAttachmentChunk
import uniffi.sealbook_core.sealAttachmentChunk
import java.util.Base64

/**
 * The shared attachment fixture, through the same core the CLI and the web
 * client run.
 *
 * Held to the same document as `sealbook-core/tests/attachments.rs` and
 * `sealbook-web/src/lib/attachmentParity.test.ts`. This app has no byte
 * transport yet, so nothing here moves a chunk over HTTP; what it proves is
 * that when it does, its chunk counts, paths, hashes and refusals will be the
 * other two clients' and not a third set.
 */
class AttachmentTest {

    private val fixture = JSONObject(SharedFixtures.read("attachments/attachments.json"))
    private val collectionId: String = fixture.getString("collection_id")
    private val attachmentId: String = fixture.getString("attachment_id")
    private val key: String = fixture.getString("key")
    private val other = "33333333-3333-4333-8333-333333333333"

    /** A device state and a challenge, as the signed create, commit and delete rounds take them. */
    private val state = CoreDeviceState(
        server = "https://example.test",
        username = "alice",
        accountId = "55555555-5555-4555-8555-555555555555",
        collectionId = collectionId,
        deviceId = "66666666-6666-4666-8666-666666666666",
        sessionToken = null,
        hpkeSk = ByteArray(32) { 7 },
        mldsaSeed = ByteArray(32) { 1 },
        ed25519Sk = ByteArray(32) { 11 },
        manifestSeq = 0u,
        rosterSeq = 0u,
        rosterTranscript = ByteArray(32) { 6 },
    )

    private val challengeBody: String = JSONObject()
        .put("challenge_id", "44444444-4444-4444-8444-444444444444")
        .put("challenge", b64(ByteArray(32) { 5 }))
        .toString()

    private fun b64(bytes: ByteArray): String =
        Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    private fun unb64(text: String): ByteArray =
        Base64.getUrlDecoder().decode(text)

    /** The refusal's name, which is what the fixture pins rather than its wording. */
    private fun refusalOf(run: () -> Unit): String =
        try {
            run()
            "no refusal"
        } catch (e: CoreException.Attachment) {
            when (e.refusal) {
                is AttachmentRefusal.Empty -> "Empty"
                is AttachmentRefusal.TooLarge -> "TooLarge"
                is AttachmentRefusal.ChunkCount -> "ChunkCount"
                is AttachmentRefusal.State -> "State"
                is AttachmentRefusal.MissingNonce -> "MissingNonce"
                is AttachmentRefusal.Key -> "Key"
            }
        } catch (_: CoreException.AttachmentIntegrity) {
            "Integrity"
        } catch (e: CoreException) {
            e::class.simpleName ?: "CoreException"
        }

    private fun planOf(size: Long, paddedSize: Long = size, chunkCount: UInt? = null): AttachmentPlan {
        val chunkSize = attachmentLimits().chunkSize
        return AttachmentPlan(
            attachmentId = attachmentId,
            key = key,
            chunkSize = chunkSize,
            chunkCount = chunkCount
                ?: ((paddedSize + chunkSize.toLong() - 1) / chunkSize.toLong()).toUInt(),
            byteSize = size.toULong(),
            paddedSize = paddedSize.toULong(),
        )
    }

    private fun metaBody(id: String, state: String, chunkCount: Int): String =
        JSONObject()
            .put("attachment_id", id)
            .put("state", state)
            .put("chunk_size", attachmentLimits().chunkSize.toLong())
            .put("chunk_count", chunkCount)
            .put("total_ciphertext_size", 64)
            .put("created_at", 10)
            .toString()

    @Test
    fun `the limits are the protocol's`() {
        val limits = attachmentLimits()
        val expected = fixture.getJSONObject("limits")
        assertEquals(expected.getLong("max_size"), limits.maxSize.toLong())
        assertEquals(expected.getInt("chunk_size"), limits.chunkSize.toInt())
        assertEquals(expected.getString("nonce_header"), limits.nonceHeader)
        assertEquals(expected.getInt("nonce_len"), limits.nonceLen.toInt())
        assertEquals(expected.getLong("orphan_grace_secs"), limits.orphanGraceSecs)
    }

    @Test
    fun `a size becomes the chunk count the server derives`() {
        val plans = fixture.getJSONArray("plans")
        val max = fixture.getJSONObject("limits").getLong("max_size")
        for (i in 0 until plans.length()) {
            val entry = plans.getJSONObject(i)
            val size = entry.getLong("size")
            if (size == 0L || size > max) continue
            val plan = attachmentPlan(size.toULong())
            assertEquals("size $size", entry.getInt("chunk_count"), plan.chunkCount.toInt())
            assertEquals(size, plan.byteSize.toLong())
            assertEquals(entry.getLong("padded_size"), plan.paddedSize.toLong())
        }
    }

    @Test
    fun `the ranges cover the plaintext once and in order`() {
        val plans = fixture.getJSONArray("plans")
        for (i in 0 until plans.length()) {
            val entry = plans.getJSONObject(i)
            val expected = entry.optJSONArray("ranges") ?: continue
            val size = entry.getLong("size")
            val ranges = attachmentRanges(
                planOf(size, entry.getLong("padded_size"), entry.getInt("chunk_count").toUInt()),
            )
            assertEquals("size $size", expected.length(), ranges.size)
            ranges.forEachIndexed { index, range ->
                val pair = expected.getJSONArray(index)
                assertEquals(pair.getLong(0), range.start.toLong())
                assertEquals(pair.getLong(1), range.end.toLong())
                assertEquals(pair.getLong(2), range.len.toLong())
                assertEquals(index, range.index.toInt())
            }
            assertEquals(size, ranges.last().end.toLong())
        }
    }

    @Test
    fun `chunks are sent padded and the padding comes off again`() {
        val chunk = attachmentLimits().chunkSize.toInt()
        for (size in listOf(1_000_003, chunk + 1)) {
            val file = ByteArray(size) { (it % 251 + 1).toByte() }
            val plan = attachmentPlan(size.toULong())
            val sent = attachmentRanges(plan).map { chunkPlaintext(file, it) }
            val padded = sent.fold(ByteArray(0)) { all, next -> all + next }

            assertTrue(plan.paddedSize.toInt() > size)
            assertEquals(plan.paddedSize.toInt(), padded.size)
            assertTrue(padded.drop(size).all { it == 0.toByte() })
            assertArrayEquals(file, unpadded(attachmentId, size.toULong(), padded))
            // A photo uploaded before padding decrypts to exactly its size.
            assertArrayEquals(file, unpadded(attachmentId, size.toULong(), file))
            assertEquals(
                "Integrity",
                refusalOf { unpadded(attachmentId, size.toULong(), file.copyOf(size - 1)) },
            )
        }
    }

    @Test
    fun `an empty attachment is refused rather than sent`() {
        assertEquals("Empty", refusalOf { attachmentPlan(0uL) })
    }

    @Test
    fun `an attachment over the protocol ceiling is refused`() {
        val over = attachmentLimits().maxSize + 1uL
        assertEquals("TooLarge", refusalOf { attachmentPlan(over) })
    }

    @Test
    fun `the rounds use the paths the fixture pins`() {
        val paths = fixture.getJSONObject("paths")
        assertEquals(
            paths.getString("create"),
            attachmentCreateRequest(state, collectionId, planOf(1), challengeBody).path,
        )
        assertEquals(
            paths.getString("chunk"),
            attachmentChunkPath(collectionId, attachmentId, 0u),
        )
        assertEquals(
            paths.getString("commit"),
            attachmentCommitRequest(state, collectionId, attachmentId, challengeBody).path,
        )
        assertEquals(
            paths.getString("meta"),
            attachmentMetaRequest(collectionId, attachmentId).path,
        )
        assertEquals(
            paths.getString("delete"),
            attachmentDeleteRequest(state, collectionId, attachmentId, challengeBody).path,
        )
        assertEquals(
            paths.getString("list"),
            attachmentSweepRequest(collectionId, attachmentSweepStart()).path,
        )
        assertEquals(
            paths.getString("list_after"),
            attachmentSweepRequest(
                collectionId,
                SweepCursor(after = attachmentId, seen = listOf(attachmentId)),
            ).path,
        )
    }

    @Test
    fun `a commit the server left pending is not reported as done`() {
        val pending = JSONObject()
            .put("attachment_id", attachmentId)
            .put("state", "pending")
            .toString()
        assertEquals("State", refusalOf { attachmentCommitAccept(attachmentId, pending) })

        val done = JSONObject()
            .put("attachment_id", attachmentId)
            .put("state", "committed")
            .toString()
        attachmentCommitAccept(attachmentId, done)
    }

    /**
     * The record's count is the one every chunk's AAD was built over, so a
     * server offering another number is offering a different attachment.
     */
    @Test
    fun `a server that names another chunk count is refused before any bytes`() {
        val body = metaBody(attachmentId, "committed", 7)
        assertEquals("ChunkCount", refusalOf { attachmentMetaAccept(attachmentId, 3u, body) })
        attachmentMetaAccept(attachmentId, 7u, body)
    }

    @Test
    fun `an uncommitted attachment is not downloaded`() {
        val body = metaBody(attachmentId, "pending", 1)
        assertEquals("State", refusalOf { attachmentMetaAccept(attachmentId, 1u, body) })
    }

    @Test
    fun `a chunk served without its nonce header is refused`() {
        assertEquals("MissingNonce", refusalOf { attachmentChunkNonce(null) })
        assertEquals("MissingNonce", refusalOf { attachmentChunkNonce("") })
        assertEquals("abc", attachmentChunkNonce("abc"))
    }

    @Test
    fun `a chunk digest is the value the fixture pins`() {
        val digests = fixture.getJSONArray("digests")
        for (i in 0 until digests.length()) {
            val entry = digests.getJSONObject(i)
            assertEquals(
                entry.getString("digest"),
                attachmentChunkDigest(unb64(entry.getString("plaintext_b64"))),
            )
        }
    }

    @Test
    fun `the content hash is the value the fixture pins`() {
        val hashes = fixture.getJSONArray("content_hashes")
        for (i in 0 until hashes.length()) {
            val entry = hashes.getJSONObject(i)
            assertEquals(
                entry.getString("hash"),
                attachmentContentHash(stringList(entry.getJSONArray("digests"))),
            )
        }
    }

    /**
     * The count is folded in last for exactly this: a prefix of the chunks must
     * not roll up to the same value as the whole set.
     */
    @Test
    fun `a truncated or reordered chunk set does not reach the whole hash`() {
        val digests = (0..3).map { attachmentChunkDigest(ByteArray(16) { _ -> it.toByte() }) }
        val whole = attachmentContentHash(digests)
        assertNotEquals(whole, attachmentContentHash(digests.subList(0, 3)))
        val reordered = listOf(digests[1], digests[0], digests[2], digests[3])
        assertNotEquals(whole, attachmentContentHash(reordered))
    }

    @Test
    fun `a download that does not reproduce the hash is an integrity failure`() {
        val digests = listOf(attachmentChunkDigest("one".toByteArray()))
        val hash = attachmentContentHash(digests)
        attachmentVerify(attachmentId, hash, digests)

        val wrong = listOf(attachmentChunkDigest("two".toByteArray()))
        assertEquals("Integrity", refusalOf { attachmentVerify(attachmentId, hash, wrong) })
    }

    @Test
    fun `a chunk core sealed opens again under the same aad`() {
        val sealed = fixture.getJSONObject("sealed_chunk")
        val opened = openAttachmentChunk(
            key,
            attachmentId,
            collectionId,
            sealed.getInt("index").toUInt(),
            sealed.getInt("chunk_count").toUInt(),
            sealed.getString("nonce"),
            unb64(sealed.getString("ciphertext_b64")),
        )
        assertEquals(sealed.getString("plaintext_b64"), b64(opened))
    }

    /**
     * Each of these is what a replayed, reordered or substituted chunk looks
     * like, and the AAD is what makes all four fail rather than decrypt to the
     * wrong thing.
     */
    @Test
    fun `a chunk does not open in another position or under another attachment`() {
        val sealed = fixture.getJSONObject("sealed_chunk")
        val ciphertext = unb64(sealed.getString("ciphertext_b64"))
        val nonce = sealed.getString("nonce")
        val index = sealed.getInt("index").toUInt()
        val count = sealed.getInt("chunk_count").toUInt()
        val open = { attachment: String, collection: String, at: UInt, of: UInt ->
            refusalOf {
                openAttachmentChunk(key, attachment, collection, at, of, nonce, ciphertext)
            }
        }
        assertEquals("Integrity", open(attachmentId, collectionId, index + 1u, count))
        assertEquals("Integrity", open(attachmentId, collectionId, index, count + 1u))
        assertEquals("Integrity", open(other, collectionId, index, count))
        assertEquals("Integrity", open(attachmentId, other, index, count))
    }

    @Test
    fun `a seal and open round trips every chunk of a plan`() {
        val limits = attachmentLimits()
        val size = limits.chunkSize.toLong() + 100
        val data = ByteArray(size.toInt()) { (it % 251).toByte() }
        val plan = planOf(size)
        val nonceLen = limits.nonceLen.toInt()

        val digests = mutableListOf<String>()
        val out = java.io.ByteArrayOutputStream()
        for (range in attachmentRanges(plan)) {
            val slice = data.copyOfRange(range.start.toInt(), range.end.toInt())
            digests.add(attachmentChunkDigest(slice))
            val sealed = sealAttachmentChunk(
                plan.key,
                plan.attachmentId,
                collectionId,
                range.index,
                plan.chunkCount,
                slice,
            )
            val opened = openAttachmentChunk(
                plan.key,
                plan.attachmentId,
                collectionId,
                range.index,
                plan.chunkCount,
                b64(sealed.copyOfRange(0, nonceLen)),
                sealed.copyOfRange(nonceLen, sealed.size),
            )
            out.write(opened)
        }
        assertTrue(data.contentEquals(out.toByteArray()))
        attachmentVerify(plan.attachmentId, attachmentContentHash(digests), digests)
    }

    @Test
    fun `an unreadable key is named rather than reported as a crypto failure`() {
        assertEquals(
            "Key",
            refusalOf {
                sealAttachmentChunk("not base64!", attachmentId, collectionId, 0u, 1u, ByteArray(1))
            },
        )
        assertEquals(
            "Key",
            refusalOf {
                sealAttachmentChunk("AAAA", attachmentId, collectionId, 0u, 1u, ByteArray(1))
            },
        )
    }

    @Test
    fun `a sweep pages the listing and stops when it is exhausted`() {
        val first = JSONObject()
            .put(
                "attachments",
                JSONArray().put(
                    JSONObject()
                        .put("attachment_id", attachmentId)
                        .put("state", "committed")
                        .put("created_at", 10),
                ),
            )
            .put("next_after", other)
            .toString()
        val page = attachmentSweepPage(attachmentSweepStart(), first)
        assertEquals(1, page.rows.size)
        assertEquals(other, page.next?.after)

        val last = JSONObject().put("attachments", JSONArray()).put("next_after", JSONObject.NULL)
        assertEquals(null, attachmentSweepPage(page.next!!, last.toString()).next)
    }

    /** The CLI had no such guard and would page forever. */
    @Test
    fun `a cursor that does not advance ends the sweep`() {
        val cursor = SweepCursor(after = other, seen = listOf(other))
        val body = JSONObject()
            .put("attachments", JSONArray())
            .put("next_after", other)
            .toString()
        assertEquals(null, attachmentSweepPage(cursor, body).next)
    }

    @Test
    fun `a sweep deletes only unreferenced attachments past the grace period`() {
        val sweep = fixture.getJSONObject("sweep")
        val rows = sweep.getJSONArray("rows")
        val parsed = (0 until rows.length()).map { i ->
            val row = rows.getJSONObject(i)
            AttachmentRow(
                attachmentId = row.getString("attachment_id"),
                state = row.getString("state"),
                createdAt = row.getLong("created_at"),
            )
        }
        val orphans = attachmentSweepOrphans(
            parsed,
            stringList(sweep.getJSONArray("referenced")),
            sweep.getLong("now_secs"),
        )
        assertEquals(stringList(sweep.getJSONArray("orphans")), orphans)
    }

    /**
     * An upload creates the row before the record that references it is
     * written, so a sweep inside the grace period would delete a live
     * attachment.
     */
    @Test
    fun `an attachment inside the grace period is left alone`() {
        val now = 1_000_000L
        val grace = attachmentLimits().orphanGraceSecs
        val rows = listOf(
            AttachmentRow(attachmentId, "pending", now - grace + 1),
            AttachmentRow(other, "committed", now - grace - 1),
        )
        assertEquals(listOf(other), attachmentSweepOrphans(rows, emptyList(), now))
    }

    @Test
    fun `every refusal the fixture names is one core raises`() {
        val refusals = fixture.getJSONArray("refusals")
        val names = (0 until refusals.length()).map {
            refusals.getJSONObject(it).getString("refusal")
        }
        for (expected in listOf(
            "Empty",
            "TooLarge",
            "ChunkCount",
            "State",
            "MissingNonce",
            "Key",
            "Integrity",
        )) {
            assertTrue(expected, names.contains(expected))
        }
    }

    private fun stringList(array: JSONArray): List<String> =
        (0 until array.length()).map { array.getString(it) }
}
