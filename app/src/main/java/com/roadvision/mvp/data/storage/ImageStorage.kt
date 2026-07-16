package com.roadvision.mvp.data.storage

import android.content.Context
import android.util.Log
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ImageStorage @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "ImageStorage"
    }

    class FileConflictException(message: String) : Exception(message)

    /**
     * Returns the base RoadVision/Trips folder in app's internal private storage.
     */
    private fun getBaseFolder(): File {
        return File(context.filesDir, "RoadVision/Trips")
    }

    private fun getTripFolder(tripId: Long): File {
        val tripFolder = File(getBaseFolder(), "Trip_$tripId")
        if (!tripFolder.exists()) {
            tripFolder.mkdirs()
        }
        File(tripFolder, "frames").mkdirs()
        File(tripFolder, "videos").mkdirs()
        return tripFolder
    }

    fun saveImage(tripId: Long, imageIndex: Int, jpegBytes: ByteArray): String {
        val tripFolder = getTripFolder(tripId)
        val framesDir = File(tripFolder, "frames")
        val file = File(framesDir, "image${String.format("%04d", imageIndex)}.jpg")
        try {
            FileOutputStream(file).use { fos ->
                fos.write(jpegBytes)
                fos.flush()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save image", e)
        }
        return file.absolutePath
    }

    fun saveVideo(tripId: Long, videoIndex: Int, sourceFile: File): String? {
        val tripFolder = getTripFolder(tripId)
        val videosDir = File(tripFolder, "videos")
        val destFile = File(videosDir, "video${String.format("%04d", videoIndex)}.mp4")
        return try {
            sourceFile.copyTo(destFile, overwrite = true)
            destFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save video", e)
            null
        }
    }

    fun writeMetadata(tripId: Long, metadataJson: String) {
        val tripFolder = getTripFolder(tripId)
        val file = File(tripFolder, "metadata.json")
        file.writeText(metadataJson)
    }

    fun generateManifest(tripId: Long): Boolean {
        return try {
            val tripFolder = getTripFolder(tripId)
            val framesDir = File(tripFolder, "frames")
            val videosDir = File(tripFolder, "videos")
            val metadataFile = File(tripFolder, "metadata.json")

            val manifest = JSONObject()
            manifest.put("trip_id", "Trip_$tripId")
            manifest.put("created_at", System.currentTimeMillis())
            manifest.put("app_version", "1.0.0") 
            manifest.put("hash_algorithm", "SHA-256")

            if (metadataFile.exists()) {
                try {
                    val metadata = JSONObject(metadataFile.readText())
                    manifest.put("source", metadata.optString("source", "ANDROID_CAMERA"))
                    manifest.put("metadata_hash", calculateSHA256(metadataFile))
                } catch (e: Exception) {
                    manifest.put("source", "ANDROID_CAMERA")
                }
            }

            val frameHashes = JSONArray()
            framesDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.isFile && file.extension == "jpg") {
                    frameHashes.put(JSONObject().apply {
                        put("file", file.name)
                        put("hash", calculateSHA256(file))
                    })
                }
            }
            manifest.put("frame_hashes", frameHashes)

            val videoHashes = JSONArray()
            videosDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.isFile && file.extension == "mp4") {
                    videoHashes.put(JSONObject().apply {
                        put("file", file.name)
                        put("hash", calculateSHA256(file))
                    })
                }
            }
            manifest.put("video_hashes", videoHashes)

            val manifestFile = File(tripFolder, "manifest.json")
            manifestFile.writeText(manifest.toString(2))
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to generate manifest", e)
            false
        }
    }

    private fun calculateSHA256(file: File): String {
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

    fun getImageCount(tripId: Long): Int {
        val tripFolder = getTripFolder(tripId)
        val framesDir = File(tripFolder, "frames")
        return framesDir.listFiles { _, name -> name.endsWith(".jpg") }?.size ?: 0
    }

    /**
     * Zip for Sharing. Only zips from internal storage.
     * No more copying to public Downloads folder.
     */
    fun zipDataForSharing(zipFileName: String, tripIds: List<Long>? = null): File? {
        val sourceDir = getBaseFolder()
        if (!sourceDir.exists() || sourceDir.listFiles().isNullOrEmpty()) return null

        val finalName = if (zipFileName.endsWith(".rvtrip")) zipFileName else "$zipFileName.rvtrip"
        val zipFile = File(context.cacheDir, finalName)
        
        // Clean up any old zip with same name in cache
        if (zipFile.exists()) {
            zipFile.delete()
        }

        val foldersToZip = if (tripIds == null) {
            sourceDir.listFiles { f -> f.isDirectory && f.name.startsWith("Trip_") }?.toList() ?: emptyList()
        } else {
            tripIds.map { File(sourceDir, "Trip_$it") }.filter { it.exists() }
        }

        if (foldersToZip.isEmpty()) return null

        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            for (tripFolder in foldersToZip) {
                val entryPrefix = if (foldersToZip.size > 1) "${tripFolder.name}/" else ""
                
                tripFolder.walkTopDown().forEach { file ->
                    if (file.isFile) {
                        val entryName = entryPrefix + file.relativeTo(tripFolder).path
                        zos.putNextEntry(ZipEntry(entryName))
                        file.inputStream().use { it.copyTo(zos) }
                        zos.closeEntry()
                    }
                }
            }
        }
        return zipFile
    }

    fun getAllTripIdsFromStorage(): List<Long> {
        val baseFolder = getBaseFolder()
        return baseFolder.listFiles { file -> file.isDirectory && file.name.startsWith("Trip_") }
            ?.mapNotNull { it.name.removePrefix("Trip_").toLongOrNull() }
            ?.sortedDescending() ?: emptyList()
    }

    fun getTripFiles(tripId: Long): List<File> {
        val folder = getTripFolder(tripId)
        return folder.walkTopDown().filter { it.isFile }.toList()
    }
}
