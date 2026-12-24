package com.sealbook.app.data.note

/** The one stretch that differs between two texts: [start] to [oldEnd] of the old became [start] to [newEnd] of the new. */
data class TextChange(val start: Int, val oldEnd: Int, val newEnd: Int) {

    companion object {
        fun between(old: String, new: String): TextChange {
            val shared = minOf(old.length, new.length)
            var prefix = 0
            while (prefix < shared && old[prefix] == new[prefix]) prefix += 1
            // Two emoji can share half of their encoding, which is not a place to cut.
            if (prefix in 1 until maxOf(old.length, new.length) && old[prefix - 1].isHighSurrogate()) prefix -= 1
            var suffix = 0
            while (suffix < shared - prefix && old[old.length - 1 - suffix] == new[new.length - 1 - suffix]) suffix += 1
            if (suffix > 0 && old[old.length - suffix].isLowSurrogate()) suffix -= 1
            return TextChange(prefix, old.length - suffix, new.length - suffix)
        }
    }
}
