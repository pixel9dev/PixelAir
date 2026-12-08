package com.pixelair.bff

import com.pixelair.contract.*
import io.ktor.http.*
import io.ktor.serialization.kotlinx.json.*
import io.ktor.server.application.*
import io.ktor.server.engine.*
import io.ktor.server.netty.*
import io.ktor.server.plugins.calllogging.*
import io.ktor.server.plugins.contentnegotiation.*
import io.ktor.server.plugins.cors.routing.*
import io.ktor.server.plugins.statuspages.*
import io.ktor.server.request.*
import io.ktor.server.response.*
import io.ktor.server.routing.*
import kotlinx.serialization.json.Json
import java.util.UUID

fun main() {
    val port = System.getenv("PORT")?.toIntOrNull() ?: 8080
    embeddedServer(Netty, port = port, host = "0.0.0.0") {
        configureBffModule()
    }.start(wait = true)
}

fun Application.configureBffModule(
    orchestrator: DualSystemOrchestrator = DualSystemOrchestrator()
) {
    install(ContentNegotiation) {
        json(
            Json {
                ignoreUnknownKeys = true
                encodeDefaults = true
                prettyPrint = false
            }
        )
    }

    install(CallLogging)

    install(CORS) {
        anyHost()
        allowHeader(HttpHeaders.ContentType)
        allowHeader(HttpHeaders.Authorization)
        allowHeader("X-Correlation-Id")
        allowHeader("Idempotency-Key")
        allowMethod(HttpMethod.Get)
        allowMethod(HttpMethod.Post)
        allowMethod(HttpMethod.Patch)
    }

    install(StatusPages) {
        exception<BffDomainException> { call, cause ->
            val corrId = call.request.header("X-Correlation-Id") ?: "COR-ERR"
            call.response.header("X-Correlation-Id", corrId)
            call.respond(
                HttpStatusCode.fromValue(cause.httpStatus),
                BffErrorDto(
                    errorCode = cause.errorCode,
                    httpStatus = cause.httpStatus,
                    title = cause.title,
                    detail = cause.detail,
                    retryable = cause.retryable,
                    correlationId = corrId,
                    suggestedAction = cause.suggestedAction
                )
            )
        }
        exception<Throwable> { call, cause ->
            val corrId = call.request.header("X-Correlation-Id") ?: "COR-500"
            call.response.header("X-Correlation-Id", corrId)
            call.respond(
                HttpStatusCode.InternalServerError,
                BffErrorDto(
                    errorCode = "BFF_INTERNAL_ERROR",
                    httpStatus = 500,
                    title = "Unexpected BFF Orchestration Error",
                    detail = cause.message ?: "Unknown server failure",
                    retryable = true,
                    correlationId = corrId,
                    suggestedAction = "Retry with exponential backoff."
                )
            )
        }
    }

    routing {
        get("/health") {
            call.respond(
                mapOf(
                    "status" to "UP",
                    "service" to "PixelAir Sabre + Accelya BFF",
                    "ndcVersion" to "21.3",
                    "pss" to "SabreSonic"
                )
            )
        }

        route("/api/v1") {
            get("/airports") {
                call.respond(AirportCatalog.airports.values.toList())
            }

            post("/flights/search") {
                val corrId = call.correlationId()
                val req = call.receive<AirShoppingRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.searchFlights(req, corrId))
            }

            get("/offers/{offerId}/seatmap") {
                val corrId = call.correlationId()
                val offerId = call.parameters["offerId"].orEmpty()
                val currency = call.request.queryParameters["currency"]
                    ?.let { runCatching { CurrencyCode.valueOf(it) }.getOrNull() }
                    ?: CurrencyCode.OMR
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.getSeatMap(offerId, currency, corrId))
            }

            post("/offers/price") {
                val corrId = call.correlationId()
                val req = call.receive<OfferPriceRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.priceOffer(req, corrId))
            }

            post("/payments/3ds/initiate") {
                val corrId = call.correlationId()
                val req = call.receive<ThreeDsInitRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.initiate3ds(req, corrId))
            }

            post("/payments/3ds/verify") {
                val corrId = call.correlationId()
                val req = call.receive<ThreeDsVerifyRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.verify3ds(req, corrId))
            }

            post("/orders") {
                val corrId = call.correlationId()
                val req = call.receive<OrderCreateRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(HttpStatusCode.Created, orchestrator.createOrder(req, corrId))
            }

            get("/orders") {
                call.respond(orchestrator.listOrders())
            }

            get("/orders/{reference}") {
                val corrId = call.correlationId()
                val ref = call.parameters["reference"].orEmpty()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.retrieveOrder(ref, corrId))
            }

            patch("/orders/{orderId}/seats") {
                val corrId = call.correlationId()
                val orderId = call.parameters["orderId"].orEmpty()
                val req = call.receive<SeatChangeRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.changeSeat(orderId, req, corrId))
            }

            post("/orders/{orderId}/reaccommodation/accept") {
                val corrId = call.correlationId()
                val orderId = call.parameters["orderId"].orEmpty()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.acceptReaccommodation(orderId, corrId))
            }

            post("/orders/{orderId}/cancel") {
                val corrId = call.correlationId()
                val orderId = call.parameters["orderId"].orEmpty()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.cancelOrder(orderId, corrId))
            }

            post("/checkin") {
                val corrId = call.correlationId()
                val req = call.receive<CheckInRequest>()
                call.response.header("X-Correlation-Id", corrId)
                call.respond(orchestrator.checkIn(req, corrId))
            }

            post("/wallet/boarding-pass-jwt") {
                val req = call.receive<GoogleWalletPassRequest>()
                call.respond(orchestrator.getGoogleWalletPass(req.orderId))
            }

            post("/loyalty/login") {
                val req = call.receive<LoyaltyLoginRequest>()
                call.respond(orchestrator.loginLoyalty(req))
            }

            get("/loyalty/profile") {
                call.respond(orchestrator.getLoyaltyProfile())
            }

            get("/diagnostics/traces") {
                call.respond(orchestrator.getRecentTraces())
            }
        }
    }
}

private fun ApplicationCall.correlationId(): String =
    request.header("X-Correlation-Id") ?: "COR-${UUID.randomUUID().toString().take(8).uppercase()}"
