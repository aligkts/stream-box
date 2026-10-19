package com.alicious.streambox.fakes

import io.ktor.client.engine.mock.MockEngine
import io.ktor.client.engine.mock.MockEngineConfig
import io.ktor.client.engine.mock.MockRequestHandler
import kotlinx.coroutines.CoroutineDispatcher

/** A MockEngine that runs on [dispatcher] (the test's), so virtual time and advanceUntilIdle cover its calls. */
fun mockEngineOn(dispatcher: CoroutineDispatcher, handler: MockRequestHandler): MockEngine =
    MockEngine(
        MockEngineConfig().apply {
            this.dispatcher = dispatcher
            addHandler(handler)
        },
    )
