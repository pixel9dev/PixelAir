package com.pixelair.database

import com.pixelair.contract.BoardingPassDto
import com.pixelair.contract.BookingOrderDto
import kotlinx.datetime.Clock
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

/**
 * Offline-first SQLDelight cache storing synchronized Accelya Orders, mirrored Sabre PNRs,
 * and issued IATA BCBP boarding passes for airplane-mode & unstable airport Wi-Fi resilience.
 */
class OfflineBookingCache(driverFactory: DatabaseDriverFactory) {

    private val database = PixelAirDatabase(driverFactory.createDriver())
    private val queries = database.pixelAirDatabaseQueries
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun saveOrder(order: BookingOrderDto) {
        val seg = order.segments.firstOrNull()
        queries.upsertOrder(
            orderId = order.orderId,
            pnrLocator = order.sabrePnr.pnrLocator,
            flightNumber = seg?.flightNumber ?: "PX",
            originCode = seg?.origin?.code ?: "",
            destinationCode = seg?.destination?.code ?: "",
            departureIso = seg?.departureTimeIso ?: "",
            syncState = order.syncState.name,
            orderJson = json.encodeToString(order),
            updatedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        )
    }

    fun saveOrders(orders: List<BookingOrderDto>) {
        orders.forEach(::saveOrder)
    }

    fun getAllOrders(): List<BookingOrderDto> {
        return queries.selectAllOrders().executeAsList().mapNotNull { raw ->
            runCatching { json.decodeFromString<BookingOrderDto>(raw) }.getOrNull()
        }
    }

    fun findOrderByReference(reference: String): BookingOrderDto? {
        val clean = reference.trim()
        val raw = queries.selectOrderByReference(clean, clean).executeAsOneOrNull() ?: return null
        return runCatching { json.decodeFromString<BookingOrderDto>(raw) }.getOrNull()
    }

    fun saveBoardingPass(pass: BoardingPassDto) {
        queries.upsertBoardingPass(
            passId = pass.passId,
            orderId = pass.orderId,
            pnrLocator = pass.pnrLocator,
            flightNumber = pass.flightNumber,
            bcbpPayload = pass.bcbpPayload,
            passJson = json.encodeToString(pass),
            issuedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        )
    }

    fun getBoardingPass(orderId: String): BoardingPassDto? {
        val raw = queries.selectBoardingPassByOrderId(orderId).executeAsOneOrNull() ?: return null
        return runCatching { json.decodeFromString<BoardingPassDto>(raw) }.getOrNull()
    }

    fun saveRecentSearch(origin: String, destination: String) {
        val o = origin.uppercase()
        val d = destination.uppercase()
        queries.upsertRecentSearch(
            routeKey = "$o-$d",
            originCode = o,
            destinationCode = d,
            searchedAtEpochMs = Clock.System.now().toEpochMilliseconds()
        )
    }

    fun getRecentSearches(): List<Pair<String, String>> {
        return queries.selectRecentSearches().executeAsList().map { it.originCode to it.destinationCode }
    }
}
