package com.roadvision.mvp.source

import android.location.Location
import com.roadvision.mvp.capture.CameraManager
import com.roadvision.mvp.capture.LocationTracker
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

    fun getCurrentLocation(): Location? = locationTracker.currentLocation.value
    fun getTotalDistanceMeters(): Double = locationTracker.totalDistanceMeters.value
}
