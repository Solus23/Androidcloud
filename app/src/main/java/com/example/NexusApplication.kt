package com.example

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import com.example.apk.ApkManager
import com.example.core.DeviceTelemetryProvider
import com.example.core.KeystoreSecureStore
import com.example.data.local.NexusDatabase
import com.example.data.local.PreferencesRepository
import com.example.data.repository.NexusRepository
import com.example.engine.TestExecutionEngine

class NexusApplication : Application() {

    lateinit var secureStore: KeystoreSecureStore
        private set
    lateinit var database: NexusDatabase
        private set
    lateinit var preferences: PreferencesRepository
        private set
    lateinit var telemetryProvider: DeviceTelemetryProvider
        private set
    lateinit var apkManager: ApkManager
        private set
    lateinit var repository: NexusRepository
        private set
    lateinit var executionEngine: TestExecutionEngine
        private set
    val cloudRepository: com.example.data.cloud.NexusCloudRepository by lazy {
        com.example.data.cloud.NexusCloudRepository(this)
    }

    override fun onCreate() {
        super.onCreate()
        createNotificationChannels()
        secureStore = KeystoreSecureStore(this)
        database = NexusDatabase.getInstance(this)
        preferences = PreferencesRepository(this)
        telemetryProvider = DeviceTelemetryProvider(this)
        apkManager = ApkManager(this)
        repository = NexusRepository(
            dao = database.nexusDao(),
            prefs = preferences,
            secureStore = secureStore,
            telemetryProvider = telemetryProvider
        )
        executionEngine = TestExecutionEngine(
            repository = repository,
            apkManager = apkManager
        )
    }

    private fun createNotificationChannels() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val sessionChannel = NotificationChannel(
                CHANNEL_SESSIONS,
                getString(R.string.notif_channel_session_name),
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = getString(R.string.notif_channel_session_desc)
            }
            nm.createNotificationChannel(sessionChannel)
        }
    }

    companion object {
        const val CHANNEL_SESSIONS = "nexus_sessions"
    }
}
