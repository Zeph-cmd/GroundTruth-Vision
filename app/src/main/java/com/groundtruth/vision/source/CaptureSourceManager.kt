package com.groundtruth.vision.source

import android.util.Log
import com.groundtruth.vision.data.CaptureRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Manages the active capture source and routes media into the unified .rvtrip package format.
 * The Explorer processes all sources identically once the package is created.
 */
@Singleton
class CaptureSourceManager @Inject constructor(
    private val androidCameraSource: AndroidCameraSource,
    private val cameraImportAdapter: CameraImportAdapter,
    private val droneImportAdapter: DroneImportAdapter,
    private val externalUploadAdapter: ExternalUploadAdapter,
    private val repository: CaptureRepository
) {
    companion object {
        private const val TAG = "CaptureSourceManager"
    }

    private var activeSource: CaptureSource? = null
    private var collectionJob: Job? = null

    private val _captureCount = MutableStateFlow(0)
    val captureCount: StateFlow<Int> = _captureCount.asStateFlow()

    private val _totalDistanceMeters = MutableStateFlow(0.0)
    val totalDistanceMeters: StateFlow<Double> = _totalDistanceMeters.asStateFlow()

    /**
     * Start capturing from the given source type.
     * All sources produce [CapturedMedia] that is stored identically in the .rvtrip package.
     */
    fun startCapture(
        sourceType: SourceType,
        tripId: Long,
        captureContext: CaptureContext
    ) {
        stopCapture()

        val source = resolveSource(sourceType)
        activeSource = source
        _captureCount.value = 0
        _totalDistanceMeters.value = 0.0

        val flow = source.startCapture(captureContext)
        collectionJob = captureContext.coroutineScope.launch {
            flow.collect { media ->
                try {
                    repository.savePhotoWithVideo(
                        tripId = tripId,
                        jpegBytes = media.jpegBytes,
                        videoFile = media.videoFile,
                        latitude = media.latitude,
                        longitude = media.longitude,
                        sourceType = media.sourceType.name
                    )
                    _captureCount.value++

                    // Update distance if source provides it (e.g. AndroidCameraSource)
                    if (source is AndroidCameraSource) {
                        _totalDistanceMeters.value = source.getTotalDistanceMeters()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to persist captured media", e)
                }
            }
        }

        Log.d(TAG, "Started capture from source: ${sourceType.displayName}")
    }

    fun stopCapture() {
        collectionJob?.cancel()
        collectionJob = null
        activeSource?.stopCapture()
        activeSource = null
    }

    fun activeSourceType(): SourceType? = activeSource?.type

    fun isRunning(): Boolean = activeSource?.isRunning() == true

    suspend fun captureManualPhoto(lifecycleOwner: androidx.lifecycle.LifecycleOwner? = null): CapturedMedia? {
        return androidCameraSource.captureSinglePhoto(lifecycleOwner)
    }

    /**
     * Returns the source adapter matching the given type.
     */
    private fun resolveSource(type: SourceType): CaptureSource = when (type) {
        SourceType.ANDROID_CAMERA -> androidCameraSource
        SourceType.CAMERA_IMPORT -> cameraImportAdapter
        SourceType.DRONE_IMPORT -> droneImportAdapter
        SourceType.EXTERNAL_UPLOAD -> externalUploadAdapter
    }
}
