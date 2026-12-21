package com.sealbook.app.data.drive

import uniffi.sealbook_core.fileOpensAsProgram
import uniffi.sealbook_core.safeFileName

/**
 * Names come from other devices, so they are never trusted as paths or shown
 * raw: a name can carry separators, control characters, or a right-to-left
 * override that makes `photo‮gpj.exe` read as a JPEG. The rules are core's, so
 * every app judges a name alike.
 */
object DriveFileNames {

    private val BIDI = Regex("[\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F\\u061C]")

    /** A name safe to create on disk. */
    fun forDisk(name: String): String = safeFileName(name)

    /** A name for the screen, with direction overrides made visible instead of applied. */
    fun forDisplay(name: String): String =
        BIDI.replace(name) { "␣" }

    /**
     * Opening these hands code to the system, so the screen asks first. Judged by
     * the name the copy on disk takes, which loses trailing dots and spaces.
     */
    fun isRisky(name: String): Boolean = fileOpensAsProgram(name)
}
