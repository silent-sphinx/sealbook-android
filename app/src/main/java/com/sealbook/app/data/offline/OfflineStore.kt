package com.sealbook.app.data.offline

import android.content.Context
import androidx.security.crypto.EncryptedFile
import com.sealbook.app.data.storage.SealedStorage
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.Outbox
import uniffi.sealbook_core.localVaultRead
import uniffi.sealbook_core.localVaultWrite
import uniffi.sealbook_core.outboxRead
import uniffi.sealbook_core.outboxWrite
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/** The outbox could not be stored, so an edit would be lost when the app closes. */
class OutboxStorageException(cause: Throwable) : Exception(
    "This device would not store the change, so it has not been saved. Free some space and try again.",
    cause,
)

/** Where this device's vault copy and queued writes live between sessions. */
interface OfflinePersistence {
    val hasVault: Boolean
    fun loadVault(): LocalVault?
    /** False when the copy could not be stored, so offline use shows older data. */
    fun saveVault(vault: LocalVault): Boolean
    fun loadOutbox(): Outbox
    /** Throws [OutboxStorageException] when the queue could not be stored. */
    fun saveOutbox(outbox: Outbox)
    /**
     * The verified sealed rows of the last read, so the next one fetches only the
     * change log tail. Streamed, as the snapshot holds every ciphertext in the vault
     * and one string of it can outgrow the heap. Null when there is none or it
     * cannot be read.
     */
    fun <T> readSealed(read: (InputStream) -> T): T?
    /** Throws when the snapshot could not be stored; the previous one is kept. */
    fun saveSealed(body: (OutputStream) -> Unit)
    fun clear()
}

fun emptyVault() = LocalVault(version = 1u, latestRevision = 0uL, keyEpoch = 0uL, objects = emptyList())

fun emptyOutbox() = Outbox(version = 1u, writes = emptyList(), failed = emptyList())

/** Held for the process only, for a session with nowhere durable to write. */
class MemoryOfflineStore : OfflinePersistence {
    private var vault: LocalVault? = null
    private var outbox: Outbox = emptyOutbox()
    private var sealed: ByteArray? = null
    override val hasVault get() = vault != null
    override fun loadVault() = vault
    override fun saveVault(vault: LocalVault): Boolean {
        this.vault = vault
        return true
    }
    override fun loadOutbox() = outbox
    override fun saveOutbox(outbox: Outbox) {
        this.outbox = outbox
    }
    override fun <T> readSealed(read: (InputStream) -> T): T? =
        sealed?.let { read(ByteArrayInputStream(it)) }
    override fun saveSealed(body: (OutputStream) -> Unit) {
        sealed = ByteArrayOutputStream().also(body).toByteArray()
    }
    override fun clear() {
        vault = null
        outbox = emptyOutbox()
        sealed = null
    }
}

/**
 * Both records encrypted under a keystore key, as the device's own secrets are.
 * Neither needs the password, so a queue survives a password change elsewhere.
 */
class OfflineStore(context: Context) : OfflinePersistence {

    private val appContext = context.applicationContext
    private val vaultFile = File(appContext.filesDir, "local-vault.json.enc")
    private val outboxFile = File(appContext.filesDir, "outbox.json.enc")
    private val sealedFile = File(appContext.filesDir, "sealed-rows.json.enc")
    /** The snapshot this store replaced. */
    private val legacyFile = File(appContext.filesDir, "vault-snapshot.json.enc")

    private fun encrypted(file: File): EncryptedFile = SealedStorage.file(appContext, file)

    private val stagingDir = File(appContext.filesDir, "offline-staging")
    private val openedIn = generation

    private fun decrypt(file: File): String =
        encrypted(file).openFileInput().use { it.readBytes().toString(Charsets.UTF_8) }

    private fun read(file: File): String? {
        if (!file.exists()) return null
        return try {
            decrypt(file)
        } catch (e: IOException) {
            readStagedName(file) ?: throw e
        }
    }

    /** Earlier builds encrypted under the `.next` name they renamed from, so read and rewrite it. */
    private fun readStagedName(file: File): String? {
        val staged = File(file.parentFile, "${file.name}.next")
        if (!file.renameTo(staged)) return null
        val text = try {
            decrypt(staged)
        } catch (_: Throwable) {
            null
        } finally {
            staged.renameTo(file)
        }
        if (text != null) runCatching { write(file, text) }
        return text
    }

    /**
     * The file name is the ciphertext's associated data, so the copy is staged under the
     * same name in another directory, then renamed over the target so a failed write
     * keeps the old copy.
     */
    private fun write(file: File, text: String) = write(file) { it.write(text.toByteArray(Charsets.UTF_8)) }

    private fun write(file: File, body: (OutputStream) -> Unit) {
        refuseIfClosed()
        stagingDir.mkdirs()
        val next = File(stagingDir, file.name)
        if (next.exists()) next.delete()
        try {
            encrypted(next).openFileOutput().use(body)
            synchronized(lock) {
                refuseIfClosed()
                if (!next.renameTo(file)) throw IOException("could not replace ${file.name}")
            }
        } catch (t: Throwable) {
            next.delete()
            throw t
        }
    }

    private fun refuseIfClosed() {
        if (openedIn != generation) throw IOException("this device has signed out")
    }

    override val hasVault: Boolean get() = vaultFile.exists()

    override fun loadVault(): LocalVault? = try {
        read(vaultFile)?.let { localVaultRead(it) }
    } catch (_: Throwable) {
        null
    }

    override fun saveVault(vault: LocalVault): Boolean = try {
        write(vaultFile, localVaultWrite(vault))
        legacyFile.delete()
        true
    } catch (_: Throwable) {
        false
    }

    /** A queue a newer build wrote is raised rather than read as empty and overwritten. */
    override fun loadOutbox(): Outbox = read(outboxFile)?.let { outboxRead(it) } ?: emptyOutbox()

    override fun saveOutbox(outbox: Outbox) {
        try {
            write(outboxFile, outboxWrite(outbox))
        } catch (t: Throwable) {
            throw OutboxStorageException(t)
        }
    }

    /** A snapshot that cannot be read only costs a full read, so any failure reads as none. */
    override fun <T> readSealed(read: (InputStream) -> T): T? {
        if (!sealedFile.exists()) return null
        return try {
            encrypted(sealedFile).openFileInput().use(read)
        } catch (_: Throwable) {
            null
        }
    }

    override fun saveSealed(body: (OutputStream) -> Unit) = write(sealedFile, body)

    override fun clear() {
        runCatching { sealedFile.delete() }
        runCatching { vaultFile.delete() }
        runCatching { outboxFile.delete() }
        runCatching { legacyFile.delete() }
        runCatching { stagingDir.deleteRecursively() }
    }

    /**
     * Clears what is kept and closes every store opened so far, for a device that
     * is signing out. A read or a write still running can hold one for longer, and
     * would otherwise store the vault again.
     */
    fun signOut() = synchronized(lock) {
        generation++
        clear()
    }

    private companion object {
        val lock = Any()

        @Volatile
        var generation = 0
    }
}
