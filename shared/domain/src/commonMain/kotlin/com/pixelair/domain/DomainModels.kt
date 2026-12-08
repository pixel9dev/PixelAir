package com.pixelair.domain

import com.pixelair.contract.BffErrorDto

enum class AppLanguage(val code: String, val displayName: String, val isRtl: Boolean) {
    EN("en", "English", false),
    AR("ar", "العربية", true)
}

enum class TransportMode {
    AUTO_LIVE_WITH_FALLBACK,
    LIVE_BFF_HTTP,
    EMBEDDED_LOOPBACK
}

enum class DataProvenance {
    LIVE_BFF_HTTP,
    EMBEDDED_LOOPBACK,
    OFFLINE_SQLDELIGHT_CACHE
}

data class TransportSnapshot(
    val mode: TransportMode = TransportMode.AUTO_LIVE_WITH_FALLBACK,
    val lastProvenance: DataProvenance = DataProvenance.EMBEDDED_LOOPBACK,
    val baseUrl: String = ""
)

sealed class AirlineResult<out T> {
    data class Success<T>(
        val data: T,
        val provenance: DataProvenance
    ) : AirlineResult<T>()

    data class Failure(
        val error: BffErrorDto
    ) : AirlineResult<Nothing>()
}
