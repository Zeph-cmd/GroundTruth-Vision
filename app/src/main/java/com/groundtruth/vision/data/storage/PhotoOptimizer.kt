package com.groundtruth.vision.data.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import kotlin.math.max

object PhotoOptimizer {
    private const val TAG = "PhotoOptimizer"

    private val EXIF_TAGS = arrayOf(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.TAG_DATETIME,
        ExifInterface.TAG_DATETIME_ORIGINAL,
        ExifInterface.TAG_DATETIME_DIGITIZED,
        ExifInterface.TAG_MAKE,
        ExifInterface.TAG_MODEL,
        ExifInterface.TAG_FLASH,
        ExifInterface.TAG_FOCAL_LENGTH,
        ExifInterface.TAG_WHITE_BALANCE,
        ExifInterface.TAG_EXPOSURE_TIME,
        ExifInterface.TAG_F_NUMBER,
        ExifInterface.TAG_ISO_SPEED_RATINGS,
        ExifInterface.TAG_SUBSEC_TIME_ORIGINAL,
        ExifInterface.TAG_GPS_LATITUDE,
        ExifInterface.TAG_GPS_LATITUDE_REF,
        ExifInterface.TAG_GPS_LONGITUDE,
        ExifInterface.TAG_GPS_LONGITUDE_REF,
        ExifInterface.TAG_GPS_ALTITUDE,
        ExifInterface.TAG_GPS_ALTITUDE_REF,
        ExifInterface.TAG_GPS_TIMESTAMP,
        ExifInterface.TAG_GPS_DATESTAMP,
        ExifInterface.TAG_GPS_PROCESSING_METHOD
    )

