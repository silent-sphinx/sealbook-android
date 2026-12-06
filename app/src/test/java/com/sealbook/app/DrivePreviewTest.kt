package com.sealbook.app

import com.sealbook.app.data.drive.DrivePreview
import com.sealbook.app.data.drive.PreviewKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrivePreviewTest {

    @Test
    fun kindComesFromTheNameAndNotTheStoredType() {
        assertEquals(PreviewKind.IMAGE, DrivePreview.kindOf("Sunset.JPG", 1024))
        assertEquals(PreviewKind.TEXT, DrivePreview.kindOf("notes.md", 1024))
        assertEquals(PreviewKind.EXTERNAL, DrivePreview.kindOf("report.pdf", 1024))
        assertEquals(PreviewKind.EXTERNAL, DrivePreview.kindOf("no-extension", 1024))
    }

    @Test
    fun aPictureOverTheLimitIsOpenedElsewhere() {
        assertEquals(PreviewKind.IMAGE, DrivePreview.kindOf("a.png", DrivePreview.IMAGE_LIMIT))
        assertEquals(PreviewKind.EXTERNAL, DrivePreview.kindOf("a.png", DrivePreview.IMAGE_LIMIT + 1))
    }

    @Test
    fun svgAndHtmlAreShownAsSource() {
        assertEquals(PreviewKind.TEXT, DrivePreview.kindOf("logo.svg", 10))
        assertEquals(PreviewKind.TEXT, DrivePreview.kindOf("page.html", 10))
    }

    @Test
    fun textIsRefusedWhenItHoldsBinaryOrBadUtf8() {
        assertNull(DrivePreview.textOf(byteArrayOf(0x61, 0, 0x62), false))
        assertNull(DrivePreview.textOf(byteArrayOf(0x61, 0xFF.toByte(), 0x62), false))
    }

    @Test
    fun aCharacterCutAtTheEndOfATruncatedReadIsDropped() {
        val cut = "ab€".toByteArray().copyOf(4)
        assertEquals("ab", DrivePreview.textOf(cut, true))
        assertNull(DrivePreview.textOf(cut, false))
    }

    @Test
    fun badBytesInTheMiddleAreNotForgivenByTruncation() {
        assertNull(DrivePreview.textOf(byteArrayOf(0x61, 0xFF.toByte(), 0x62, 0x63), true))
    }
}
