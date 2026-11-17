package com.sealbook.app.data

/** Where a collection stands with the archive, as the web sidebar draws it. */
enum class ArchiveState {
    LIVE,

    /** Archived itself, with no archived collection above it: what the archive lists. */
    ARCHIVED,

    /** Under an archived collection, so put away with it and not listed on its own. */
    NESTED,
}

/**
 * Archiving a collection puts away everything nested in it, so a view that
 * leaves the archive out leaves out the archived ones and all beneath them.
 */
object ArchiveRules {
    fun <T> states(
        items: List<T>,
        id: (T) -> String,
        parentId: (T) -> String?,
        archived: (T) -> Boolean,
    ): Map<String, ArchiveState> {
        val byId = items.associateBy(id)
        return items.associate { item ->
            var above = false
            var parent = parentId(item)?.let(byId::get)
            // The hop cap stops a parent cycle from looping.
            var hops = 0
            while (parent != null && hops <= items.size) {
                if (archived(parent)) {
                    above = true
                    break
                }
                parent = parentId(parent)?.let(byId::get)
                hops += 1
            }
            id(item) to when {
                above -> ArchiveState.NESTED
                archived(item) -> ArchiveState.ARCHIVED
                else -> ArchiveState.LIVE
            }
        }
    }

    /** Ids that are archived or nested under an archived collection. */
    fun <T> away(
        items: List<T>,
        id: (T) -> String,
        parentId: (T) -> String?,
        archived: (T) -> Boolean,
    ): Set<String> =
        states(items, id, parentId, archived).filterValues { it != ArchiveState.LIVE }.keys
}
