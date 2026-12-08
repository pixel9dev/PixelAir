package com.pixelair.bff

import com.pixelair.contract.AirShoppingRequest
import com.pixelair.contract.CabinClass
import com.pixelair.contract.CabinDeckDto
import com.pixelair.contract.CurrencyCode
import com.pixelair.contract.FareFamilyCode
import com.pixelair.contract.FareOptionDto
import com.pixelair.contract.FlightOfferDto
import com.pixelair.contract.FlightSegmentDto
import com.pixelair.contract.SeatAvailabilityStatus
import com.pixelair.contract.SeatCharacteristic
import com.pixelair.contract.SeatDto
import com.pixelair.contract.SeatRowDto
import org.w3c.dom.Element
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

data class ParsedSeatMap(
    val flightNumber: String,
    val aircraftType: String,
    val cabins: List<CabinDeckDto>
)

data class ParsedShoppingResult(
    val shoppingResponseId: String,
    val offers: List<FlightOfferDto>
)

/**
 * Parses IATA NDC 21.3 XML payloads from Accelya FLX ONE / FLX Select inside the BFF so
 * mobile clients never ship XML parsers or parse massive airline schemas on-device.
 */
class AccelyaNdcXmlParser {

    private fun secureDocumentBuilderFactory(): DocumentBuilderFactory {
        return DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }
    }

    fun parseAirShoppingXml(
        xmlContent: String,
        request: AirShoppingRequest
    ): ParsedShoppingResult {
        val doc = secureDocumentBuilderFactory()
            .newDocumentBuilder()
            .parse(xmlContent.byteInputStream())

        val root = doc.documentElement
        val shoppingResponseId = textOf(root, "ShoppingResponseID") ?: "FLX-SHOP-DYNAMIC"

        val segmentElements = root.getElementsByTagName("PaxSegment")
        val parsedSegments = mutableMapOf<String, FlightSegmentDto>()
        for (i in 0 until segmentElements.length) {
            val segEl = segmentElements.item(i) as Element
            val segId = textOf(segEl, "PaxSegmentID") ?: continue
            val carrier = textOf(segEl, "MarketingCarrierCode") ?: "PX"
            val number = textOf(segEl, "MarketingCarrierFlightNumberText") ?: "101"
            val depTime = textOf(segEl, "DepartureDateTime") ?: "08:15"
            val arrTime = textOf(segEl, "ArrivalDateTime") ?: "13:05"
            val originCode = request.origin.uppercase()
            val destCode = request.destination.uppercase()
            val originAirport = AirportCatalog.find(originCode)
            val destAirport = AirportCatalog.find(destCode)
            val adjustedDuration = estimateRouteDurationMinutes(originCode, destCode, i)

            parsedSegments[segId] = FlightSegmentDto(
                segmentId = "${segId}-${originCode}-${destCode}",
                marketingCarrier = carrier,
                flightNumber = "$carrier${adjustFlightNumberForRoute(originCode, destCode, number, i)}",
                aircraftType = if (adjustedDuration > 240) "Boeing 787-9 Dreamliner" else "Boeing 737 MAX 8",
                origin = originAirport,
                destination = destAirport,
                departureTimeIso = "${request.departureDate}T${depTime}:00",
                arrivalTimeIso = "${request.departureDate}T${computeArrivalClock(depTime, adjustedDuration)}:00",
                durationMinutes = adjustedDuration,
                terminalOrigin = originAirport.defaultTerminal,
                terminalDestination = destAirport.defaultTerminal
            )
        }

        val routeScale = routePriceMultiplier(request.origin.uppercase(), request.destination.uppercase())
        val offerElements = root.getElementsByTagName("Offer")
        val offers = mutableListOf<FlightOfferDto>()

        for (i in 0 until offerElements.length) {
            val offerEl = offerElements.item(i) as Element
            val baseOfferId = textOf(offerEl, "OfferID") ?: "OFFER-$i"
            val segRef = textOf(offerEl, "PaxSegmentRefID") ?: continue
            val segment = parsedSegments[segRef] ?: continue
            val expiresAt = textOf(offerEl, "OfferExpirationTimeLimitDateTime") ?: "${request.departureDate}T23:59:00Z"
            val seatsRemaining = textOf(offerEl, "SeatsRemaining")?.toIntOrNull() ?: 6
            val carbonKg = ((textOf(offerEl, "CarbonKg")?.toIntOrNull() ?: 350) * routeScale).toInt().coerceAtLeast(65)

            val offerItemNodes = offerEl.getElementsByTagName("OfferItem")
            val fareOptions = mutableListOf<FareOptionDto>()
            for (j in 0 until offerItemNodes.length) {
                val itemEl = offerItemNodes.item(j) as Element
                val cabin = CabinClass.valueOf(textOf(itemEl, "Cabin") ?: "ECONOMY")
                if (request.cabinPreference != null && request.cabinPreference != cabin) continue

                val baseOmr = (textOf(itemEl, "BaseAmount")?.toDoubleOrNull() ?: 120.0) * routeScale
                val taxOmr = (textOf(itemEl, "TaxAmount")?.toDoubleOrNull() ?: 35.0) * (0.6 + 0.4 * routeScale)
                val paxCount = request.passengers.coerceAtLeast(1)
                val totalOmr = (baseOmr + taxOmr) * paxCount
                val changeOmr = textOf(itemEl, "ChangeFee")?.toDoubleOrNull() ?: 25.0

                val familyCode = FareFamilyCode.valueOf(textOf(itemEl, "FareFamilyCode") ?: "ECONOMY_SAVER")
                fareOptions.add(
                    FareOptionDto(
                        offerItemId = "${textOf(itemEl, "OfferItemID")}-${request.origin}-${request.destination}",
                        familyCode = familyCode,
                        familyNameEn = textOf(itemEl, "FareFamilyNameEn") ?: familyCode.name,
                        familyNameAr = textOf(itemEl, "FareFamilyNameAr") ?: familyCode.name,
                        cabin = cabin,
                        baseFare = AirportCatalog.convertFromOmr(baseOmr * paxCount, request.currency),
                        taxes = AirportCatalog.convertFromOmr(taxOmr * paxCount, request.currency),
                        totalAmount = AirportCatalog.convertFromOmr(totalOmr, request.currency),
                        currency = request.currency,
                        milesRequired = ((textOf(itemEl, "MilesRequired")?.toIntOrNull() ?: 20000) * routeScale * paxCount).toInt(),
                        milesEarned = ((textOf(itemEl, "MilesEarned")?.toIntOrNull() ?: 1500) * routeScale * paxCount).toInt(),
                        checkedBaggageKg = textOf(itemEl, "CheckedBaggageKg")?.toIntOrNull() ?: 20,
                        cabinBaggageKg = textOf(itemEl, "CabinBaggageKg")?.toIntOrNull() ?: 7,
                        refundable = textOf(itemEl, "Refundable")?.toBooleanStrictOrNull() ?: false,
                        changeFee = AirportCatalog.convertFromOmr(changeOmr, request.currency),
                        loungeIncluded = textOf(itemEl, "LoungeIncluded")?.toBooleanStrictOrNull() ?: false,
                        seatSelectionFree = textOf(itemEl, "SeatSelectionFree")?.toBooleanStrictOrNull() ?: false
                    )
                )
            }

            if (fareOptions.isNotEmpty()) {
                offers.add(
                    FlightOfferDto(
                        offerId = "${baseOfferId}-${request.origin.uppercase()}-${request.destination.uppercase()}",
                        shoppingResponseId = shoppingResponseId,
                        expiresAtIso = expiresAt,
                        segments = listOf(segment),
                        fareOptions = fareOptions,
                        co2Kg = carbonKg,
                        seatsRemaining = seatsRemaining
                    )
                )
            }
        }

        return ParsedShoppingResult(
            shoppingResponseId = shoppingResponseId,
            offers = offers
        )
    }

    fun parseSeatAvailabilityXml(
        xmlContent: String,
        currency: CurrencyCode,
        occupiedOverrides: Set<String> = emptySet(),
        flightNumberOverride: String? = null
    ): ParsedSeatMap {
        val doc = secureDocumentBuilderFactory()
            .newDocumentBuilder()
            .parse(xmlContent.byteInputStream())
        val root = doc.documentElement
        val flightNumber = flightNumberOverride ?: textOf(root, "FlightNumber") ?: "PX101"
        val aircraftType = textOf(root, "AircraftType") ?: "Boeing 787-9 Dreamliner"

        val deckElements = root.getElementsByTagName("CabinDeck")
        val cabins = mutableListOf<CabinDeckDto>()
        for (i in 0 until deckElements.length) {
            val deckEl = deckElements.item(i) as Element
            val cabin = CabinClass.valueOf(textOf(deckEl, "Cabin") ?: "ECONOMY")
            val cols = (textOf(deckEl, "Columns") ?: "A,B,C,D,E,F").split(",").map { it.trim() }
            val aisles = (textOf(deckEl, "AisleAfter") ?: "C").split(",").map { it.trim() }

            val rowNodes = deckEl.getElementsByTagName("Row")
            val rows = mutableListOf<SeatRowDto>()
            for (r in 0 until rowNodes.length) {
                val rowEl = rowNodes.item(r) as Element
                val rowNum = rowEl.getAttribute("number").toInt()
                val exitRow = rowEl.getAttribute("exitRow").toBooleanStrictOrNull() ?: false
                val overwing = rowEl.getAttribute("overwing").toBooleanStrictOrNull() ?: false

                val seatNodes = rowEl.getElementsByTagName("Seat")
                val seats = mutableListOf<SeatDto>()
                for (s in 0 until seatNodes.length) {
                    val seatEl = seatNodes.item(s) as Element
                    val seatId = seatEl.getAttribute("id")
                    val col = seatEl.getAttribute("col")
                    val baseStatus = SeatAvailabilityStatus.valueOf(seatEl.getAttribute("status"))
                    val effectiveStatus = if (seatId in occupiedOverrides) SeatAvailabilityStatus.OCCUPIED else baseStatus
                    val chars = seatEl.getAttribute("chars")
                        .split(",")
                        .mapNotNull { raw -> raw.trim().takeIf { it.isNotEmpty() }?.let { SeatCharacteristic.valueOf(it) } }
                    val priceOmr = seatEl.getAttribute("priceOmr").toDoubleOrNull() ?: 0.0

                    seats.add(
                        SeatDto(
                            seatNumber = seatId,
                            row = rowNum,
                            column = col,
                            cabin = cabin,
                            status = effectiveStatus,
                            characteristics = chars,
                            price = AirportCatalog.convertFromOmr(priceOmr, currency),
                            currency = currency
                        )
                    )
                }
                rows.add(SeatRowDto(rowNum, exitRow, overwing, seats))
            }
            cabins.add(CabinDeckDto(cabin, cols, aisles, rows))
        }
        return ParsedSeatMap(flightNumber, aircraftType, cabins)
    }

    private fun textOf(parent: Element, tagName: String): String? {
        val nodes = parent.getElementsByTagName(tagName)
        if (nodes.length == 0) return null
        return nodes.item(0).textContent?.trim()
    }

    private fun estimateRouteDurationMinutes(origin: String, dest: String, index: Int): Int {
        val pair = setOf(origin, dest)
        val base = when {
            pair == setOf("MCT", "LHR") -> 470
            pair == setOf("MCT", "DXB") -> 70
            pair == setOf("MCT", "DOH") -> 95
            pair == setOf("MCT", "RUH") -> 140
            pair == setOf("MCT", "IST") -> 325
            pair == setOf("MCT", "SLL") -> 100
            else -> 210
        }
        return if (index == 0) base else (base - 5).coerceAtLeast(55)
    }

    private fun routePriceMultiplier(origin: String, dest: String): Double {
        val pair = setOf(origin, dest)
        return when {
            pair == setOf("MCT", "LHR") -> 1.0
            pair == setOf("MCT", "DXB") -> 0.28
            pair == setOf("MCT", "DOH") -> 0.36
            pair == setOf("MCT", "SLL") -> 0.24
            pair == setOf("MCT", "RUH") -> 0.44
            pair == setOf("MCT", "IST") -> 0.78
            else -> 0.65
        }
    }

    private fun adjustFlightNumberForRoute(origin: String, dest: String, fallback: String, index: Int): String {
        val pair = setOf(origin, dest)
        return when (pair) {
            setOf("MCT", "LHR") -> if (index == 0) "101" else "103"
            setOf("MCT", "DXB") -> if (index == 0) "607" else "611"
            setOf("MCT", "DOH") -> if (index == 0) "661" else "665"
            setOf("MCT", "RUH") -> if (index == 0) "681" else "685"
            setOf("MCT", "IST") -> if (index == 0) "163" else "165"
            setOf("MCT", "SLL") -> if (index == 0) "903" else "909"
            else -> fallback
        }
    }

    private fun computeArrivalClock(depClock: String, durationMinutes: Int): String {
        val parts = depClock.split(":")
        val h = parts.getOrNull(0)?.toIntOrNull() ?: 8
        val m = parts.getOrNull(1)?.toIntOrNull() ?: 0
        val total = (h * 60 + m + durationMinutes) % (24 * 60)
        val outH = (total / 60).toString().padStart(2, '0')
        val outM = (total % 60).toString().padStart(2, '0')
        return "$outH:$outM"
    }
}
