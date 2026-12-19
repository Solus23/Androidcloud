package com.example.apk

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class InstallCallbackEvent(
    val apkId: String,
    val packageName: String,
    val success: Boolean,
    val statusCode: Int,
    val message: String,
    val timestamp: Long = System.currentTimeMillis()
)

class PackageInstallStatusReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val apkId = intent.getStringExtra(EXTRA_APK_ID).orEmpty()
        val packageName = intent.getStringExtra(EXTRA_PACKAGE_NAME).orEmpty()
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE).orEmpty()

        when (status) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val confirmIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_INTENT)
                }
                if (confirmIntent != null) {
                    confirmIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    runCatching { context.startActivity(confirmIntent) }
                }
            }
            PackageInstaller.STATUS_SUCCESS -> {
                _lastEvent.value = InstallCallbackEvent(
                    apkId = apkId,
                    packageName = packageName,
                    success = true,
                    statusCode = status,
                    message = "Installed $packageName successfully"
                )
            }
            else -> {
                val humanMsg = message.ifBlank {
                    when (status) {
                        PackageInstaller.STATUS_FAILURE_ABORTED -> "Installation cancelled by user"
                        PackageInstaller.STATUS_FAILURE_CONFLICT -> "Package conflict (signature or version mismatch)"
                        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> "APK incompatible with this device"
                        PackageInstaller.STATUS_FAILURE_INVALID -> "Invalid APK archive"
                        PackageInstaller.STATUS_FAILURE_STORAGE -> "Insufficient storage space"
                        else -> "Installation failed (code $status)"
                    }
                }
                _lastEvent.value = InstallCallbackEvent(
                    apkId = apkId,
                    packageName = packageName,
                    success = false,
                    statusCode = status,
                    message = humanMsg
                )
            }
        }
    }

    companion object {
        const val EXTRA_APK_ID = "extra_apk_id"
        const val EXTRA_PACKAGE_NAME = "extra_package_name"

        private val _lastEvent = MutableStateFlow<InstallCallbackEvent?>(null)
        val lastEvent: StateFlow<InstallCallbackEvent?> = _lastEvent.asStateFlow()

        fun clearLastEvent() {
            _lastEvent.value = null
        }
    }
}
