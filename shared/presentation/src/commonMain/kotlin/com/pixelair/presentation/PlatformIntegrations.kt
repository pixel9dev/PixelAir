package com.pixelair.presentation

import com.pixelair.contract.GoogleWalletPassResponse

data class WalletLaunchOutcome(
    val launchedNativeSdk: Boolean,
    val messageEn: String,
    val messageAr: String
)

interface PlatformIntegrationBridge {
    fun saveToGoogleWallet(pass: GoogleWalletPassResponse): WalletLaunchOutcome
    fun requestGooglePayToken(): String?
}

object DefaultPlatformBridge : PlatformIntegrationBridge {
    override fun saveToGoogleWallet(pass: GoogleWalletPassResponse): WalletLaunchOutcome {
        return WalletLaunchOutcome(
            launchedNativeSdk = false,
            messageEn = "Google Wallet FlightObject JWT prepared (${pass.passObjectId}). Inspect payload below or run on Android device with Google Play Services.",
            messageAr = "تم تجهيز رمز محفظة Google Wallet بنجاح (${pass.passObjectId}). يمكنك معاينة الحمولة أدناه."
        )
    }

    override fun requestGooglePayToken(): String? = "GPAY_BIOMETRIC_OK"
}
