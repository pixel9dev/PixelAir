package com.pixelair.bff

import com.pixelair.contract.BookingOrderDto
import com.pixelair.contract.BoardingPassDto
import com.pixelair.contract.CheckInRequest
import com.pixelair.contract.IataBcbpFormatter
import com.pixelair.contract.OrderSyncState
import com.pixelair.contract.ReaccommodationNoticeDto
import com.pixelair.contract.SabrePnrMirrorDto
import org.w3c.dom.Element
import java.time.Instant
import java.time.LocalDate
import javax.xml.XMLConstants
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Simulates and parses SabreSonic PSS / Departure Control System (DCS) responses
 * synchronized with Accelya FLX ONE Orders via PSS Sync.
 */
class SabrePssAdapter {

    data class SabreXmlSnapshot(
        val recordLocator: String,
        val pcc: String,
        val eTicketNumber: String,
        val transactionIndicator: String
    )

    fun parseGetReservationXml(xmlContent: String): SabreXmlSnapshot {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true)
            setFeature("http://apache.org/xml/features/disallow-doctype-decl", true)
            isExpandEntityReferences = false
        }
        val doc = factory.newDocumentBuilder().parse(xmlContent.byteInputStream())
        val root: Element = doc.documentElement
        val pnr = firstText(root, "RecordLocator") ?: "OMX92K"
        val pcc = firstText(root, "PseudoCityCode") ?: "MCT1A"
        val ticket = firstText(root, "TicketNumber") ?: "910-2481903341"
        val indicator = firstText(root, "TransactionIndicator") ?: "TK"
        return SabreXmlSnapshot(pnr, pcc, ticket, indicator)
    }

    fun createMirroredPnr(
        pnrLocator: String,
        syncState: OrderSyncState
    ): SabrePnrMirrorDto {
        val digits = (1000000000L + (pnrLocator.hashCode().toLong() and 0x7FFFFFFFL) % 8999999999L)
        return SabrePnrMirrorDto(
            pnrLocator = pnrLocator,
            pssSystem = "SabreSonic PSS (MCT1A)",
            syncState = syncState,
            eTicketNumber = "910-$digits",
            ticketStatus = if (syncState == OrderSyncState.PENDING_PSS_SYNC) "PENDING_TK" else "OPEN_FOR_USE",
            dcsReady = syncState == OrderSyncState.SYNCED || syncState == OrderSyncState.CHECKED_IN,
            lastSyncedAtIso = Instant.now().toString()
        )
    }

    fun buildReaccommodationNotice(order: BookingOrderDto): ReaccommodationNoticeDto {
        val seg = order.segments.first()
        val shiftedDeparture = shiftMinutes(seg.departureTimeIso, 45)
        return ReaccommodationNoticeDto(
            noticeId = "REACC-${order.sabrePnr.pnrLocator}",
            oldDepartureIso = seg.departureTimeIso,
            newDepartureIso = shiftedDeparture,
            oldGate = "A04",
            newGate = "B11",
            reasonEn = "Operational aircraft swap to Boeing 787-9 (Sabre PSS Sync schedule update)",
            reasonAr = "تعديل تشغيلي في الطائرة إلى بوينغ 787-9 (تحديث جدول Sabre PSS)",
            accepted = false
        )
    }

    fun performDcsCheckIn(
        order: BookingOrderDto,
        request: CheckInRequest,
        sequenceCounter: Int
    ): BoardingPassDto {
        val segment = order.segments.first()
        val seat = order.selectedSeat ?: "14A"
        val cabin = if (order.fareFamily.name.startsWith("BUSINESS")) {
            com.pixelair.contract.CabinClass.BUSINESS
        } else {
            com.pixelair.contract.CabinClass.ECONOMY
        }
        val group = if (cabin == com.pixelair.contract.CabinClass.BUSINESS) "Group 1 (Priority)" else "Group 3"
        val seqStr = sequenceCounter.toString().padStart(4, '0')
        val julian = LocalDate.now().dayOfYear
        val digits = segment.flightNumber.filter { it.isDigit() }.ifEmpty { "101" }
        val bcbp = IataBcbpFormatter.formatM1(
            passengerLastName = order.passenger.lastName,
            passengerFirstName = order.passenger.firstName,
            pnrLocator = order.sabrePnr.pnrLocator,
            origin = segment.origin.code,
            destination = segment.destination.code,
            carrierCode = segment.marketingCarrier,
            flightNumberDigits = digits,
            julianDayOfYear = julian,
            compartmentCode = if (cabin == com.pixelair.contract.CabinClass.BUSINESS) "J" else "Y",
            seatNumber = seat,
            sequenceNumber = seqStr
        )
        val bagTag = if (request.bagCount > 0) "0910${(100000 + sequenceCounter * 37) % 999999}" else null

        return BoardingPassDto(
            passId = "BP-${order.sabrePnr.pnrLocator}-$seqStr",
            orderId = order.orderId,
            pnrLocator = order.sabrePnr.pnrLocator,
            eTicketNumber = order.sabrePnr.eTicketNumber,
            passengerName = "${order.passenger.lastName.uppercase()}/${order.passenger.firstName.uppercase()}",
            flightNumber = segment.flightNumber,
            origin = segment.origin.code,
            destination = segment.destination.code,
            departureTimeIso = segment.departureTimeIso,
            boardingTimeIso = shiftMinutes(segment.departureTimeIso, -45),
            gate = order.reaccommodation?.newGate ?: "A09",
            terminal = segment.terminalOrigin,
            seatNumber = seat,
            cabin = cabin,
            boardingGroup = group,
            sequenceNumber = seqStr,
            bcbpPayload = bcbp,
            bagTagNumber = bagTag,
            issuedAtIso = Instant.now().toString()
        )
    }

    private fun firstText(root: Element, localName: String): String? {
        val nodes = root.getElementsByTagNameNS("*", localName)
        if (nodes.length > 0) return nodes.item(0).textContent?.trim()
        val fallback = root.getElementsByTagName(localName)
        return if (fallback.length > 0) fallback.item(0).textContent?.trim() else null
    }

    private fun shiftMinutes(isoLocal: String, deltaMinutes: Int): String {
        val parts = isoLocal.split("T")
        if (parts.size != 2) return isoLocal
        val hm = parts[1].split(":")
        val h = hm.getOrNull(0)?.toIntOrNull() ?: return isoLocal
        val m = hm.getOrNull(1)?.toIntOrNull() ?: return isoLocal
        val total = ((h * 60 + m + deltaMinutes) + 24 * 60) % (24 * 60)
        return "${parts[0]}T${(total / 60).toString().padStart(2, '0')}:${(total % 60).toString().padStart(2, '0')}:00"
    }
}
