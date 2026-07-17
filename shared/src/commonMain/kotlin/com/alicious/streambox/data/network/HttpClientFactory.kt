package com.alicious.streambox.data.network

import io.ktor.client.HttpClient

expect fun createHttpClient(): HttpClient
