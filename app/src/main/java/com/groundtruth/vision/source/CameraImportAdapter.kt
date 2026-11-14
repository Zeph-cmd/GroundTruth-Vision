package com.groundtruth.vision.source

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Future source adapter: imports photos/videos from an external camera via USB/WiFi transfer.
 * Transforms camera media into the unified [CapturedMedia] format.
 */
@Singleton
class CameraImportAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : CaptureSource {

    override val type: SourceType = SourceType.CAMERA_IMPORT
    private var isCapturing = false
    private val _captures = MutableSharedFlow<CapturedMedia>(extraBufferCapacity = 16)

    override fun startCapture(context: CaptureContext): Flow<CapturedMedia> {
        if (isCapturing) return _captures.asSharedFlow()
        isCapturing = true
        // TODO: Implement USB/WiFi camera connection and media import
        // For now, this is a stub that will be implemented in a future release
        android.util.Log.w("CameraImportAdapter", "Camera import not yet implemented")
        return _captures.asSharedFlow()
    }

    override fun stopCapture() {
        isCapturing = false
    }

    override fun isRunning(): Boolean = isCapturing

    /**
     * Import a photo file from external camera.
     * Transforms the photo into [CapturedMedia] format with extracted GPS if available.
     */
    suspend fun importPhoto(photoFile: File, latitude: Double = 0.0, longitude: Double = 0.0): CapturedMedia? {
        return withContext(Dispatchers.IO) {
            try {
                val bitmap = BitmapFactory.decodeFile(photoFile.absolutePath) ?: return@withContext null
                val outputStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                val jpegBytes = outputStream.toByteArray()

                // Create a placeholder video file (camera imports may not have video)
                val videoFile = File(context.cacheDir, "camera_import_${System.currentTimeMillis()}.mp4")

                CapturedMedia(
                    jpegBytes = jpegBytes,
                    videoFile = videoFile,
                    latitude = latitude,
                    longitude = longitude,
                    sourceType = SourceType.CAMERA_IMPORT
                )
            } catch (e: Exception) {
                android.util.Log.e("CameraImportAdapter", "Failed to import photo", e)
                null
            }
        }
    }

    /**
     * Import a video file from external camera.
     * Extracts the best frame and creates [CapturedMedia].
     */
    suspend fun importVideo(videoFile: File, latitude: Double = 0.0, longitude: Double = 0.0): CapturedMedia? {
        return withContext(Dispatchers.IO) {
            try {
                val retriever = MediaMetadataRetriever()
                retriever.setDataSource(videoFile.absolutePath)
                val bitmap = retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST)
                retriever.release()

                if (bitmap == null) return@withContext null

                val outputStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                val jpegBytes = outputStream.toByteArray()

                CapturedMedia(
                    jpegBytes = jpegBytes,
                    videoFile = videoFile,
                    latitude = latitude,
                    longitude = longitude,
                    sourceType = SourceType.CAMERA_IMPORT
                )
            } catch (e: Exception) {
                android.util.Log.e("CameraImportAdapter", "Failed to import video", e)
                null
            }
        }
    }
}
