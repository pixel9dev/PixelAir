package com.pixelair.database

import com.pixelair.contract.*
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull

class OfflineBookingCacheTest {

    @Test
    fun persistsOrdersAndBoardingPassesOfflineInSqlite() {
        val cache = OfflineBookingCache(DatabaseDriverFactory(inMemory = true))
        val mct = AirportDto("MCT", "Muscat", "مسقط", "Muscat Intl", "مطار مسقط", "Oman", "عمان")
        val lhr = AirportDto("LHR", "London", "لندن", "Heathrow", "هيثرو", "UK", "بريطانيا")

        val order = BookingOrderDto(
            orderId = "PX-FLX-TEST-1",
            sabrePnr = SabrePnrMirrorDto("K9M2LP", "SabreSonic PSS", OrderSyncState.CHECKED_IN, "910-1122334455", "TK", true, "2026-12-08T10:00:00Z"),
            createdAtIso = "2026-12-08T10:00:00Z",
            syncState = OrderSyncState.CHECKED_IN,
            passenger = PassengerInputDto("PAX-1", "Mr", "Omar", "Al Harthy", "ADT", "omar@pixelair.example", "+9689000", "N123", "OM"),
            segments = listOf(FlightSegmentDto("S1", "PX", "PX101", "B789", mct, lhr, "2026-12-20T08:15:00", "2026-12-20T13:05:00", 470, "T1", "T4")),
            fareFamily = FareFamilyCode.BUSINESS_SUITE,
            selectedSeat = "2A",
            ancillaries = emptyList(),
            totalPaid = 698.0,
            currency = CurrencyCode.OMR,
            pspTransactionId = "PSP-1",
            boardingPassAvailable = true
        )

        cache.saveOrder(order)
        val byPnr = cache.findOrderByReference("k9m2lp")
        assertNotNull(byPnr)
        assertEquals("PX-FLX-TEST-1", byPnr.orderId)

        val pass = BoardingPassDto(
            passId = "BP-1",
            orderId = order.orderId,
            pnrLocator = "K9M2LP",
            eTicketNumber = "910-1122334455",
            passengerName = "AL HARTHY/OMAR",
            flightNumber = "PX101",
            origin = "MCT",
            destination = "LHR",
            departureTimeIso = "2026-12-20T08:15:00",
            boardingTimeIso = "2026-12-20T07:30:00",
            gate = "A09",
            terminal = "T1",
            seatNumber = "2A",
            cabin = CabinClass.BUSINESS,
            boardingGroup = "Group 1",
            sequenceNumber = "0042",
            bcbpPayload = "M1AL HARTHY/OMAR        EK9M2LP MCTLHRPX 0101 342J002A0042 100",
            bagTagNumber = "0910123456",
            issuedAtIso = "2026-12-08T11:00:00Z"
        )
        cache.saveBoardingPass(pass)
        val restoredPass = cache.getBoardingPass(order.orderId)
        assertNotNull(restoredPass)
        assertEquals("2A", restoredPass.seatNumber)

        cache.saveRecentSearch("MCT", "LHR")
        assertEquals(listOf("MCT" to "LHR"), cache.getRecentSearches())
    }
}
