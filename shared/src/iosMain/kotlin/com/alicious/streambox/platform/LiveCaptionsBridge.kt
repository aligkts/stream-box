package com.alicious.streambox.platform

import com.alicious.streambox.billing.BillingRepository
import com.alicious.streambox.billing.canUsePremium
import com.alicious.streambox.carplay.CarPlayBridge
import com.alicious.streambox.player.LiveCaptionStatus
import org.koin.mp.KoinPlatform

/** Main-thread Swift adapter; no audio, transcript or raw framework error is logged. */
object LiveCaptionsBridge {
    val premiumAllowed: Boolean get() = KoinPlatform.getKoin().get<BillingRepository>().canUsePremium()
    fun report(token: String, status: LiveCaptionStatus, text: String?) =
        CarPlayBridge.session.reportLiveCaptions(token, status, text)
    fun setCarVideoAllowed(allowed: Boolean) { CarPlayBridge.session.carVideoAllowedForCaptions = allowed }
    fun interrupt() = CarPlayBridge.session.stopLiveCaptions()
}
