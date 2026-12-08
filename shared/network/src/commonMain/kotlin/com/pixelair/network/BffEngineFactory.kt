package com.pixelair.network

import io.ktor.client.engine.HttpClientEngine

expect fun createPinnedBffEngine(): HttpClientEngine

expect fun defaultBffBaseUrl(): String
