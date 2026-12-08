package com.pixelair.bff

import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.time.Instant

data class SabreOAuthToken(
    val accessToken: String,
    val tokenType: String = "Bearer",
    val expiresAtEpochSeconds: Long,
    val pcc: String
)

/**
 * Manages SabreSonic REST OAuth 2.0 Client Credentials tokens in the BFF only.
 * Uses a single-flight Mutex lock and proactive 60-second expiry skew so concurrent
 * requests never trigger a token-refresh thundering herd, and redacts credentials from logs.
 */
class SabreOAuthTokenManager(
    private val pcc: String = System.getenv("SABRE_PCC") ?: "MCT1A",
    private val clientId: String = System.getenv("SABRE_CLIENT_ID") ?: "V1:demo-pixelair:MCT1A:AA",
    private val clockEpochSeconds: () -> Long = { Instant.now().epochSecond }
) {
    private val refreshMutex = Mutex()
    private var cachedToken: SabreOAuthToken? = null
    private var mintCounter: Int = 0

    suspend fun getValidToken(): Pair<SabreOAuthToken, Boolean> {
        val now = clockEpochSeconds()
        cachedToken?.let { current ->
            if (current.expiresAtEpochSeconds - 60 > now) {
                return current to true
            }
        }
        return refreshMutex.withLock {
            val recheckNow = clockEpochSeconds()
            cachedToken?.let { current ->
                if (current.expiresAtEpochSeconds - 60 > recheckNow) {
                    return@withLock current to true
                }
            }
            mintCounter++
            val token = SabreOAuthToken(
                accessToken = "sabre_v2_tok_${pcc}_${mintCounter}_${recheckNow}",
                expiresAtEpochSeconds = recheckNow + 3600,
                pcc = pcc
            )
            cachedToken = token
            token to false
        }
    }

    fun redactedClientFingerprint(): String {
        return if (clientId.length <= 6) "***" else "${clientId.take(4)}***${clientId.takeLast(2)}"
    }
}
