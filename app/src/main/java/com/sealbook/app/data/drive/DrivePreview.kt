package com.sealbook.app.data.drive

import com.sealbook.app.data.model.DriveFile
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction

/** What the drive can show without leaving the app. */
enum class PreviewKind { IMAGE, TEXT, EXTERNAL }

object DrivePreview {

    /** The largest picture fetched whole to be shown: it is held in memory twice, as bytes and decoded. */
    const val IMAGE_LIMIT = 32L * 1024 * 1024

    /** How much of a text file is read. Longer ones show their start, and say so. */
    const val TEXT_LIMIT = 512 * 1024

    private val IMAGES = setOf("png", "jpg", "jpeg", "gif", "webp", "bmp")
    private val TEXTS = setOf(
        "txt", "md", "markdown", "csv", "tsv", "json", "log", "toml", "yaml", "yml", "xml", "ini",
        "cfg", "conf", "rs", "py", "js", "ts", "css", "sh", "sql", "tex", "rtf", "html",
    )

    /**
     * Chosen from the name, since the stored type is whatever the uploading device
     * said. SVG is text, never drawn, and `.html` shows as its source.
     */
    fun kindOf(name: String, size: Long): PreviewKind {
        val extension = name.substringAfterLast('.', "").lowercase()
        return when {
            extension in IMAGES && size <= IMAGE_LIMIT -> PreviewKind.IMAGE
            extension in TEXTS || extension == "svg" -> PreviewKind.TEXT
            else -> PreviewKind.EXTERNAL
        }
    }

    /** The files of a list the viewer goes through from [opened]: those it can show, and that are [atHand]. */
    fun stepsThrough(listed: List<DriveFile>, opened: DriveFile, atHand: (DriveFile) -> Boolean): List<DriveFile> {
        val files = listed.filter { file ->
            file.id == opened.id || (
                file.file != null && !DriveFileNames.isRisky(file.name) &&
                    kindOf(file.name, file.size) != PreviewKind.EXTERNAL && atHand(file)
                )
        }
        return if (files.any { it.id == opened.id }) files else listOf(opened)
    }

    /**
     * The text a file's first bytes hold, or null when they are not text. A cut
     * through the middle of a character at the end of a truncated read is dropped
     * rather than refused.
     */
    fun textOf(bytes: ByteArray, truncated: Boolean): String? {
        if (bytes.take(8192).any { it == 0.toByte() }) return null
        val cut = if (truncated) incompleteTail(bytes) else 0
        return decode(bytes, bytes.size - cut)
    }

    /** The length of a character begun but not finished at the end of [bytes], else 0. */
    private fun incompleteTail(bytes: ByteArray): Int {
        for (back in 1..minOf(3, bytes.size)) {
            val value = bytes[bytes.size - back].toInt() and 0xFF
            if (value and 0xC0 == 0x80) continue
            val needed = when {
                value >= 0xF0 -> 4
                value >= 0xE0 -> 3
                value >= 0xC0 -> 2
                else -> return 0
            }
            return if (back < needed) back else 0
        }
        return 0
    }

    private fun decode(bytes: ByteArray, length: Int): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes, 0, length))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }
}
