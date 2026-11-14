package com.groundtruth.vision.source

import android.location.Location
import com.groundtruth.vision.capture.CameraManager
import com.groundtruth.vision.capture.LocationTracker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Primary capture source: Android device camera.
 * Wraps the existing [CameraManager] and [LocationTracker] to produce [CapturedMedia].
 */
@Singleton
class AndroidCameraSource @Inject constructor(
    private val cameraManager: CameraManager,
    private val locationTracker: LocationTracker
) : CaptureSource {

    override val type: SourceType = SourceType.ANDROID_CAMERA

    private val _captures = MutableSharedFlow<CapturedMedia>(extraBufferCapacity = 8)
    private var isCapturing = false

    override fun startCapture(context: CaptureContext): Flow<CapturedMedia> {
        if (isCapturing) return _captures.asSharedFlow()

        val lifecycleOwner = context.lifecycleOwner
            ?: throw IllegalStateException("AndroidCameraSource requires a LifecycleOwner")

        isCapturing = true
        locationTracker.startTracking()

        context.coroutineScope.launch(Dispatchers.Main) {
            try {
                cameraManager.initialize(lifecycleOwner)
                cameraManager.startAutoCapture(context.coroutineScope) { jpegBytes, videoFile ->
                    val location = locationTracker.currentLocation.value
                    val lat = location?.latitude ?: 0.0
                    val lng = location?.longitude ?: 0.0

                    val media = CapturedMedia(
                        jpegBytes = jpegBytes,
                        videoFile = videoFile,
                        latitude = lat,
                        longitude = lng,
                        sourceType = SourceType.ANDROID_CAMERA
                    )
                    _captures.tryEmit(media)
                }
            } catch (e: Exception) {
                android.util.Log.e("AndroidCameraSource", "Failed to start capture", e)
                isCapturing = false
            }
        }

        return _captures.asSharedFlow()
    }

    override fun stopCapture() {
        if (!isCapturing) return
        cameraManager.stopAutoCapture()
        cameraManager.release()
        locationTracker.stopTracking()
        isCapturing = false
    }

    override fun isRunning(): Boolean = isCapturing

    suspend fun captureSinglePhoto(lifecycleOwner: androidx.lifecycle.LifecycleOwner? = null): CapturedMedia? {
        val location = locationTracker.currentLocation.value
        val lat = location?.latitude ?: 0.0
        val lng = location?.longitude ?: 0.0
        
        // Ensure initialized if a LifecycleOwner is provided (when not running)
        if (!isCapturing && lifecycleOwner != null) {
            cameraManager.initialize(lifecycleOwner)
        }
        
        val result = cameraManager.captureSinglePhoto()
        
        // If we initialized it just for this, release it
        if (!isCapturing && lifecycleOwner != null) {
            // cameraManager.release() // Maybe don't release immediately to avoid flickering if taking multiple
        }

        return result?.let { (jpegBytes, videoFile) ->
            CapturedMedia(
                jpegBytes = jpegBytes,
                videoFile = videoFile,
                latitude = lat,
                longitude = lng,
                sourceType = SourceType.ANDROID_CAMERA
            )
        }
    }

    fun getCurrentLocation(): Location? = locationTracker.currentLocation.value
    fun getTotalDistanceMeters(): Double = locationTracker.totalDistanceMeters.value
}
