package com.sealbook.app.data.drive

/**
 * Names come from other devices, so they are never trusted as paths or shown
 * raw: a name can carry separators, control characters, or a right-to-left
 * override that makes `photo‮gpj.exe` read as a JPEG.
 */
object DriveFileNames {

    private val BIDI = Regex("[\\u202A-\\u202E\\u2066-\\u2069\\u200E\\u200F\\u061C]")
    private val UNSAFE = Regex("[\\\\/:*?\"<>|\\u0000-\\u001F\\u007F]")
    private val RESERVED = Regex("^(CON|PRN|AUX|NUL|COM[0-9]|LPT[0-9])(\\..*)?$", RegexOption.IGNORE_CASE)
    private const val MAX = 120

    /** A name safe to create on disk. */
    fun forDisk(name: String): String {
        var clean = BIDI.replace(name, "").let { UNSAFE.replace(it, "_") }.trim().trimStart('.')
        if (clean.isEmpty() || RESERVED.matches(clean)) clean = "file_$clean"
        if (clean.length > MAX) {
            val dot = clean.lastIndexOf('.')
            val ext = if (dot > 0 && clean.length - dot <= 12) clean.substring(dot) else ""
            clean = clean.take(MAX - ext.length) + ext
        }
        return clean
    }

    /** A name for the screen, with direction overrides made visible instead of applied. */
    fun forDisplay(name: String): String =
        BIDI.replace(name) { "␣" }

    private val RISKY = setOf(
        "apk", "exe", "bat", "cmd", "com", "msi", "scr", "sh", "command", "app", "jar", "vbs", "ps1", "js", "dmg", "pkg",
    )

    /** Opening these hands code to the system, so the screen asks first. */
    fun isRisky(name: String): Boolean = name.substringAfterLast('.', "").lowercase() in RISKY
}
