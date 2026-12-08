package com.pixelair.bff

import com.pixelair.contract.PaymentMethodType
import com.pixelair.contract.ThreeDsInitRequest
import com.pixelair.contract.ThreeDsInitResponse
import com.pixelair.contract.ThreeDsVerifyRequest
import com.pixelair.contract.ThreeDsVerifyResponse
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Simulates PSP routing (Adyen MENA / Checkout.com) and EMV 3-D Secure 2 (3DS2) verification.
 */
class PaymentGatewayService {

    private data class ChallengeRecord(
        val challengeId: String,
        val pspProvider: String,
        val paymentMethod: PaymentMethodType,
        val authorized: Boolean = false
    )

    private val challenges = ConcurrentHashMap<String, ChallengeRecord>()

    fun initiate3ds(request: ThreeDsInitRequest): ThreeDsInitResponse {
        val provider = when (request.paymentMethod) {
            PaymentMethodType.GOOGLE_PAY -> "Adyen-MENA-Tokenized-GPay"
            PaymentMethodType.CARD_3DS -> "CheckoutCom-MENA-3DS2"
            PaymentMethodType.MILES_PLUS_CARD -> "PixelAir-CoBrand-PSP"
        }
        val challengeId = "3DS-${UUID.randomUUID().toString().take(8).uppercase()}"
        challenges[challengeId] = ChallengeRecord(
            challengeId = challengeId,
            pspProvider = provider,
            paymentMethod = request.paymentMethod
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

        if (request.simulateFailure || (request.otpCode != "123456" && request.otpCode != "GPAY_BIOMETRIC_OK")) {
            return ThreeDsVerifyResponse(
                challengeId = request.challengeId,
                authorized = false,
                cavvToken = null,
                pspTransactionId = null,
                failureReason = "3DS2 ACS authentication failed (invalid OTP or issuer decline)."
            )
        }

        challenges[request.challengeId] = record.copy(authorized = true)
        return ThreeDsVerifyResponse(
            challengeId = request.challengeId,
            authorized = true,
            cavvToken = "CAVV_${UUID.randomUUID().toString().take(12).uppercase()}",
            pspTransactionId = "PSP-${record.pspProvider.take(3).uppercase()}-${System.currentTimeMillis() % 1000000}",
            failureReason = null
        )
    }
}
