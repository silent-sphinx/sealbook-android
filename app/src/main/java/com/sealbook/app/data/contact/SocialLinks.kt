package com.sealbook.app.data.contact

/** The profile URL for a social handle, or null when the platform is not one we can build a link for. */
fun socialUrl(platform: String, handle: String): String? {
    val value = handle.trim()
    if (value.startsWith("http://") || value.startsWith("https://")) return value
    val clean = value.removePrefix("@").trim()
    return when {
        platform.contains("github", ignoreCase = true) -> "https://github.com/$clean"
        platform.contains("twitter", ignoreCase = true) || platform.equals("x", ignoreCase = true) -> "https://x.com/$clean"
        platform.contains("linkedin", ignoreCase = true) -> "https://linkedin.com/in/$clean"
        platform.contains("instagram", ignoreCase = true) -> "https://instagram.com/$clean"
        platform.contains("bluesky", ignoreCase = true) || platform.contains("bsky", ignoreCase = true) -> "https://bsky.app/profile/$clean"
        platform.contains("telegram", ignoreCase = true) || platform.equals("tg", ignoreCase = true) -> "https://t.me/$clean"
        else -> null
    }
}
