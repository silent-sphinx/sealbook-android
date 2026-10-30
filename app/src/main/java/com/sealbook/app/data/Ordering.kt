package com.sealbook.app.data

import uniffi.sealbook_core.CoreOrderItem
import uniffi.sealbook_core.orderByName
import uniffi.sealbook_core.orderByRecency
import uniffi.sealbook_core.orderContainers

/** Core orders by position, so two entries sharing an id both survive. */
fun <T> List<T>.orderedByName(name: (T) -> String): List<T> =
    orderByName(mapIndexed { index, item -> CoreOrderItem(index.toString(), name(item), false, "") })
        .map { this[it.toInt()] }

fun <T> List<T>.orderedContainers(defaultId: String, id: (T) -> String, name: (T) -> String): List<T> {
    val byId = associateBy(id)
    return orderContainers(defaultId, map { CoreOrderItem(id(it), name(it), false, "") })
        .mapNotNull { byId[it] }
}

fun <T> List<T>.orderedByRecency(
    name: (T) -> String,
    stamp: (T) -> String?,
    pinned: ((T) -> Boolean)? = null,
): List<T> =
    orderByRecency(
        mapIndexed { index, item ->
            CoreOrderItem(index.toString(), name(item), pinned?.invoke(item) ?: false, stamp(item).orEmpty())
        },
        pinned != null,
    ).map { this[it.toInt()] }
