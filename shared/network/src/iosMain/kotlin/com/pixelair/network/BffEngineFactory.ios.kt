package com.pixelair.network

import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers

actual fun createPinnedBffEngine(): HttpClientEngine = Darwin.create()

actual fun defaultBffBaseUrl(): String = "http://127.0.0.1:8080"

actual val ioDispatcher: CoroutineDispatcher = Dispatchers.Default
