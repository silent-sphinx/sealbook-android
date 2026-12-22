package com.sealbook.app.data.storage

import com.google.crypto.tink.StreamingAead
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream

/**
 * A file sealed in segments, so that one larger than memory can be streamed, in
 * the format of security-crypto's EncryptedFile, which released builds used. Its
 * name is part of what is sealed, so it only opens under the one it was written as.
 */
class SealedFile internal constructor(private val file: File, private val keys: StreamingAead) {

    private val name get() = file.name.toByteArray()

    fun openFileInput(): InputStream = keys.newDecryptingStream(file.inputStream(), name)

    /** Refuses to replace a file, which a write that fails half way would lose. */
    fun openFileOutput(): OutputStream {
        if (file.exists()) throw IOException("${file.name} already exists")
        return keys.newEncryptingStream(file.outputStream(), name)
    }
}
