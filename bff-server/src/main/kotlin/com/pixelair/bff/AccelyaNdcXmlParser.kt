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
import java.util.concurrent.ConcurrentHashMap
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilder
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
 *
 * Performance & Security:
 * - Uses a ThreadLocal XXE-hardened DocumentBuilder (no factory reallocation per request).
 * - Caches parsed XML template ASTs so repeated fixture lookups run in O(1) without DOM churn.
 */
class AccelyaNdcXmlParser {

    private data class RawSegmentTemplate(
        val segId: String,
        val carrier: String,
        val number: String,
        val depTime: String
    )

    private data class RawFareTemplate(
        val offerItemId: String,
        val familyCode: FareFamilyCode,
        val familyNameEn: String,
        val familyNameAr: String,
        val cabin: CabinClass,
        val baseOmr: Double,
        val taxOmr: Double,
        val changeOmr: Double,
        val milesRequired: Int,
        val milesEarned: Int,
        val checkedBaggageKg: Int,
        val cabinBaggageKg: Int,
        val refundable: Boolean,
        val loungeIncluded: Boolean,
        val seatSelectionFree: Boolean
    )

    private data class RawOfferTemplate(
        val offerId: String,
        val segRef: String,
        val expiresAt: String,
        val seatsRemaining: Int,
        val carbonKg: Int,
        val items: List<RawFareTemplate>
    )

    private data class ShoppingXmlTemplate(
        val shoppingResponseId: String,
        val segments: Map<String, RawSegmentTemplate>,
        val offers: List<RawOfferTemplate>
    )

    private data class SeatXmlTemplate(
        val flightNumber: String,
        val aircraftType: String,
        val cabins: List<CabinDeckDto>
    )

    private val shoppingCache = ConcurrentHashMap<Int, ShoppingXmlTemplate>()
    private val seatCache = ConcurrentHashMap<Int, SeatXmlTemplate>()

