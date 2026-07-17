package com.alicious.streambox.crash

interface CrashReporter {
    fun record(throwable: Throwable, message: String? = null)
    fun log(message: String)

    companion object : CrashReporter {
        private var delegate: CrashReporter = NoOpCrashReporter

        fun install(reporter: CrashReporter) {
            delegate = reporter
        }

        override fun record(throwable: Throwable, message: String?) =
            delegate.record(throwable, message)

        override fun log(message: String) = delegate.log(message)
    }
}

object NoOpCrashReporter : CrashReporter {
    override fun record(throwable: Throwable, message: String?) {
        println("[StreamBox/Crash] ${message ?: throwable.message}")
        throwable.printStackTrace()
    }

    override fun log(message: String) {
        println("[StreamBox/Crash] $message")
    }
}

expect fun createPlatformCrashReporter(): CrashReporter
