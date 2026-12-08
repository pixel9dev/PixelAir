package com.pixelair.contract

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ContractFormattingTest {

    @Test
    fun formatM1ProducesValid60CharIataBcbpPrefix() {
        val payload = IataBcbpFormatter.formatM1(
            passengerLastName = "Al Harthy",
            passengerFirstName = "Omar",
            pnrLocator = "K8M4PQ",
            origin = "MCT",
            destination = "LHR",
            carrierCode = "PX",
            flightNumberDigits = "101",
            julianDayOfYear = 342,
            compartmentCode = "J",
            seatNumber = "002A",
            sequenceNumber = "0014"
        )

        assertTrue(payload.startsWith("M1AL HARTHY/OMAR"))
        assertTrue(payload.contains("K8M4PQ"))
        assertTrue(payload.contains("MCTLHRPX 0101"))
        assertEquals(60, payload.length)
    }

    @Test
    fun formatCurrencyUsesThreeDecimalsForOmaniRial() {
        assertEquals("OMR 184.500", IataBcbpFormatter.formatCurrency(184.5, CurrencyCode.OMR))
        assertEquals("$479.70", IataBcbpFormatter.formatCurrency(479.7, CurrencyCode.USD))
    }
}
