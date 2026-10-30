package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.CoreOrderItem
import uniffi.sealbook_core.orderByName
import uniffi.sealbook_core.orderByRecency
import uniffi.sealbook_core.orderContainers

/**
 * The shared list-order fixture, through the same core the CLI and the web
 * client run. Held to the same document as `sealbook-core/tests/ordering.rs`
 * and `sealbook-web/src/lib/orderParity.test.ts`.
 */
class OrderPayloadTest {

    @Test
    fun orderMatchesTheFixture() {
        val cases = JSONObject(SharedFixtures.read("payloads/ordering.json")).getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            val rows = case.getJSONArray("items")
            val items = (0 until rows.length()).map {
                val row = rows.getJSONObject(it)
                CoreOrderItem(row.getString("id"), row.getString("name"), row.getBoolean("pinned"), row.getString("stamp"))
            }
            val got = when (case.getString("rule")) {
                "name" -> orderByName(items)
                "containers" -> orderContainers(case.getString("default_id"), items)
                "recency" -> orderByRecency(items, false)
                else -> orderByRecency(items, true)
            }
            val want = case.getJSONArray("order")
            assertEquals(case.getString("name"), (0 until want.length()).map { want.getString(it) }, got)
        }
    }
}
