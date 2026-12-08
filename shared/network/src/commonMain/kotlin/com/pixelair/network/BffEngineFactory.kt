package com.pixelair.network

import io.ktor.client.engine.HttpClientEngine
import kotlinx.coroutines.CoroutineDispatcher

expect fun createPinnedBffEngine(): HttpClientEngine

expect fun defaultBffBaseUrl(): String

expect val ioDispatcher: CoroutineDispatcher
