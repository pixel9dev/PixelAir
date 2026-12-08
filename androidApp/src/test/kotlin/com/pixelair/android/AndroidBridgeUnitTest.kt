package com.pixelair.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AndroidBridgeUnitTest {

    @Test
    fun deepLinkParserExtractsPnrFromCustomAndHttpsSchemes() {
        assertEquals("OMX92K", DeepLinkParser.extractBookingReference("pixelair://booking/omx92k"))
        assertEquals("SLL47B", DeepLinkParser.extractBookingReference("https://pixelair.example/checkin/SLL47B/"))
        assertNull(DeepLinkParser.extractBookingReference("pixelair://booking"))
        assertNull(DeepLinkParser.extractBookingReference(null))
    }
}
