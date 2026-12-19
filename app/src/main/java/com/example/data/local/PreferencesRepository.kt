package com.example.data.local

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.core.AutonomyPolicy
import com.example.core.PairingState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.nexusDataStore: DataStore<Preferences> by preferencesDataStore(name = "nexus_settings")

data class NexusSettings(
    val backendBaseUrl: String = "",
    val deviceDisplayName: String = "",
    val pairingState: PairingState = PairingState.UNPAIRED,
    val lastSyncTimestamp: Long = 0L,
    val darkTheme: Boolean = false,
    val policy: AutonomyPolicy = AutonomyPolicy()
)

class PreferencesRepository(private val context: Context) {

    val settings: Flow<NexusSettings> = context.nexusDataStore.data.map { prefs ->
        val pairingRaw = prefs[KEY_PAIRING_STATE] ?: PairingState.UNPAIRED.name
        val pairingState = runCatching { PairingState.valueOf(pairingRaw) }.getOrDefault(PairingState.UNPAIRED)
        NexusSettings(
            backendBaseUrl = prefs[KEY_BACKEND_URL].orEmpty(),
            deviceDisplayName = prefs[KEY_DEVICE_LABEL].orEmpty(),
            pairingState = pairingState,
            lastSyncTimestamp = prefs[KEY_LAST_SYNC] ?: 0L,
            darkTheme = prefs[KEY_DARK_THEME] ?: false,
            policy = AutonomyPolicy(
                maxSessionDurationSec = prefs[KEY_MAX_DURATION] ?: 300,
                maxActionCount = prefs[KEY_MAX_ACTIONS] ?: 40,
                maxApkSizeMb = prefs[KEY_MAX_APK_MB] ?: 150,
                allowAccessibilityInput = prefs[KEY_ALLOW_A11Y_INPUT] ?: true,
                allowScreenCapture = prefs[KEY_ALLOW_CAPTURE] ?: true,
                requireInstallConfirmation = true, // Always enforced by Android
                autoCleanupAfterSession = prefs[KEY_AUTO_CLEANUP] ?: false
            )
        )
    }

    suspend fun setBackendUrl(url: String) {
        context.nexusDataStore.edit { it[KEY_BACKEND_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setDeviceDisplayName(name: String) {
        context.nexusDataStore.edit { it[KEY_DEVICE_LABEL] = name.trim() }
    }

    suspend fun setPairingState(state: PairingState) {
        context.nexusDataStore.edit { it[KEY_PAIRING_STATE] = state.name }
    }

    suspend fun setLastSync(timestamp: Long) {
        context.nexusDataStore.edit { it[KEY_LAST_SYNC] = timestamp }
    }

    suspend fun setDarkTheme(enabled: Boolean) {
        context.nexusDataStore.edit { it[KEY_DARK_THEME] = enabled }
    }

    suspend fun savePolicy(policy: AutonomyPolicy) {
        context.nexusDataStore.edit {
            it[KEY_MAX_DURATION] = policy.maxSessionDurationSec.coerceIn(30, 1800)
            it[KEY_MAX_ACTIONS] = policy.maxActionCount.coerceIn(5, 200)
            it[KEY_MAX_APK_MB] = policy.maxApkSizeMb.coerceIn(10, 500)
            it[KEY_ALLOW_A11Y_INPUT] = policy.allowAccessibilityInput
            it[KEY_ALLOW_CAPTURE] = policy.allowScreenCapture
            it[KEY_AUTO_CLEANUP] = policy.autoCleanupAfterSession
        }
    }

    companion object {
        private val KEY_BACKEND_URL = stringPreferencesKey("backend_base_url")
        private val KEY_DEVICE_LABEL = stringPreferencesKey("device_display_name")
        private val KEY_PAIRING_STATE = stringPreferencesKey("pairing_state")
        private val KEY_LAST_SYNC = longPreferencesKey("last_sync_ts")
        private val KEY_DARK_THEME = booleanPreferencesKey("dark_theme")
        private val KEY_MAX_DURATION = intPreferencesKey("policy_max_duration")
        private val KEY_MAX_ACTIONS = intPreferencesKey("policy_max_actions")
        private val KEY_MAX_APK_MB = intPreferencesKey("policy_max_apk_mb")
        private val KEY_ALLOW_A11Y_INPUT = booleanPreferencesKey("policy_allow_a11y_input")
        private val KEY_ALLOW_CAPTURE = booleanPreferencesKey("policy_allow_capture")
        private val KEY_AUTO_CLEANUP = booleanPreferencesKey("policy_auto_cleanup")
    }
}
