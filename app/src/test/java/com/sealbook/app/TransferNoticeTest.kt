package com.sealbook.app

import com.sealbook.app.data.drive.DriveTransfer
import com.sealbook.app.data.drive.TransferState
import com.sealbook.app.transfers.TransferNotice
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TransferNoticeTest {

    private fun transfer(state: TransferState, upload: Boolean = true, done: Int = 0, total: Int = 0, stalled: Boolean = false) =
        DriveTransfer("id", "secret plans.pdf", upload, done, total, state, stalled = stalled)

    @Test
    fun thereIsNoneOnceNothingIsWaitingOrRunning() {
        assertNull(TransferNotice.of(emptyList()))
        val ended = listOf(TransferState.PAUSED, TransferState.DONE, TransferState.SKIPPED, TransferState.FAILED)
        assertNull(TransferNotice.of(ended.map { transfer(it) }))
    }

    @Test
    fun itCountsWhatIsLeftAndNamesNoFile() {
        val one = TransferNotice.of(listOf(transfer(TransferState.RUNNING, done = 1, total = 4), transfer(TransferState.FAILED)))!!
        assertEquals("Uploading a file", one.title)
        assertEquals(25, one.percent)

        val several = TransferNotice.of(listOf(transfer(TransferState.RUNNING, done = 1, total = 4), transfer(TransferState.QUEUED)))!!
        assertEquals("Uploading 2 files", several.title)
        assertNull(several.percent)

        val down = transfer(TransferState.RUNNING, upload = false)
        assertEquals("Downloading a file", TransferNotice.of(listOf(down))!!.title)
        assertEquals("Transferring 2 files", TransferNotice.of(listOf(down, transfer(TransferState.QUEUED)))!!.title)
    }

    @Test
    fun aLockCountsTheUploadsItStopped() {
        assertEquals("An upload is paused", TransferNotice.locked(1))
        assertEquals("2 uploads are paused", TransferNotice.locked(2))
    }

    @Test
    fun aFileOfOneChunkHasNoFigureToGive() {
        assertNull(TransferNotice.of(listOf(transfer(TransferState.RUNNING, done = 0, total = 1)))!!.percent)
    }

    @Test
    fun nothingMovesOnceEverythingRunningWaitsForTheServer() {
        val stalled = transfer(TransferState.RUNNING, stalled = true)
        assertFalse(TransferNotice.of(listOf(stalled, transfer(TransferState.QUEUED)))!!.moving)
        assertTrue(TransferNotice.of(listOf(stalled, transfer(TransferState.RUNNING)))!!.moving)
        assertTrue(TransferNotice.of(listOf(transfer(TransferState.QUEUED)))!!.moving)
    }
}
