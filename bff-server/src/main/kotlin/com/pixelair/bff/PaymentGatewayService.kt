package com.pixelair.bff

import com.pixelair.contract.PaymentMethodType
import com.pixelair.contract.ThreeDsInitRequest
import com.pixelair.contract.ThreeDsInitResponse
import com.pixelair.contract.ThreeDsVerifyRequest
import com.pixelair.contract.ThreeDsVerifyResponse
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

/**
 * Simulates PSP routing (Adyen MENA / Checkout.com) and EMV 3-D Secure 2 (3DS2) verification
 * with atomic challenge consumption to prevent replay or authorization bypass during OrderCreate.
 */
class PaymentGatewayService {

    private data class ChallengeRecord(
        val challengeId: String,
        val pspProvider: String,
        val paymentMethod: PaymentMethodType,
        val amount: Double,
        val authorized: Boolean = false,
        val pspTransactionId: String? = null,
        val consumedForOrder: Boolean = false
    )

    private val secureRandom = SecureRandom()
    private val challenges = ConcurrentHashMap<String, ChallengeRecord>()

    fun initiate3ds(request: ThreeDsInitRequest): ThreeDsInitResponse {
        require(request.amount > 0.0) { "Payment amount must be positive." }
        val provider = when (request.paymentMethod) {
            PaymentMethodType.GOOGLE_PAY -> "Adyen-MENA-Tokenized-GPay"
            PaymentMethodType.CARD_3DS -> "CheckoutCom-MENA-3DS2"
            PaymentMethodType.MILES_PLUS_CARD -> "PixelAir-CoBrand-PSP"
        }
        val challengeId = "3DS-${randomToken(8)}"
        challenges[challengeId] = ChallengeRecord(
            challengeId = challengeId,
            pspProvider = provider,
            paymentMethod = request.paymentMethod,
            amount = request.amount
        )
        return ThreeDsInitResponse(
            challengeId = challengeId,
            pspProvider = provider,
            acsUrlPreview = "https://acs.sandbox-psp.example/3ds2/challenge/$challengeId",
            status = if (request.paymentMethod == PaymentMethodType.GOOGLE_PAY) "FRICTIONLESS_READY" else "CHALLENGE_REQUIRED",
            otpHint = "123456"
        )
    }

    fun verify3ds(request: ThreeDsVerifyRequest): ThreeDsVerifyResponse {
        val record = challenges[request.challengeId]
            ?: return ThreeDsVerifyResponse(
                challengeId = request.challengeId,
                authorized = false,
                cavvToken = null,
                pspTransactionId = null,
                failureReason = "Unknown or expired 3DS challenge session."
            )

        val validToken = (record.paymentMethod == PaymentMethodType.GOOGLE_PAY && request.otpCode == "GPAY_BIOMETRIC_OK") ||
            (request.otpCode == "123456")

        if (request.simulateFailure || !validToken) {
            return ThreeDsVerifyResponse(
                challengeId = request.challengeId,
                authorized = false,
                cavvToken = null,
                pspTransactionId = null,
                failureReason = "3DS2 ACS authentication failed (invalid OTP or issuer decline)."
            )
        }

        val pspTxId = "PSP-${record.pspProvider.take(3).uppercase()}-${randomDigits(6)}"
        challenges[request.challengeId] = record.copy(authorized = true, pspTransactionId = pspTxId)
        return ThreeDsVerifyResponse(
            challengeId = request.challengeId,
            authorized = true,
            cavvToken = "CAVV_${randomToken(12)}",
            pspTransactionId = pspTxId,
            failureReason = null
        )
    }

    /**
     * Verifies and atomically consumes a 3DS challenge authorization for OrderCreate,
     * preventing forged pspTransactionIds or cross-order challenge replay.
     */
    fun consumeAuthorization(challengeId: String, pspTransactionId: String): Boolean {
        var accepted = false
        challenges.computeIfPresent(challengeId) { _, existing ->
            if (existing.authorized && !existing.consumedForOrder && existing.pspTransactionId == pspTransactionId) {
                accepted = true
                existing.copy(consumedForOrder = true)
            } else {
                existing
            }
        }
        return accepted
    }

    private fun randomToken(length: Int): String {
        val bytes = ByteArray(length)
        secureRandom.nextBytes(bytes)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).take(length).uppercase()
    }

    private fun randomDigits(count: Int): String {
        return (1..count).joinToString("") { secureRandom.nextInt(10).toString() }
    }
}
