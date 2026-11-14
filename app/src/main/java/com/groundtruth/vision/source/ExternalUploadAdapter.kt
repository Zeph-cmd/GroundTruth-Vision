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
 * Future source adapter: accepts media uploaded from external sources (web portal, API, third-party apps).
 * Transforms uploaded media into the unified [CapturedMedia] format.
 */
@Singleton
class ExternalUploadAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : CaptureSource {

    override val type: SourceType = SourceType.EXTERNAL_UPLOAD
    private var isCapturing = false
    private val _captures = MutableSharedFlow<CapturedMedia>(extraBufferCapacity = 16)

    override fun startCapture(context: CaptureContext): Flow<CapturedMedia> {
        if (isCapturing) return _captures.asSharedFlow()
        isCapturing = true
        // TODO: Implement external upload receiver (HTTP server, WebSocket, etc)
        android.util.Log.w("ExternalUploadAdapter", "External upload not yet implemented")
        return _captures.asSharedFlow()
    }

    override fun stopCapture() {
        isCapturing = false
    }

    override fun isRunning(): Boolean = isCapturing

    /**
     * Accept an uploaded photo file.
     * Transforms into [CapturedMedia] with provided GPS coordinates.
     */
    suspend fun acceptUpload(photoFile: File, latitude: Double = 0.0, longitude: Double = 0.0): CapturedMedia? {
        return withContext(Dispatchers.IO) {
            try {
                val bitmap = BitmapFactory.decodeFile(photoFile.absolutePath) ?: return@withContext null
                val outputStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                val jpegBytes = outputStream.toByteArray()

                val videoFile = File(context.cacheDir, "upload_${System.currentTimeMillis()}.mp4")

                CapturedMedia(
                    jpegBytes = jpegBytes,
                    videoFile = videoFile,
                    latitude = latitude,
                    longitude = longitude,
                    sourceType = SourceType.EXTERNAL_UPLOAD
                )
            } catch (e: Exception) {
                android.util.Log.e("ExternalUploadAdapter", "Failed to accept upload", e)
                null
            }
        }
    }

    /**
     * Accept an uploaded video file.
     * Extracts frames and creates [CapturedMedia].
     */
    suspend fun acceptVideoUpload(videoFile: File, latitude: Double = 0.0, longitude: Double = 0.0): CapturedMedia? {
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
                    sourceType = SourceType.EXTERNAL_UPLOAD
                )
            } catch (e: Exception) {
                android.util.Log.e("ExternalUploadAdapter", "Failed to accept video upload", e)
                null
            }
        }
    }
}
