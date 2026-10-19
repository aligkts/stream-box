package com.alicious.streambox

import android.app.Application
import com.alicious.streambox.data.local.DatabaseDriverFactory
import com.alicious.streambox.di.initKoin
import com.alicious.streambox.platform.AndroidAppContext
import com.alicious.streambox.platform.KeystoreSecretStore
import com.alicious.streambox.player.StreamPlayerFactory
import com.google.firebase.FirebaseApp

class StreamBoxApp : Application() {
    override fun onCreate() {
        super.onCreate()
        AndroidAppContext.application = applicationContext
        // No-ops until androidApp/google-services.json is present.
        runCatching { FirebaseApp.initializeApp(this) }
        initKoin(
            driverFactory = DatabaseDriverFactory(this),
            playerFactory = StreamPlayerFactory(this),
            secretStore = KeystoreSecretStore(this),
        )
    }
}
