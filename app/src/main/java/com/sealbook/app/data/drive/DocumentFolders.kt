package com.sealbook.app.data.drive

import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.webkit.MimeTypeMap
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import java.io.File
import kotlin.coroutines.coroutineContext

/** Reads and writes the folders the system's picker hands over. */
internal object DocumentFolders {

    private class Child(val id: String, val name: String, val mime: String, val flags: Int) {
        val isFolder get() = mime == Document.MIME_TYPE_DIR
    }

    /** Lists everything under a picked folder. A folder that cannot be read is noted and the rest go on. */
    suspend fun list(resolver: ContentResolver, tree: Uri): PickedTree {
        val top = DocumentsContract.getTreeDocumentId(tree)
        val folders = mutableListOf<FolderPath>()
        val files = mutableListOf<PickedFile>()
        val unreadable = mutableListOf<LeftOutItem>()
        val seen = hashSetOf(top)
        val pending = ArrayDeque(listOf(top to emptyList<String>()))
        while (pending.isNotEmpty()) {
            coroutineContext.ensureActive()
            val (id, path) = pending.removeFirst()
            val children = try {
                childrenOf(resolver, tree, id)
            } catch (error: RuntimeException) {
                unreadable += LeftOutItem(path, reasonOf(error))
                continue
            }
            for (child in children.sortedBy { it.name }) {
                val below = path + child.name
                when {
                    // A provider can show one folder in two places, or inside itself.
                    child.isFolder -> if (seen.add(child.id)) {
                        folders += below
                        pending += child.id to below
                    }
                    isMacSidecar(child.name) -> Unit
                    child.flags and Document.FLAG_VIRTUAL_DOCUMENT != 0 ->
                        unreadable += LeftOutItem(below, "it has no file to read")
                    else -> files += PickedFile(below, DocumentsContract.buildDocumentUriUsingTree(tree, child.id))
                }
            }
        }
        return PickedTree(nameOf(resolver, tree, top), folders, files, unreadable)
    }

    fun reasonOf(error: Throwable): String = error.message?.takeIf { it.isNotBlank() } ?: "it could not be read"

    /** What to call the folder before its provider has been asked. */
    fun roughName(tree: Uri): String =
        DocumentsContract.getTreeDocumentId(tree).substringAfterLast('/').substringAfterLast(':').ifBlank { "Folder" }

    private fun nameOf(resolver: ContentResolver, tree: Uri, id: String): String {
        val name = try {
            resolver.query(
                DocumentsContract.buildDocumentUriUsingTree(tree, id), arrayOf(Document.COLUMN_DISPLAY_NAME), null, null, null,
            )?.use { if (it.moveToFirst()) it.getString(0) else null }
        } catch (_: RuntimeException) {
            null
        }
        return name?.takeIf { it.isNotBlank() } ?: roughName(tree)
    }

    /** Waits for a provider that is still fetching its listing, as a cloud one does. */
    private suspend fun childrenOf(resolver: ContentResolver, tree: Uri, id: String): List<Child> {
        repeat(LOADING_TRIES) {
            children(resolver, tree, id)?.let { return it }
            delay(LOADING_WAIT_MS)
        }
        error("its contents took too long to load")
    }

    /** Null while the provider has only part of the listing. */
    private fun children(resolver: ContentResolver, tree: Uri, id: String): List<Child>? {
        val columns = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS)
        val uri = DocumentsContract.buildChildDocumentsUriUsingTree(tree, id)
        val cursor = checkNotNull(resolver.query(uri, columns, null, null, null)) { "it could not be read" }
        return cursor.use { c ->
            c.extras?.getString(DocumentsContract.EXTRA_ERROR)?.let { error(it) }
            if (c.extras?.getBoolean(DocumentsContract.EXTRA_LOADING) == true) return null
            buildList {
                while (c.moveToNext()) {
                    val child = c.getString(0) ?: continue
                    add(Child(child, c.getString(1) ?: child, c.getString(2).orEmpty(), c.getInt(3)))
                }
            }
        }
    }

    /** The folder a download goes into. Folders already in it are filled rather than made again. */
    class Destination(private val resolver: ContentResolver, private val tree: Uri) {
        private val made = HashMap<FolderPath, Uri>()

        /** One at a time, so that two retried files cannot both make their folder. */
        @Synchronized
        fun folder(path: FolderPath): Uri {
            val safe = path.map(DriveFileNames::forDisk)
            return made.getOrPut(safe) {
                val top = DocumentsContract.getTreeDocumentId(tree)
                if (safe.isEmpty()) return@getOrPut DocumentsContract.buildDocumentUriUsingTree(tree, top)
                val above = folder(safe.dropLast(1))
                val held = children(resolver, tree, DocumentsContract.getDocumentId(above)).orEmpty()
                    .firstOrNull { it.isFolder && it.name == safe.last() }
                held?.let { DocumentsContract.buildDocumentUriUsingTree(tree, it.id) }
                    ?: DocumentsContract.createDocument(resolver, above, Document.MIME_TYPE_DIR, safe.last())
                    ?: error("The folder could not be made.")
            }
        }

        /** Writes [copy] as a new file, which the provider numbers when its name is taken. */
        fun save(path: FolderPath, copy: File) {
            val extension = copy.name.substringAfterLast('.', "").lowercase()
            val mime = MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension) ?: "application/octet-stream"
            val uri = DocumentsContract.createDocument(resolver, folder(path), mime, copy.name)
                ?: error("The file could not be made in that folder.")
            try {
                val out = resolver.openOutputStream(uri) ?: error("The place you chose cannot be written to.")
                out.use { sink -> copy.inputStream().use { it.copyTo(sink) } }
            } catch (t: Throwable) {
                // A part of a file must not be left to pass for the whole.
                runCatching { DocumentsContract.deleteDocument(resolver, uri) }
                throw t
            }
        }
    }

    private const val LOADING_TRIES = 40
    private const val LOADING_WAIT_MS = 500L
}
