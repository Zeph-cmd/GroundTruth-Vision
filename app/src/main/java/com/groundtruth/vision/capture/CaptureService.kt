package com.groundtruth.vision.capture

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Binder
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import com.groundtruth.vision.MainActivity
import com.groundtruth.vision.data.CaptureRepository
import com.groundtruth.vision.source.CaptureContext
import com.groundtruth.vision.source.CaptureSourceManager
import com.groundtruth.vision.source.SourceType
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class CaptureService : LifecycleService() {

    companion object {
        private const val TAG = "CaptureService"
        private const val NOTIFICATION_ID = 1001
        private const val CHANNEL_ID = "groundtruth_capture"

        const val ACTION_START = "com.groundtruth.vision.action.START_CAPTURE"
        const val ACTION_STOP = "com.groundtruth.vision.action.STOP_CAPTURE"
        const val EXTRA_TRIP_ID = "trip_id"
        const val EXTRA_SOURCE_TYPE = "source_type"

        fun startIntent(context: Context, tripId: Long, sourceType: SourceType = SourceType.ANDROID_CAMERA): Intent {
            return Intent(context, CaptureService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_TRIP_ID, tripId)
                putExtra(EXTRA_SOURCE_TYPE, sourceType.name)
            }
        }

        fun stopIntent(context: Context): Intent {
            return Intent(context, CaptureService::class.java).apply {
                action = ACTION_STOP
            }
        }
    }

    @Inject lateinit var sourceManager: CaptureSourceManager
    @Inject lateinit var repository: CaptureRepository

    private val _captureCount = MutableStateFlow(0)
    val captureCount: StateFlow<Int> = _captureCount.asStateFlow()

    private val _isRunning = MutableStateFlow(false)
    val isRunning: StateFlow<Boolean> = _isRunning.asStateFlow()

    private var currentTripId: Long = -1
    private var currentSourceType: SourceType = SourceType.ANDROID_CAMERA
    private var wakeLock: PowerManager.WakeLock? = null

    private val binder = LocalBinder()

    inner class LocalBinder : Binder() {
        fun getService(): CaptureService = this@CaptureService
    }

    override fun onBind(intent: Intent): IBinder {
        super.onBind(intent)
        return binder
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)

        when (intent?.action) {
            ACTION_START -> {
                currentTripId = intent.getLongExtra(EXTRA_TRIP_ID, -1)
                val sourceTypeName = intent.getStringExtra(EXTRA_SOURCE_TYPE) ?: SourceType.ANDROID_CAMERA.name
                currentSourceType = try {
                    SourceType.valueOf(sourceTypeName)
                } catch (e: Exception) {
                    SourceType.ANDROID_CAMERA
                }
                if (currentTripId != -1L) {
                    startCapture()
                }
            }
            ACTION_STOP -> {
                stopCapture()
            }
        }

        return START_STICKY
    }

    private fun startCapture() {
        acquireWakeLock()
        createNotificationChannel()
        val notification = buildNotification("Capturing road images from ${currentSourceType.displayName}...")

        startForeground(
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_CAMERA or ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
        )

        _isRunning.value = true
        _captureCount.value = 0

        // Start capture via the source manager
        val captureContext = CaptureContext(
            coroutineScope = lifecycleScope,
            lifecycleOwner = this
        )
        sourceManager.startCapture(currentSourceType, currentTripId, captureContext)

        // Observe capture count and distance for notifications
        lifecycleScope.launch {
            sourceManager.captureCount.collect { count ->
                _captureCount.value = count
                
                // Auto-split logic: Start new trip after 60 photos
                if (count >= 60) {
                    Log.d(TAG, "Auto-splitting trip $currentTripId as it reached 60 photos")
                    
                    // 1. End current trip
                    repository.endTrip(currentTripId)
                    
                    // 2. Start new trip record
                    val dateFormat = java.text.SimpleDateFormat("yyyyMMdd_HHmmss", java.util.Locale.US)
                    val nextTripName = "Trip_${dateFormat.format(java.util.Date())}_Auto"
                    val nextTripId = repository.startTrip(nextTripName, currentSourceType.name)
                    
                    // 3. Update service state
                    currentTripId = nextTripId
                    
                    // 4. Restart source with new ID
                    val captureContext = CaptureContext(
                        coroutineScope = lifecycleScope,
                        lifecycleOwner = this@CaptureService
                    )
                    sourceManager.startCapture(currentSourceType, nextTripId, captureContext)
                    
                    // Reset service local count as well
                    _captureCount.value = 0
                }

                val distanceKm = sourceManager.totalDistanceMeters.value / 1000.0
                
                // Update trip distance in repository
                repository.updateTripDistance(currentTripId, distanceKm)

                // Update notification
                val notification = buildNotification(
                    "Captured $count photos | ${String.format("%.1f", distanceKm)} km"
                )
                val nm = getSystemService(NotificationManager::class.java)
                nm.notify(NOTIFICATION_ID, notification)

                Log.d(TAG, "Photo saved: #$count from ${currentSourceType.displayName}")
            }
        }

        Log.d(TAG, "Capture service started for trip $currentTripId from source ${currentSourceType.displayName}")
    }

    private fun stopCapture() {
        releaseWakeLock()
        sourceManager.stopCapture()
        _isRunning.value = false

        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
        Log.d(TAG, "Capture service stopped")
    }

    override fun onDestroy() {
        sourceManager.stopCapture()
        _isRunning.value = false
        super.onDestroy()
    }

    private fun createNotificationChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            "GroundTruth Capture",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Shows when GroundTruth Vision is actively capturing road images"
        }
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(channel)
    }

    private fun acquireWakeLock() {
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "GroundTruth:CaptureWakeLock").apply {
            acquire()
        }
        Log.d(TAG, "WakeLock acquired")
    }

    private fun releaseWakeLock() {
        wakeLock?.let {
            if (it.isHeld) {
                it.release()
            }
        }
        wakeLock = null
        Log.d(TAG, "WakeLock released")
    }

    private fun buildNotification(contentText: String): Notification {
        val pendingIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("GroundTruth Vision Active")
            .setContentText(contentText)
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setOngoing(true)
            .setContentIntent(pendingIntent)
            .build()
    }
}
