package com.pixelair.domain

import com.pixelair.contract.*

class SearchFlightsUseCase(
    private val repository: AirlineBookingRepository
) {
    suspend operator fun invoke(request: AirShoppingRequest): AirlineResult<AirShoppingResponse> {
        if (request.origin.equals(request.destination, ignoreCase = true)) {
            return AirlineResult.Failure(
                BffErrorDto(
                    errorCode = "INVALID_ROUTE",
                    httpStatus = 400,
                    title = "Origin and destination must differ",
                    detail = "Select distinct departure and arrival airports.",
                    retryable = false,
                    correlationId = "LOCAL-VALIDATION",
                    suggestedAction = "Choose another destination."
                )
            )
        }
        return repository.searchFlights(request)
    }
}

class CheckoutOrderUseCase(
    private val repository: AirlineBookingRepository
) {
    suspend fun verifyAndCreateOrder(
        offerId: String,
        pricedOffer: OfferPriceResponse,
        passenger: PassengerInputDto,
        selectedSeatNumber: String?,
        ancillaryCodes: List<String>,
        paymentMethod: PaymentMethodType,
        threeDsChallengeId: String,
        otpOrToken: String,
        idempotencyKey: String,
        simulationMode: FailureSimulationMode
    ): AirlineResult<BookingOrderDto> {
        val verifyRes = repository.verifyThreeDs(
            ThreeDsVerifyRequest(
                challengeId = threeDsChallengeId,
                otpCode = otpOrToken,
                simulateFailure = simulationMode == FailureSimulationMode.THREE_DS_DECLINED
            )
        )
        return when (verifyRes) {
            is AirlineResult.Failure -> verifyRes
            is AirlineResult.Success -> {
                val pspTx = verifyRes.data.pspTransactionId ?: "PSP-FALLBACK"
                repository.createOrder(
                    OrderCreateRequest(
                        offerId = offerId,
                        pricedOfferId = pricedOffer.pricedOfferId,
                        offerItemId = pricedOffer.offerItemId,
                        fareGuaranteeToken = pricedOffer.fareGuaranteeToken,
                        passenger = passenger,
                        selectedSeatNumber = selectedSeatNumber,
                        ancillaryCodes = ancillaryCodes,
                        paymentMethod = paymentMethod,
                        pspTransactionId = pspTx,
                        threeDsChallengeId = threeDsChallengeId,
                        idempotencyKey = idempotencyKey,
                        currency = pricedOffer.currency,
                        simulationMode = simulationMode
                    )
                )
            }
        }
    }
}

/**
 * Generates a deterministic 21x21 visual 2D matrix from an IATA BCBP payload
 * with finder patterns so mobile boarding passes render crisp vector barcodes across KMP targets.
 */
object BarcodeMatrixGenerator {
    fun generateMatrix(payload: String, size: Int = 21): List<List<Boolean>> {
        val grid = MutableList(size) { MutableList(size) { false } }

        fun drawFinder(top: Int, left: Int) {
            for (r in 0..6) {
                for (c in 0..6) {
                    val border = r == 0 || r == 6 || c == 0 || c == 6
                    val center = r in 2..4 && c in 2..4
                    grid[top + r][left + c] = border || center
                }
            }
        }
        drawFinder(0, 0)
        drawFinder(0, size - 7)
        drawFinder(size - 7, 0)

        var seed = payload.fold(0x811C9DC5.toInt()) { acc, ch ->
            (acc xor ch.code) * 0x01000193
        }
        for (r in 0 until size) {
            for (c in 0 until size) {
                val inFinder = (r < 8 && c < 8) || (r < 8 && c >= size - 8) || (r >= size - 8 && c < 8)
                if (!inFinder) {
                    seed = seed xor (seed shl 13)
                    seed = seed xor (seed ushr 17)
                    seed = seed xor (seed shl 5)
                    val charBit = payload[((r * size + c) % payload.length.coerceAtLeast(1))].code
                    grid[r][c] = ((seed xor charBit) and 1) == 0
                }
            }
        }
        return grid
    }
}
