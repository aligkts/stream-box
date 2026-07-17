package com.alicious.streambox.crash

import com.google.firebase.FirebaseApp
import com.google.firebase.crashlytics.FirebaseCrashlytics

actual fun createPlatformCrashReporter(): CrashReporter {
    val ready = runCatching { FirebaseApp.getInstance() }.isSuccess
    if (!ready) return NoOpCrashReporter
    val crashlytics = FirebaseCrashlytics.getInstance()
    return object : CrashReporter {
        override fun record(throwable: Throwable, message: String?) {
            if (message != null) crashlytics.log(message)
            crashlytics.recordException(throwable)
        }

        override fun log(message: String) {
            crashlytics.log(message)
        }
    }
}
