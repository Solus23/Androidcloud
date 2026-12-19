package com.example.automation

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class EmergencyStopReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == ACTION_EMERGENCY_STOP) {
            EmergencyStopController.triggerEmergencyStop("Stopped from notification")
            val stopIntent = Intent(context, ScreenCaptureService::class.java).apply {
                action = ScreenCaptureService.ACTION_STOP_CAPTURE
            }
            context.startService(stopIntent)
        }
    }

    companion object {
        const val ACTION_EMERGENCY_STOP = "com.example.action.EMERGENCY_STOP"
    }
}
