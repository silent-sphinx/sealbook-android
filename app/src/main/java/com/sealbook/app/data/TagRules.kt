package com.sealbook.app.data

/** The filter and suggestion rules for tags, the same for bookmarks and notes. */
object TagRules {

    /** Every tag in [tagged], one list per item. Most used first, then alphabetical. */
    fun byUse(tagged: List<List<String>>): List<String> {
        // Counted by lower case so two casings are one tag, but shown in the
        // casing it was first typed in rather than lowercased.
        val counts = linkedMapOf<String, Int>()
        val labels = mutableMapOf<String, String>()
        for (tag in tagged.flatten()) {
            val key = tag.lowercase()
            counts[key] = (counts[key] ?: 0) + 1
            labels.putIfAbsent(key, tag)
        }
        return counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .mapNotNull { labels[it.key] }
    }

    fun has(tags: List<String>, tag: String): Boolean = tags.any { it.equals(tag, ignoreCase = true) }
}
