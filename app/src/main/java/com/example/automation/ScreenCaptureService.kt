package com.example.automation

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.io.FileOutputStream

data class ScreenshotCaptureResult(
    val filePath: String,
    val width: Int,
    val height: Int,
    val isBlankOrSolid: Boolean,
    val meanLuminance: Int,
    val warning: String?
)

/**
 * Android 15 compliant MediaProjection foreground service (`foregroundServiceType="mediaProjection"`).
 * Shows a persistent status notification with an Emergency Stop action and stops immediately when
 * consent is revoked or the session ends.
 */
class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START_CAPTURE -> {
                val resultCode = intent.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
                val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(EXTRA_RESULT_DATA)
                }
                if (resultCode == Activity.RESULT_OK && data != null) {
                    startCaptureForeground()
                    initProjection(resultCode, data)
                } else {
                    stopSelf()
                }
            }
            ACTION_STOP_CAPTURE -> {
                teardown()
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private fun startCaptureForeground() {
        createNotificationChannel()
        val openAppIntent = Intent(this, MainActivity::class.java)
        val openPi = PendingIntent.getActivity(
            this,
            10,
            openAppIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, EmergencyStopReceiver::class.java).apply {
            action = EmergencyStopReceiver.ACTION_EMERGENCY_STOP
        }
        val stopPi = PendingIntent.getBroadcast(
            this,
            11,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification: Notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("NEXUS Screen Capture Active")
            .setContentText("Capturing screenshots for approved test session")
            .setOngoing(true)
            .setContentIntent(openPi)
            .addAction(0, getString(R.string.action_emergency_stop), stopPi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun initProjection(resultCode: Int, data: Intent) {
        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as? MediaProjectionManager ?: return
        val proj = mgr.getMediaProjection(resultCode, data) ?: return
        proj.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                teardown()
                stopSelf()
            }
        }, mainHandler)

        val dm = resources.displayMetrics
        val width = dm.widthPixels.coerceAtMost(1080)
        val height = dm.heightPixels.coerceAtMost(2408)
        val density = dm.densityDpi

        val reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 2)
        val display = proj.createVirtualDisplay(
            "NexusDeviceLabCapture",
            width,
            height,
            density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader.surface,
            null,
            mainHandler
        )

        mediaProjection = proj
        imageReader = reader
        virtualDisplay = display
        instance = this
        _isCapturingFlow.value = true
    }

    fun captureCheckpoint(sessionId: String, stepId: String): ScreenshotCaptureResult? {
        val reader = imageReader ?: return null
        val image = runCatching { reader.acquireLatestImage() }.getOrNull() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * image.width
            val bitmap = Bitmap.createBitmap(
                image.width + rowPadding / pixelStride,
                image.height,
                Bitmap.Config.ARGB_8888
            )
            bitmap.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(bitmap, 0, 0, image.width, image.height)
            if (cropped != bitmap) bitmap.recycle()

            val (isBlank, meanLum) = analyzeBitmapHeuristics(cropped)
            val dir = File(filesDir, "screenshots/$sessionId").apply { mkdirs() }
            val outFile = File(dir, "${stepId}_${System.currentTimeMillis()}.png")
            FileOutputStream(outFile).use { fos ->
                cropped.compress(Bitmap.CompressFormat.PNG, 85, fos)
            }
            val w = cropped.width
            val h = cropped.height
            cropped.recycle()

            val warning = when {
                isBlank && meanLum < 12 -> "Frame appears black (possible FLAG_SECURE screen or render failure)"
                isBlank -> "Frame appears nearly uniform/blank (luminance=$meanLum)"
                else -> null
            }

            ScreenshotCaptureResult(
                filePath = outFile.absolutePath,
                width = w,
                height = h,
                isBlankOrSolid = isBlank,
                meanLuminance = meanLum,
                warning = warning
            )
        } finally {
            image.close()
        }
    }

    private fun analyzeBitmapHeuristics(bitmap: Bitmap): Pair<Boolean, Int> {
        val stepX = (bitmap.width / 16).coerceAtLeast(1)
        val stepY = (bitmap.height / 24).coerceAtLeast(1)
        val samples = mutableListOf<Int>()
        var y = stepY / 2
        while (y < bitmap.height) {
            var x = stepX / 2
            while (x < bitmap.width) {
                val p = bitmap.getPixel(x, y)
                val lum = (Color.red(p) * 299 + Color.green(p) * 587 + Color.blue(p) * 114) / 1000
                samples.add(lum)
                x += stepX
            }
            y += stepY
        }
        if (samples.isEmpty()) return false to 0
        val mean = samples.average()
        val variance = samples.map { (it - mean) * (it - mean) }.average()
        return (variance < 12.0) to mean.toInt()
    }

    private fun teardown() {
        _isCapturingFlow.value = false
        instance = null
        runCatching { virtualDisplay?.release() }
        virtualDisplay = null
        runCatching { imageReader?.close() }
        imageReader = null
        runCatching { mediaProjection?.stop() }
        mediaProjection = null
    }

    override fun onDestroy() {
        teardown()
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            val channel = NotificationChannel(
                CHANNEL_ID,
                getString(R.string.notif_channel_capture_name),
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = getString(R.string.notif_channel_capture_desc)
            }
            nm.createNotificationChannel(channel)
        }
    }

    companion object {
        const val ACTION_START_CAPTURE = "com.example.action.START_CAPTURE"
        const val ACTION_STOP_CAPTURE = "com.example.action.STOP_CAPTURE"
        const val EXTRA_RESULT_CODE = "extra_result_code"
        const val EXTRA_RESULT_DATA = "extra_result_data"
        private const val CHANNEL_ID = "nexus_media_projection"
        private const val NOTIFICATION_ID = 4401

        @Volatile
        var instance: ScreenCaptureService? = null
            private set

        private val _isCapturingFlow = MutableStateFlow(false)
        val isCapturingFlow: StateFlow<Boolean> = _isCapturingFlow.asStateFlow()
    }
}
