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
 * Future source adapter: imports drone footage (DJI, Autel, Skydio, etc).
 * Transforms drone media into the unified [CapturedMedia] format.
 */
@Singleton
class DroneImportAdapter @Inject constructor(
    @ApplicationContext private val context: Context
) : CaptureSource {

    override val type: SourceType = SourceType.DRONE_IMPORT
    private var isCapturing = false
    private val _captures = MutableSharedFlow<CapturedMedia>(extraBufferCapacity = 16)

    override fun startCapture(context: CaptureContext): Flow<CapturedMedia> {
        if (isCapturing) return _captures.asSharedFlow()
        isCapturing = true
        // TODO: Implement drone connection (DJI Mobile SDK, Autel SDK, etc)
        android.util.Log.w("DroneImportAdapter", "Drone import not yet implemented")
        return _captures.asSharedFlow()
    }

    override fun stopCapture() {
        isCapturing = false
    }

    override fun isRunning(): Boolean = isCapturing

    /**
     * Import drone photo with GPS coordinates.
     * Drone photos typically have rich EXIF data including altitude.
     */
    suspend fun importPhoto(photoFile: File, latitude: Double = 0.0, longitude: Double = 0.0): CapturedMedia? {
        return withContext(Dispatchers.IO) {
            try {
                val bitmap = BitmapFactory.decodeFile(photoFile.absolutePath) ?: return@withContext null
                val outputStream = ByteArrayOutputStream()
                bitmap.compress(Bitmap.CompressFormat.JPEG, 95, outputStream)
                val jpegBytes = outputStream.toByteArray()

                val videoFile = File(context.cacheDir, "drone_import_${System.currentTimeMillis()}.mp4")

                CapturedMedia(
                    jpegBytes = jpegBytes,
                    videoFile = videoFile,
                    latitude = latitude,
                    longitude = longitude,
                    sourceType = SourceType.DRONE_IMPORT
                )
            } catch (e: Exception) {
                android.util.Log.e("DroneImportAdapter", "Failed to import drone photo", e)
                null
            }
        }
    }

    /**
     * Import drone video footage.
     * Extracts frames at regular intervals for road analysis.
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
                    sourceType = SourceType.DRONE_IMPORT
                )
            } catch (e: Exception) {
                android.util.Log.e("DroneImportAdapter", "Failed to import drone video", e)
                null
            }
        }
    }
}
