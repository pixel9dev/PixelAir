package com.pixelair.network

import com.pixelair.contract.*
import io.ktor.client.HttpClient
import io.ktor.client.call.body
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.plugins.contentnegotiation.ContentNegotiation
import io.ktor.client.plugins.logging.LogLevel
import io.ktor.client.plugins.logging.Logger
import io.ktor.client.plugins.logging.Logging
import io.ktor.client.request.*
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.contentType
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import io.ktor.serialization.kotlinx.json.json
import kotlinx.serialization.json.Json
import kotlin.random.Random

class BffHttpException(val error: BffErrorDto) : Exception(error.detail)

private val SHARED_JSON_CONFIG = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

private val SENSITIVE_HEADER_REGEX = Regex(
    """(?i)(authorization|x-api-key|cookie|set-cookie):\s*.*"""
)

private val SENSITIVE_FIELD_REGEX = Regex(
    """(?i)"(passportNumber|passcode|otpCode|cavvToken|paymentToken)"\s*:\s*"[^"]*""""
)

/**
 * Pure KMP Ktor REST client communicating exclusively with the PixelAir BFF middleware.
 * Never holds Sabre EPR/Client Secrets or Accelya API keys.
 */
class PixelAirBffApiClient(
    engineProvider: () -> HttpClientEngine,
    val baseUrl: String = defaultBffBaseUrl()
) {
    constructor(engine: HttpClientEngine, baseUrl: String = defaultBffBaseUrl()) :
        this({ engine }, baseUrl)

    constructor(baseUrl: String = defaultBffBaseUrl()) :
        this({ createPinnedBffEngine() }, baseUrl)

    private val client: HttpClient by lazy {
        HttpClient(engineProvider()) {
            install(ContentNegotiation) {
                json(SHARED_JSON_CONFIG)
            }
            install(HttpTimeout) {
                connectTimeoutMillis = 1_200
                requestTimeoutMillis = 10_000
            }
            install(Logging) {
                level = LogLevel.HEADERS
                logger = object : Logger {
                    override fun log(message: String) {
                        val safeHeaders = SENSITIVE_HEADER_REGEX.replace(message, "$1: [REDACTED]")
                        val safe = SENSITIVE_FIELD_REGEX.replace(safeHeaders, """"$1":"[REDACTED]"""")
                        println("[PixelAir-Ktor] $safe")
                    }
                }
            }
        }
    }

    suspend fun getAirports(): List<AirportDto> =
        execute { client.get("$baseUrl/api/v1/airports") }

    suspend fun searchFlights(request: AirShoppingRequest): AirShoppingResponse =
        execute {
            client.post("$baseUrl/api/v1/flights/search") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun getSeatMap(offerId: String, currency: CurrencyCode): SeatMapResponse =
        execute {
            val safeOfferId = offerId.encodeURLPathPart()
            client.get("$baseUrl/api/v1/offers/$safeOfferId/seatmap?currency=${currency.name}") {
                header("X-Correlation-Id", correlationId())
            }
        }

    suspend fun priceOffer(request: OfferPriceRequest): OfferPriceResponse =
        execute {
            client.post("$baseUrl/api/v1/offers/price") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun initiateThreeDs(request: ThreeDsInitRequest): ThreeDsInitResponse =
        execute {
            client.post("$baseUrl/api/v1/payments/3ds/initiate") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun verifyThreeDs(request: ThreeDsVerifyRequest): ThreeDsVerifyResponse =
        execute {
            client.post("$baseUrl/api/v1/payments/3ds/verify") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun createOrder(request: OrderCreateRequest): BookingOrderDto =
        execute {
            client.post("$baseUrl/api/v1/orders") {
                header("X-Correlation-Id", correlationId())
                header("Idempotency-Key", request.idempotencyKey)
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun listOrders(): List<BookingOrderDto> =
        execute { client.get("$baseUrl/api/v1/orders") }

    suspend fun retrieveOrder(reference: String): BookingOrderDto =
        execute {
            val safeRef = reference.trim().encodeURLPathPart()
            client.get("$baseUrl/api/v1/orders/$safeRef") {
                header("X-Correlation-Id", correlationId())
            }
        }

    suspend fun changeSeat(orderId: String, newSeatNumber: String): BookingOrderDto =
        execute {
            val safeOrderId = orderId.trim().encodeURLPathPart()
            client.patch("$baseUrl/api/v1/orders/$safeOrderId/seats") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(SeatChangeRequest(newSeatNumber))
            }
        }

    suspend fun acceptReaccommodation(orderId: String): BookingOrderDto =
        execute {
            val safeOrderId = orderId.trim().encodeURLPathPart()
            client.post("$baseUrl/api/v1/orders/$safeOrderId/reaccommodation/accept") {
                header("X-Correlation-Id", correlationId())
            }
        }

    suspend fun cancelOrder(orderId: String): OrderCancelResponse =
        execute {
            val safeOrderId = orderId.trim().encodeURLPathPart()
            client.post("$baseUrl/api/v1/orders/$safeOrderId/cancel") {
                header("X-Correlation-Id", correlationId())
            }
        }

    suspend fun checkIn(request: CheckInRequest): BoardingPassDto =
        execute {
            client.post("$baseUrl/api/v1/checkin") {
                header("X-Correlation-Id", correlationId())
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun getGoogleWalletPass(passId: String, orderId: String): GoogleWalletPassResponse =
        execute {
            client.post("$baseUrl/api/v1/wallet/boarding-pass-jwt") {
                contentType(ContentType.Application.Json)
                setBody(GoogleWalletPassRequest(passId, orderId))
            }
        }

    suspend fun loginLoyalty(request: LoyaltyLoginRequest): LoyaltyProfileDto =
        execute {
            client.post("$baseUrl/api/v1/loyalty/login") {
                contentType(ContentType.Application.Json)
                setBody(request)
            }
        }

    suspend fun getLoyaltyProfile(): LoyaltyProfileDto =
        execute { client.get("$baseUrl/api/v1/loyalty/profile") }

    suspend fun getRecentTraces(): List<BffTraceEventDto> =
        execute { client.get("$baseUrl/api/v1/diagnostics/traces") }

    private suspend inline fun <reified T> execute(block: () -> HttpResponse): T {
        val response = block()
        if (response.status.isSuccess()) {
            return response.body()
        }
        val raw = response.bodyAsText()
        val parsed = runCatching { SHARED_JSON_CONFIG.decodeFromString<BffErrorDto>(raw) }.getOrNull()
        throw BffHttpException(
            parsed ?: BffErrorDto(
                errorCode = "HTTP_${response.status.value}",
                httpStatus = response.status.value,
                title = "BFF Request Failed (${response.status.value})",
                detail = raw.ifBlank { response.status.description },
                retryable = response.status.value >= 500,
                correlationId = "UNKNOWN",
                suggestedAction = "Retry or switch to Embedded Loopback Sandbox."
            )
        )
    }

    private fun correlationId(): String {
        val num = Random.nextInt(100_000, 999_999)
        return "MOB-$num"
    }
}
