package com.sealbook.app

import com.sealbook.app.data.offline.emptyOutbox
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test
import uniffi.sealbook_core.LocalVault
import uniffi.sealbook_core.MergeOutcome
import uniffi.sealbook_core.Outbox
import uniffi.sealbook_core.PendingWrite
import uniffi.sealbook_core.flushPlan
import uniffi.sealbook_core.localView
import uniffi.sealbook_core.mergePayload
import uniffi.sealbook_core.outboxPush
import uniffi.sealbook_core.outboxRead
import uniffi.sealbook_core.outboxWrite

/**
 * The shared offline fixture, through the same core the web client runs.
 * Held to the same document as `sealbook-core/tests/offline.rs`.
 */
class OfflineParityTest {

    private val fixture = JSONObject(SharedFixtures.read("offline/offline.json"))
    private val date = fixture.getString("date")

    private fun cases(name: String): List<JSONObject> =
        fixture.getJSONArray(name).let { array -> (0 until array.length()).map { array.getJSONObject(it) } }

    private fun same(case: String, expected: Any?, actual: Any?) =
        assertEquals(case, CoreJson.canon(expected), CoreJson.canon(CoreJson.tree(actual)))

    @Test
    fun theOutboxCombinesAndOverlaysAsTheFixtureHolds() {
        for (case in cases("outbox")) {
            val name = case.getString("case")
            val vault = CoreJson.build(LocalVault::class.java, case.getJSONObject("vault"))
            val pushes = case.getJSONArray("pushes")
            val outbox = (0 until pushes.length()).fold(emptyOutbox()) { current, index ->
                outboxPush(current, CoreJson.build(PendingWrite::class.java, pushes.getJSONObject(index)))
            }
            same(name, case.getJSONObject("outbox"), outbox)
            same(name, case.getJSONArray("view"), localView(vault, outbox))
            assertEquals(name, outbox, outboxRead(outboxWrite(outbox)))
        }
    }

    @Test
    fun everyMergeGivesWhatTheFixtureHolds() {
        for (case in cases("merge")) {
            val name = case.getString("case")
            val outcome = mergePayload(
                case.getString("content_type"),
                if (case.isNull("base")) null else case.getString("base"),
                case.getString("local"),
                case.getString("remote"),
                date,
            )
            val actual: Any = when (outcome) {
                is MergeOutcome.Same -> "Same"
                is MergeOutcome.Merged -> JSONObject().put(
                    "Merged",
                    JSONObject().put("payload", outcome.payload).put("overwrote", outcome.overwrote),
                )
                is MergeOutcome.Conflict -> JSONObject().put(
                    "Conflict",
                    JSONObject().put("payload", outcome.payload ?: JSONObject.NULL).put("copy", outcome.copy),
                )
            }
            assertEquals(name, CoreJson.canon(case.get("outcome")), CoreJson.canon(actual))
        }
    }

    @Test
    fun everyFlushPlansWhatTheFixtureHolds() {
        for (case in cases("flush")) {
            val name = case.getString("case")
            val vault = CoreJson.build(LocalVault::class.java, case.getJSONObject("vault"))
            val outbox = CoreJson.build(Outbox::class.java, case.getJSONObject("outbox"))
            same(name, case.getJSONObject("plan"), flushPlan(outbox, vault, date))
        }
    }

    @Test
    fun theFixtureCoversEveryTable() {
        for (table in listOf("outbox", "merge", "flush")) {
            assert(fixture.get(table) is JSONArray && cases(table).isNotEmpty()) { table }
        }
    }
}
