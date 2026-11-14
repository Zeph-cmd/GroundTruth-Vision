package com.groundtruth.vision.capture

import android.content.Context
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.SurfaceOrientedMeteringPointFactory
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.video.FileOutputOptions
import androidx.camera.video.Quality
import androidx.camera.video.QualitySelector
import androidx.camera.video.Recorder
import androidx.camera.video.VideoCapture
import androidx.camera.video.VideoRecordEvent
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.abs

@Singleton
class CameraManager @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "CameraManager"
        private const val CAPTURE_INTERVAL_MS = 4_000L
        private const val VIDEO_BURST_DURATION_MS = 1_000L
    }

    private var videoCapture: VideoCapture<Recorder>? = null
    private var cameraProvider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var autoCaptureJob: Job? = null

    /**
     * Initializes CameraX and binds the VideoCapture use case.
     */
    suspend fun initialize(lifecycleOwner: LifecycleOwner) {
        val provider = suspendCancellableCoroutine { cont ->
            val future = ProcessCameraProvider.getInstance(context)
            future.addListener({
                try {
                    cont.resume(future.get())
                } catch (e: Exception) {
                    cont.resumeWithException(e)
                }
            }, ContextCompat.getMainExecutor(context))
        }

        cameraProvider = provider

        val recorder = Recorder.Builder()
            .setQualitySelector(QualitySelector.from(Quality.HIGHEST))
            .build()
        videoCapture = VideoCapture.withOutput(recorder)

        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA

        provider.unbindAll()
        camera = provider.bindToLifecycle(
            lifecycleOwner,
            cameraSelector,
            videoCapture
        )

        Log.d(TAG, "CameraX Hybrid Mode initialized (Highest Video Quality)")
    }

    /**
     * Starts auto-capture loop every X seconds.
     */
    fun startAutoCapture(
        scope: CoroutineScope,
        onCaptureComplete: suspend (ByteArray, File) -> Unit
    ) {
        stopAutoCapture()
        autoCaptureJob = scope.launch(Dispatchers.Main) {
            Log.d(TAG, "Auto-capture started (interval: ${CAPTURE_INTERVAL_MS}ms)")
            while (isActive) {
                try {
                    val result = captureWithVideo()
                    if (result != null) {
                        onCaptureComplete(result.first, result.second)
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Capture failed", e)
                }
                delay(CAPTURE_INTERVAL_MS)
            }
        }
    }

    fun stopAutoCapture() {
        autoCaptureJob?.cancel()
        autoCaptureJob = null
        Log.d(TAG, "Auto-capture stopped")
    }

    suspend fun captureSinglePhoto(): Pair<ByteArray, File>? {
        return captureWithVideo()
    }

    fun release() {
        stopAutoCapture()
        cameraProvider?.unbindAll()
        cameraProvider = null
        camera = null
        videoCapture = null
        Log.d(TAG, "CameraManager released")
    }

    private suspend fun captureWithVideo(): Pair<ByteArray, File>? {
        val capture = videoCapture ?: return null
        
        // 1. Trigger autofocus
        triggerAutofocus()

        // 2. Record a 1-second "Burst" video
        val tempVideoFile = File(context.cacheDir, "temp_burst_${System.currentTimeMillis()}.mp4")
        recordBurst(tempVideoFile) ?: return null
        
        // 3. Extract and score frames - MOVE TO IO THREAD
        val bestFrameBytes = withContext(Dispatchers.IO) {
            extractBestFrame(tempVideoFile)
        } ?: return null
        
        // Return best frame and the original video file (CaptureService will move it)
        return Pair(bestFrameBytes, tempVideoFile)
    }

    private suspend fun recordBurst(outputFile: File): Unit? {
        val capture = videoCapture ?: return null
        
        return suspendCancellableCoroutine { cont ->
            val recording = capture.output
                .prepareRecording(context, FileOutputOptions.Builder(outputFile).build())
                .start(ContextCompat.getMainExecutor(context)) { event ->
                    if (event is VideoRecordEvent.Finalize) {
                        if (event.hasError()) {
                            Log.e(TAG, "Video recording error: ${event.error}")
                            cont.resume(null)
                        } else {
                            cont.resume(Unit)
                        }
                    }
                }

            // Stop recording after the burst duration
            CoroutineScope(Dispatchers.Main).launch {
                delay(VIDEO_BURST_DURATION_MS)
                recording.stop()
            }
        }
    }

    private fun extractBestFrame(videoFile: File): ByteArray? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(videoFile.absolutePath)
            
            val timestamps = listOf(0L, 250_000L, 500_000L, 750_000L, 1_000_000L)
            var bestBitmap: Bitmap? = null
            var highestScore = -1f

            for (ts in timestamps) {
                val bitmap = retriever.getFrameAtTime(ts, MediaMetadataRetriever.OPTION_CLOSEST)
                if (bitmap != null) {
                    val score = calculateSharpnessScore(bitmap)
                    if (score > highestScore) {
                        highestScore = score
                        bestBitmap = bitmap
                    }
                }
            }

            bestBitmap?.let {
                val stream = ByteArrayOutputStream()
                it.compress(Bitmap.CompressFormat.JPEG, 100, stream)
                stream.toByteArray()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to extract frames", e)
            null
        } finally {
            retriever.release()
        }
    }

    private fun calculateSharpnessScore(bitmap: Bitmap): Float {
        val width = bitmap.width
        val height = bitmap.height
        var totalDiff = 0L
        var count = 0
        
        for (y in 10 until height - 10 step 10) {
            for (x in 10 until width - 10 step 10) {
                val pixel = bitmap.getPixel(x, y)
                val right = bitmap.getPixel(x + 1, y)
                val down = bitmap.getPixel(x, y + 1)
                
                val pL = (pixel and 0xff) 
                val rL = (right and 0xff)
                val dL = (down and 0xff)
                
                totalDiff += abs(pL - rL) + abs(pL - dL)
                count++
            }
        }
        return if (count > 0) totalDiff.toFloat() / count else 0f
    }

    private suspend fun triggerAutofocus(): Boolean {
        val cameraControl = camera?.cameraControl ?: return false
        val factory = SurfaceOrientedMeteringPointFactory(1f, 1f)
        val centerPoint = factory.createPoint(0.5f, 0.5f)
        
        val action = FocusMeteringAction.Builder(centerPoint)
            .disableAutoCancel() 
            .build()

        return suspendCancellableCoroutine { cont ->
            val future = cameraControl.startFocusAndMetering(action)
            future.addListener({
                try {
                    val result = future.get()
                    cont.resume(result.isFocusSuccessful)
                } catch (e: Exception) {
                    cont.resume(false)
                }
            }, ContextCompat.getMainExecutor(context))
        }
    }
}