    private val threadLocalBuilder: ThreadLocal<DocumentBuilder> = ThreadLocal.withInitial {
        DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            setFeature("http://xml.org/sax/features/external-general-entities", false)
            setFeature("http://xml.org/sax/features/external-parameter-entities", false)
            isExpandEntityReferences = false
        }.newDocumentBuilder()
    }

    fun parseAirShoppingXml(
        xmlContent: String,
        request: AirShoppingRequest
    ): ParsedShoppingResult {
        val template = shoppingCache.computeIfAbsent(xmlContent.hashCode()) {
            parseShoppingTemplate(xmlContent)
        }

        val originCode = request.origin.uppercase()
        val destCode = request.destination.uppercase()
        val originAirport = AirportCatalog.find(originCode)
        val destAirport = AirportCatalog.find(destCode)
        val routeScale = routePriceMultiplier(originCode, destCode)
        val paxCount = request.passengers.coerceAtLeast(1)

        val projectedSegments = mutableMapOf<String, FlightSegmentDto>()
        template.segments.values.forEachIndexed { idx, raw ->
            val adjustedDuration = estimateRouteDurationMinutes(originCode, destCode, idx)
            projectedSegments[raw.segId] = FlightSegmentDto(
                segmentId = "${raw.segId}-$originCode-$destCode",
                marketingCarrier = raw.carrier,
                flightNumber = "${raw.carrier}${adjustFlightNumberForRoute(originCode, destCode, raw.number, idx)}",
                aircraftType = if (adjustedDuration > 240) "Boeing 787-9 Dreamliner" else "Boeing 737 MAX 8",
                origin = originAirport,
                destination = destAirport,
                departureTimeIso = "${request.departureDate}T${raw.depTime}:00",
                arrivalTimeIso = "${request.departureDate}T${computeArrivalClock(raw.depTime, adjustedDuration)}:00",
                durationMinutes = adjustedDuration,
                terminalOrigin = originAirport.defaultTerminal,
                terminalDestination = destAirport.defaultTerminal
            )
        }

        val offers = template.offers.mapNotNull { offer ->
            val segment = projectedSegments[offer.segRef] ?: return@mapNotNull null
            val fareOptions = offer.items
                .filter { request.cabinPreference == null || request.cabinPreference == it.cabin }
                .map { item ->
                    val base = item.baseOmr * routeScale
                    val tax = item.taxOmr * (0.6 + 0.4 * routeScale)
                    FareOptionDto(
                        offerItemId = "${item.offerItemId}-$originCode-$destCode",
                        familyCode = item.familyCode,
                        familyNameEn = item.familyNameEn,
                        familyNameAr = item.familyNameAr,
                        cabin = item.cabin,
                        baseFare = AirportCatalog.convertFromOmr(base * paxCount, request.currency),
                        taxes = AirportCatalog.convertFromOmr(tax * paxCount, request.currency),
                        totalAmount = AirportCatalog.convertFromOmr((base + tax) * paxCount, request.currency),
                        currency = request.currency,
                        milesRequired = (item.milesRequired * routeScale * paxCount).toInt(),
                        milesEarned = (item.milesEarned * routeScale * paxCount).toInt(),
                        checkedBaggageKg = item.checkedBaggageKg,
                        cabinBaggageKg = item.cabinBaggageKg,
                        refundable = item.refundable,
                        changeFee = AirportCatalog.convertFromOmr(item.changeOmr, request.currency),
                        loungeIncluded = item.loungeIncluded,
                        seatSelectionFree = item.seatSelectionFree
                    )
                }
            if (fareOptions.isEmpty()) return@mapNotNull null
            FlightOfferDto(
                offerId = "${offer.offerId}-$originCode-$destCode",
                shoppingResponseId = template.shoppingResponseId,
                expiresAtIso = offer.expiresAt,
                segments = listOf(segment),
                fareOptions = fareOptions,
                co2Kg = (offer.carbonKg * routeScale).toInt().coerceAtLeast(65),
                seatsRemaining = offer.seatsRemaining
            )
        }

        return ParsedShoppingResult(template.shoppingResponseId, offers)
    }

    fun parseSeatAvailabilityXml(
        xmlContent: String,
        currency: CurrencyCode,
        occupiedOverrides: Set<String> = emptySet(),
        flightNumberOverride: String? = null
    ): ParsedSeatMap {
        val template = seatCache.computeIfAbsent(xmlContent.hashCode()) {
            parseSeatTemplate(xmlContent)
        }
        val projectedCabins = template.cabins.map { deck ->
            deck.copy(
                rows = deck.rows.map { row ->
                    row.copy(
                        seats = row.seats.map { seat ->
                            val status = if (seat.seatNumber in occupiedOverrides) {
                                SeatAvailabilityStatus.OCCUPIED
                            } else {
                                seat.status
                            }
                            seat.copy(
                                status = status,
                                price = AirportCatalog.convertFromOmr(seat.price, currency),
                                currency = currency
                            )
                        }
                    )
                }
            )
        }
        return ParsedSeatMap(
            flightNumber = flightNumberOverride ?: template.flightNumber,
            aircraftType = template.aircraftType,
            cabins = projectedCabins
        )
    }

    private fun parseShoppingTemplate(xmlContent: String): ShoppingXmlTemplate {
        val builder = threadLocalBuilder.get()
        builder.reset()
        val doc = builder.parse(xmlContent.byteInputStream())
        val root = doc.documentElement
        val shoppingResponseId = textOf(root, "ShoppingResponseID") ?: "FLX-SHOP-DYNAMIC"

        val segmentElements = root.getElementsByTagName("PaxSegment")
        val segments = linkedMapOf<String, RawSegmentTemplate>()
        for (i in 0 until segmentElements.length) {
            val segEl = segmentElements.item(i) as Element
            val segId = textOf(segEl, "PaxSegmentID") ?: continue
            segments[segId] = RawSegmentTemplate(
                segId = segId,
                carrier = textOf(segEl, "MarketingCarrierCode") ?: "PX",
                number = textOf(segEl, "MarketingCarrierFlightNumberText") ?: "101",
                depTime = textOf(segEl, "DepartureDateTime") ?: "08:15"
            )
        }

        val offerElements = root.getElementsByTagName("Offer")
        val offers = mutableListOf<RawOfferTemplate>()
        for (i in 0 until offerElements.length) {
            val offerEl = offerElements.item(i) as Element
            val offerId = textOf(offerEl, "OfferID") ?: "OFFER-$i"
            val segRef = textOf(offerEl, "PaxSegmentRefID") ?: continue
            val expiresAt = textOf(offerEl, "OfferExpirationTimeLimitDateTime") ?: "2026-12-31T23:59:00Z"
            val seatsRemaining = textOf(offerEl, "SeatsRemaining")?.toIntOrNull() ?: 6
            val carbonKg = textOf(offerEl, "CarbonKg")?.toIntOrNull() ?: 350

            val itemNodes = offerEl.getElementsByTagName("OfferItem")
            val items = mutableListOf<RawFareTemplate>()
            for (j in 0 until itemNodes.length) {
                val itemEl = itemNodes.item(j) as Element
                val familyCode = FareFamilyCode.valueOf(textOf(itemEl, "FareFamilyCode") ?: "ECONOMY_SAVER")
                items.add(
                    RawFareTemplate(
                        offerItemId = textOf(itemEl, "OfferItemID") ?: "OI-$j",
                        familyCode = familyCode,
                        familyNameEn = textOf(itemEl, "FareFamilyNameEn") ?: familyCode.name,
                        familyNameAr = textOf(itemEl, "FareFamilyNameAr") ?: familyCode.name,
                        cabin = CabinClass.valueOf(textOf(itemEl, "Cabin") ?: "ECONOMY"),
                        baseOmr = textOf(itemEl, "BaseAmount")?.toDoubleOrNull() ?: 120.0,
                        taxOmr = textOf(itemEl, "TaxAmount")?.toDoubleOrNull() ?: 35.0,
                        changeOmr = textOf(itemEl, "ChangeFee")?.toDoubleOrNull() ?: 25.0,
                        milesRequired = textOf(itemEl, "MilesRequired")?.toIntOrNull() ?: 20000,
                        milesEarned = textOf(itemEl, "MilesEarned")?.toIntOrNull() ?: 1500,
                        checkedBaggageKg = textOf(itemEl, "CheckedBaggageKg")?.toIntOrNull() ?: 20,
                        cabinBaggageKg = textOf(itemEl, "CabinBaggageKg")?.toIntOrNull() ?: 7,
                        refundable = textOf(itemEl, "Refundable")?.toBooleanStrictOrNull() ?: false,
                        loungeIncluded = textOf(itemEl, "LoungeIncluded")?.toBooleanStrictOrNull() ?: false,
                        seatSelectionFree = textOf(itemEl, "SeatSelectionFree")?.toBooleanStrictOrNull() ?: false
                    )
                )
            }
            offers.add(RawOfferTemplate(offerId, segRef, expiresAt, seatsRemaining, carbonKg, items))
        }
        return ShoppingXmlTemplate(shoppingResponseId, segments, offers)
    }

    private fun parseSeatTemplate(xmlContent: String): SeatXmlTemplate {
        val builder = threadLocalBuilder.get()
        builder.reset()
        val doc = builder.parse(xmlContent.byteInputStream())
        val root = doc.documentElement
        val flightNumber = textOf(root, "FlightNumber") ?: "PX101"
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
                            status = baseStatus,
                            characteristics = chars,
                            price = priceOmr,
                            currency = CurrencyCode.OMR
                        )
                    )
                }
                rows.add(SeatRowDto(rowNum, exitRow, overwing, seats))
            }
            cabins.add(CabinDeckDto(cabin, cols, aisles, rows))
        }
        return SeatXmlTemplate(flightNumber, aircraftType, cabins)
    }

    private fun textOf(parent: Element, tagName: String): String? {
        val nodes = parent.getElementsByTagName(tagName)
        if (nodes.length == 0) return null
        return nodes.item(0).textContent?.trim()
    }

    private fun estimateRouteDurationMinutes(origin: String, dest: String, index: Int): Int {
        val pair = setOf(origin, dest)
        val base = when (pair) {
            setOf("MCT", "LHR") -> 470
            setOf("MCT", "DXB") -> 70
            setOf("MCT", "DOH") -> 95
            setOf("MCT", "RUH") -> 140
            setOf("MCT", "IST") -> 325
            setOf("MCT", "SLL") -> 100
            else -> 210
        }
        return if (index == 0) base else (base - 5).coerceAtLeast(55)
    }

    private fun routePriceMultiplier(origin: String, dest: String): Double {
        val pair = setOf(origin, dest)
        return when (pair) {
            setOf("MCT", "LHR") -> 1.0
            setOf("MCT", "DXB") -> 0.28
            setOf("MCT", "DOH") -> 0.36
            setOf("MCT", "SLL") -> 0.24
            setOf("MCT", "RUH") -> 0.44
            setOf("MCT", "IST") -> 0.78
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
