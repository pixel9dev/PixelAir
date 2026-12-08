package com.pixelair.network

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin

actual fun createPinnedBffEngine(): HttpClientEngine = Darwin.create()

actual fun defaultBffBaseUrl(): String = "http://127.0.0.1:8080"
