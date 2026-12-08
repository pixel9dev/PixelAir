package com.pixelair.network

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.okhttp.OkHttp
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import okhttp3.CertificatePinner
import java.util.concurrent.TimeUnit

/**
 * Android OkHttp engine enforcing TLS certificate pinning for production BFF domains
 * (with primary + backup SPKI pins) while keeping 10.0.2.2 local BFF dev accessible.
 */
actual fun createPinnedBffEngine(): HttpClientEngine {
    val pinner = CertificatePinner.Builder()
        .add("api.pixelair.example", "sha256/AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA=")
        .add("api.pixelair.example", "sha256/BBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBBB=")
        .build()

    return OkHttp.create {
        config {
            certificatePinner(pinner)
            connectTimeout(4, TimeUnit.SECONDS)
            readTimeout(10, TimeUnit.SECONDS)
            writeTimeout(10, TimeUnit.SECONDS)
        }
    }
}

actual fun defaultBffBaseUrl(): String = "http://10.0.2.2:8080"

actual val ioDispatcher: CoroutineDispatcher = Dispatchers.IO
