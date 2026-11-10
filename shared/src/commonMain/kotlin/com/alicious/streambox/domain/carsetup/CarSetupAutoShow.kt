package com.alicious.streambox.domain.carsetup

import com.alicious.streambox.platform.CarSetupPlatform
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged

/** True while the main screen should open the car setup screen by itself; false until the flags are loaded. */
fun carSetupAutoShow(
    platform: CarSetupPlatform,
    store: CarSetupStore,
    onboardingCompleted: Flow<Boolean>,
    playbackIdle: Flow<Boolean>,
): Flow<Boolean> = combine(onboardingCompleted, store.shown, playbackIdle) { onboarded, shown, idle ->
    shown != null && CarSetupPolicy.shouldAutoShow(
        supported = platform.isSupported,
        onboardingCompleted = onboarded,
        alreadyShown = shown,
        playbackIdle = idle,
    )
}.distinctUntilChanged()
