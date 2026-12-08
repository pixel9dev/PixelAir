package com.pixelair.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AndroidBridgeUnitTest {

    @Test
    fun deepLinkParserExtractsValidReferencesAndRejectsTraversalOrInvalidChars() {
        assertEquals("OMX92K", DeepLinkParser.extractBookingReference("pixelair://booking/omx92k"))
        assertEquals("SLL47B", DeepLinkParser.extractBookingReference("https://pixelair.example/checkin/SLL47B/"))
        assertEquals("PX-FLX-2026-8841", DeepLinkParser.extractBookingReference("https://pixelair.example/checkin/px-flx-2026-8841?src=push"))
        assertNull(DeepLinkParser.extractBookingReference("pixelair://booking"))
        assertNull(DeepLinkParser.extractBookingReference("pixelair://booking/../../etc/passwd"))
        assertNull(DeepLinkParser.extractBookingReference("pixelair://booking/abc"))
        assertNull(DeepLinkParser.extractBookingReference(null))
    }

    @Test
    fun trustedWalletUrlAllowsOnlyHttpsPayGoogleCom() {
        assertTrue(DeepLinkParser.isTrustedWalletUrl("https://pay.google.com/gp/v/save/eyJhbGciOiJSUzI1NiJ9"))
        assertFalse(DeepLinkParser.isTrustedWalletUrl("http://pay.google.com/gp/v/save/token"))
        assertFalse(DeepLinkParser.isTrustedWalletUrl("https://evil.example/gp/v/save/token"))
        assertFalse(DeepLinkParser.isTrustedWalletUrl("javascript:alert(1)"))
    }
}
