package com.sealbook.app.data.offline

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import uniffi.sealbook_core.CoreNoteAttachment
import java.io.File
import java.io.IOException
import java.util.UUID

/** How many chunks of each file this device holds, by the id of its content. */
data class HeldFiles(private val chunks: Map<String, Int> = emptyMap()) {
    /** Whether all of the file is here, so opening it needs no server. */
    fun whole(content: CoreNoteAttachment?): Boolean =
        content != null && (chunks[content.id] ?: 0) >= content.chunkCount.toInt()
}

/**
 * File chunks kept as the server sent them, so what was opened once opens again
 * without it. Each is the nonce, a newline and the ciphertext, and is checked
 * again whenever it is opened, so this is only ever a copy: one that cannot be
 * read is a miss, and the least recently used go first past [budget] bytes.
 */
class ChunkCache(private val dir: File, private val budget: Long = BUDGET) {

    class Sealed(val nonce: String, val ciphertext: ByteArray)

    private data class Key(val id: String, val index: Int)

    /** The size of each chunk here, the least recently used first. Null until the disk has been read. */
    private var sizes: LinkedHashMap<Key, Long>? = null
    private var total = 0L
    private val counts = HashMap<String, Int>()
    private var closed = false

    private val _held = MutableStateFlow(HeldFiles())
    val held: StateFlow<HeldFiles> = _held.asStateFlow()

    /** Reads what an earlier run kept. Blocking, as everything here is. */
    @Synchronized
    fun load() { entries() }

    private fun entries(): LinkedHashMap<Key, Long> = sizes ?: LinkedHashMap<Key, Long>(16, 0.75f, true).also { found ->
        sizes = found
        dir.listFiles().orEmpty()
            .flatMap { folder -> folder.listFiles().orEmpty().toList() }
            .mapNotNull { file ->
                val key = file.name.toIntOrNull()?.let { Key(file.parentFile!!.name, it) }
                // Left by a write that never finished.
                if (key == null) file.delete()
                key?.let { Triple(it, file.lastModified(), file.length()) }
            }
            .sortedBy { (_, used, _) -> used }
            .forEach { (key, _, size) -> add(found, key, size) }
        publish()
    }

    private fun add(to: MutableMap<Key, Long>, key: Key, size: Long) {
        val before = to.put(key, size)
        total += size - (before ?: 0)
        if (before == null) counts.merge(key.id, 1, Int::plus)
    }

    private fun publish() { _held.value = HeldFiles(counts.toMap()) }

    private fun fileOf(key: Key) = File(File(dir, key.id), key.index.toString())

    @Synchronized
    fun get(id: String, index: Int): Sealed? {
        val key = Key(id, index)
        if (closed || entries()[key] == null) return null
        val file = fileOf(key)
        val bytes = try {
            file.readBytes()
        } catch (_: IOException) {
            remove(id, index)
            return null
        }
        val split = bytes.indexOf('\n'.code.toByte())
        if (split < 0) {
            remove(id, index)
            return null
        }
        // So the order of use outlives the process.
        file.setLastModified(System.currentTimeMillis())
        return Sealed(bytes.decodeToString(0, split), bytes.copyOfRange(split + 1, bytes.size))
    }

    /** Keeps a chunk if it can. A full disk only means that it is fetched again. */
    @Synchronized
    fun put(id: String, index: Int, chunk: Sealed) {
        // The id becomes a folder name, and comes from a payload.
        if (closed || !isUuid(id)) return
        val entries = entries()
        val key = Key(id, index)
        val file = fileOf(key)
        val unfinished = File(file.parentFile, "$index.tmp")
        try {
            file.parentFile!!.mkdirs()
            unfinished.outputStream().use {
                it.write("${chunk.nonce}\n".toByteArray())
                it.write(chunk.ciphertext)
            }
            if (!unfinished.renameTo(file)) throw IOException("could not keep a chunk")
        } catch (_: IOException) {
            unfinished.delete()
            return
        }
        add(entries, key, file.length())
        while (total > budget) {
            val oldest = entries.keys.first()
            if (oldest == key) break
            drop(oldest)
        }
        publish()
    }

    @Synchronized
    fun remove(id: String, index: Int) {
        if (closed) return
        drop(Key(id, index))
        publish()
    }

    private fun drop(key: Key) {
        total -= entries().remove(key) ?: return
        counts.computeIfPresent(key.id) { _, count -> (count - 1).takeIf { it > 0 } }
        val file = fileOf(key)
        file.delete()
        // Only goes once it is empty.
        file.parentFile?.delete()
    }

    /** Deletes everything and keeps nothing more, even from a download that is still under way. */
    @Synchronized
    fun close() {
        closed = true
        dir.deleteRecursively()
        sizes = null
        total = 0
        counts.clear()
        publish()
    }

    private fun isUuid(id: String): Boolean = try {
        UUID.fromString(id).toString().equals(id, ignoreCase = true)
    } catch (_: IllegalArgumentException) {
        false
    }

    companion object {
        const val DIR = "drive-chunks"
        private const val BUDGET = 512L * 1024 * 1024
    }
}
