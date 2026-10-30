package com.sealbook.app

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.repairPipeTables

/**
 * The shared pipe-table fixture, through the same core the CLI and the web
 * client run. Held to the same document as `sealbook-core/tests/pipe_tables.rs`
 * and `sealbook-web/src/lib/pipeTablesParity.test.ts`.
 */
class PipeTablePayloadTest {

    @Test
    fun repairMatchesTheFixture() {
        val cases = JSONObject(SharedFixtures.read("payloads/pipe-tables.json")).getJSONArray("cases")
        for (index in 0 until cases.length()) {
            val case = cases.getJSONObject(index)
            assertEquals(case.getString("name"), case.getString("output"), repairPipeTables(case.getString("input")))
        }
    }
}
