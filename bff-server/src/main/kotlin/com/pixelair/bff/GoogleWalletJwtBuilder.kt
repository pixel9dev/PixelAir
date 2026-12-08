package com.pixelair.bff

import com.pixelair.contract.BoardingPassDto
import com.pixelair.contract.GoogleWalletPassResponse
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import java.util.Base64

/**
 * Generates Google Wallet Flight Class + Flight Object payloads conforming to
 * Google Wallet Passes API (`savetowallet`) with IATA BCBP Resolution 792 barcode data.
 */
class GoogleWalletJwtBuilder(
    private val issuerId: String = System.getenv("GOOGLE_WALLET_ISSUER_ID") ?: "3388000000022901488"
) {
    private val prettyJson = Json { prettyPrint = true }

    fun buildPass(boardingPass: BoardingPassDto): GoogleWalletPassResponse {
        val classId = "$issuerId.pixelair_${boardingPass.flightNumber.lowercase()}_${boardingPass.origin.lowercase()}"
        val objectId = "$issuerId.${boardingPass.orderId.lowercase().replace("-", "_")}_${boardingPass.pnrLocator.lowercase()}"

        val claims = buildJsonObject {
            put("iss", "pixelair-wallet-signer@pixelair.iam.gserviceaccount.com")
            put("aud", "google")
            put("typ", "savetowallet")
            put("origins", buildJsonArray { add(kotlinx.serialization.json.JsonPrimitive("https://pixelair.example")) })
            put("payload", buildJsonObject {
                put("flightObjects", buildJsonArray {
                    add(buildJsonObject {
                        put("id", objectId)
                        put("classId", classId)
                        put("state", "ACTIVE")
                        put("passengerName", boardingPass.passengerName)
                        put("reservationInfo", buildJsonObject {
                            put("confirmationCode", boardingPass.pnrLocator)
                            put("eticketNumber", boardingPass.eTicketNumber)
                        })
                        put("boardingAndSeatingInfo", buildJsonObject {
                            put("boardingGroup", boardingPass.boardingGroup)
                            put("seatNumber", boardingPass.seatNumber)
                            put("seatClass", boardingPass.cabin.name)
                            put("sequenceNumber", boardingPass.sequenceNumber)
                        })
                        put("barcode", buildJsonObject {
                            put("type", "AZTEC")
                            put("value", boardingPass.bcbpPayload)
                            put("alternateText", "${boardingPass.pnrLocator} / ${boardingPass.seatNumber}")
                        })
                    })
                })
            })
        }

        val headerB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString("""{"alg":"RS256","typ":"JWT"}""".toByteArray())
        val payloadPretty = prettyJson.encodeToString(claims)
        val payloadB64 = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(claims.toString().toByteArray())
        val unsignedPreview = "$headerB64.$payloadB64.DEMO_RS256_SIGNATURE_FROM_BFF_HSM"

        return GoogleWalletPassResponse(
            orderId = boardingPass.orderId,
            passObjectId = objectId,
            issuerId = issuerId,
            saveJwtPayloadPreview = unsignedPreview,
            jsonPayloadPretty = payloadPretty,
            saveUrl = "https://pay.google.com/gp/v/save/$unsignedPreview"
        )
    }
}