    /**
     * Optimizes a single photo file.
     * If the image's longest side is already <= maxDimension, it is copied directly without re-encoding.
     * Otherwise, it is scaled down preserving aspect ratio and EXIF attributes are preserved.
     */
    fun optimizePhoto(sourceFile: File, destFile: File, maxDimension: Int): Boolean {
        return try {
            if (!sourceFile.exists()) return false

            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(sourceFile.absolutePath, options)
            val origWidth = options.outWidth
            val origHeight = options.outHeight

            if (origWidth <= 0 || origHeight <= 0) {
                // Not a valid image or empty, copy as-is
                sourceFile.copyTo(destFile, overwrite = true)
                return true
            }

            val longestSide = max(origWidth, origHeight)
            if (longestSide <= maxDimension) {
                // Already smaller than max dimension, copy directly (never enlarge)
                sourceFile.copyTo(destFile, overwrite = true)
                return true
            }

            // Calculate scale
            val scale = maxDimension.toFloat() / longestSide.toFloat()
            val targetWidth = (origWidth * scale).toInt().coerceAtLeast(1)
            val targetHeight = (origHeight * scale).toInt().coerceAtLeast(1)

            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = calculateInSampleSize(origWidth, origHeight, targetWidth, targetHeight)
            }
            val originalBitmap = BitmapFactory.decodeFile(sourceFile.absolutePath, decodeOptions)
                ?: return false

            val scaledBitmap = if (originalBitmap.width != targetWidth || originalBitmap.height != targetHeight) {
                val scaled = Bitmap.createScaledBitmap(originalBitmap, targetWidth, targetHeight, true)
                if (scaled != originalBitmap) {
                    originalBitmap.recycle()
                }
                scaled
            } else {
                originalBitmap
            }

            destFile.parentFile?.mkdirs()
            FileOutputStream(destFile).use { fos ->
                scaledBitmap.compress(Bitmap.CompressFormat.JPEG, 85, fos)
                fos.flush()
            }
            scaledBitmap.recycle()

            // Copy EXIF attributes
            copyExif(sourceFile, destFile)
            true
        } catch (e: Exception) {
            Log.e(TAG, "Error optimizing photo ${sourceFile.name}", e)
            try {
                sourceFile.copyTo(destFile, overwrite = true)
            } catch (_: Exception) {}
            false
        }
    }

    private fun calculateInSampleSize(origWidth: Int, origHeight: Int, reqWidth: Int, reqHeight: Int): Int {
        var inSampleSize = 1
        if (origHeight > reqHeight || origWidth > reqWidth) {
            val halfHeight = origHeight / 2
            val halfWidth = origWidth / 2
            while ((halfHeight / inSampleSize) >= reqHeight && (halfWidth / inSampleSize) >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize
    }

    private fun copyExif(sourceFile: File, destFile: File) {
        try {
            val srcExif = ExifInterface(sourceFile)
            val destExif = ExifInterface(destFile)

            for (tag in EXIF_TAGS) {
                val value = srcExif.getAttribute(tag)
                if (value != null) {
                    destExif.setAttribute(tag, value)
                }
            }
            destExif.saveAttributes()
        } catch (e: Exception) {
            Log.e(TAG, "Failed copying EXIF for ${sourceFile.name}", e)
        }
    }

    /**
     * Builds an optimized derivative copy of a single trip folder in a temp directory.
     * Re-calculates frame hashes and marks manifest as an optimized derivative.
     */
    fun createDerivativeTripFolder(
        sourceTripFolder: File,
        tempTargetFolder: File,
        quality: TransferQuality
    ): File {
        tempTargetFolder.mkdirs()
        val destFramesDir = File(tempTargetFolder, "frames").apply { mkdirs() }
        val destVideosDir = File(tempTargetFolder, "videos").apply { mkdirs() }
        val destVideosFullDir = File(tempTargetFolder, "videos_full").apply { mkdirs() }

        val srcFramesDir = File(sourceTripFolder, "frames")
        val srcVideosDir = File(sourceTripFolder, "videos")
        val srcVideosFullDir = File(sourceTripFolder, "videos_full")
        val srcMetadataFile = File(sourceTripFolder, "metadata.json")

        // 1. Copy metadata.json intact
        if (srcMetadataFile.exists()) {
            srcMetadataFile.copyTo(File(tempTargetFolder, "metadata.json"), overwrite = true)
        }

        // 2. Copy videos intact
        if (srcVideosDir.exists()) {
            srcVideosDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.copyTo(File(destVideosDir, file.name), overwrite = true)
                }
            }
        }

        // 3. Copy full 30-second videos intact if present
        if (srcVideosFullDir.exists()) {
            srcVideosFullDir.listFiles()?.forEach { file ->
                if (file.isFile) {
                    file.copyTo(File(destVideosFullDir, file.name), overwrite = true)
                }
            }
        }

        // 4. Process frame photos
        val maxDim = quality.maxDimension ?: Int.MAX_VALUE
        if (srcFramesDir.exists()) {
            srcFramesDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.isFile && file.extension.equals("jpg", ignoreCase = true)) {
                    val destFile = File(destFramesDir, file.name)
                    if (quality.isDerivative()) {
                        optimizePhoto(file, destFile, maxDim)
                    } else {
                        file.copyTo(destFile, overwrite = true)
                    }
                }
            }
        }

        // 4. Generate derivative manifest.json
        val manifest = JSONObject()
        manifest.put("trip_id", sourceTripFolder.name)
        manifest.put("created_at", System.currentTimeMillis())
        manifest.put("app_version", "1.0.0")
        manifest.put("hash_algorithm", "SHA-256")
        manifest.put("is_derivative", quality.isDerivative())
        manifest.put("optimization", quality.name)
        if (quality.maxDimension != null) {
            manifest.put("max_dimension_px", quality.maxDimension)
        }
        manifest.put(
            "optimization_note",
            if (quality.isDerivative()) {
                "Photos optimized (longest dimension <= ${quality.maxDimension}px). File hashes reflect derivative contents."
            } else {
                "Original untransformed package."
            }
        )

        val metadataFileInDest = File(tempTargetFolder, "metadata.json")
        if (metadataFileInDest.exists()) {
            try {
                val metadata = JSONObject(metadataFileInDest.readText())
                manifest.put("source", metadata.optString("source", "ANDROID_CAMERA"))
                manifest.put("metadata_hash", calculateSHA256(metadataFileInDest))
            } catch (_: Exception) {
                manifest.put("source", "ANDROID_CAMERA")
            }
        }

        val frameHashes = JSONArray()
        destFramesDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (file.isFile && file.extension.equals("jpg", ignoreCase = true)) {
                frameHashes.put(JSONObject().apply {
                    put("filename", file.name)
                    put("hash", calculateSHA256(file))
                })
            }
        }
        manifest.put("frame_hashes", frameHashes)

        val videoHashes = JSONArray()
        destVideosDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (file.isFile && file.extension.equals("mp4", ignoreCase = true)) {
                videoHashes.put(JSONObject().apply {
                    put("filename", file.name)
                    put("hash", calculateSHA256(file))
                })
            }
        }
        manifest.put("video_hashes", videoHashes)

        val videoFullHashes = JSONArray()
        destVideosFullDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
            if (file.isFile && file.extension.equals("mp4", ignoreCase = true)) {
                videoFullHashes.put(JSONObject().apply {
                    put("filename", file.name)
                    put("hash", calculateSHA256(file))
                })
            }
        }
        manifest.put("video_full_hashes", videoFullHashes)

        File(tempTargetFolder, "manifest.json").writeText(manifest.toString(2))
        return tempTargetFolder
    }

    fun calculateSHA256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { fis ->
            val buffer = ByteArray(8192)
            var bytesRead: Int
            while (fis.read(buffer).also { bytesRead = it } != -1) {
                digest.update(buffer, 0, bytesRead)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
