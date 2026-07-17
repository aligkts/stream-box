package com.alicious.streambox.crash

actual fun createPlatformCrashReporter(): CrashReporter = NoOpCrashReporter
