package com.groundtruth.vision.data.storage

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
     * Returns the base GroundTruth/Trips folder in app's internal private storage.
     */
    private fun getBaseFolder(): File {
        return File(context.filesDir, "GroundTruth/Trips")
    }

    private fun getTripFolder(tripId: Long, isManual: Boolean = false): File {
        val prefix = if (isManual) "Manual_Batch_" else "Trip_"
        val tripFolder = File(getBaseFolder(), "$prefix$tripId")
        if (!tripFolder.exists()) {
            tripFolder.mkdirs()
        }
        File(tripFolder, "frames").mkdirs()
        File(tripFolder, "videos").mkdirs()
        File(tripFolder, "videos_full").mkdirs()
        return tripFolder
    }

    fun saveImage(tripId: Long, imageIndex: Int, jpegBytes: ByteArray, isManual: Boolean = false): String {
        val tripFolder = getTripFolder(tripId, isManual)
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

    fun saveVideo(tripId: Long, videoIndex: Int, sourceFile: File, isManual: Boolean = false): String? {
        val tripFolder = getTripFolder(tripId, isManual)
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

    fun saveFullVideo(tripId: Long, videoIndex: Int, sourceFile: File, isManual: Boolean = false): String? {
        val tripFolder = getTripFolder(tripId, isManual)
        val videosFullDir = File(tripFolder, "videos_full")
        val destFile = File(videosFullDir, "video${String.format("%04d", videoIndex)}_full.mp4")
        return try {
            sourceFile.copyTo(destFile, overwrite = true)
            destFile.absolutePath
        } catch (e: Exception) {
            Log.e(TAG, "Failed to save full video", e)
            null
        }
    }

    fun writeMetadata(tripId: Long, metadataJson: String, isManual: Boolean = false) {
        val tripFolder = getTripFolder(tripId, isManual)
        val file = File(tripFolder, "metadata.json")
        file.writeText(metadataJson)
    }

    fun generateManifest(tripId: Long, isManual: Boolean = false): Boolean {
        return try {
            val tripFolder = getTripFolder(tripId, isManual)
            val framesDir = File(tripFolder, "frames")
            val videosDir = File(tripFolder, "videos")
            val metadataFile = File(tripFolder, "metadata.json")

            val prefix = if (isManual) "Manual_Batch_" else "Trip_"
            val manifest = JSONObject()
            manifest.put("trip_id", "$prefix$tripId")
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
                        put("filename", file.name)
                        put("hash", calculateSHA256(file))
                    })
                }
            }
            manifest.put("frame_hashes", frameHashes)

            val videoHashes = JSONArray()
            videosDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                if (file.isFile && file.extension == "mp4") {
                    videoHashes.put(JSONObject().apply {
                        put("filename", file.name)
                        put("hash", calculateSHA256(file))
                    })
                }
            }
            manifest.put("video_hashes", videoHashes)

            val videosFullDir = File(tripFolder, "videos_full")
            val videoFullHashes = JSONArray()
            if (videosFullDir.exists()) {
                videosFullDir.listFiles()?.sortedBy { it.name }?.forEach { file ->
                    if (file.isFile && file.extension == "mp4") {
                        videoFullHashes.put(JSONObject().apply {
                            put("filename", file.name)
                            put("hash", calculateSHA256(file))
                        })
                    }
                }
            }
            manifest.put("video_full_hashes", videoFullHashes)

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

    fun getImageCount(tripId: Long, isManual: Boolean = false): Int {
        val tripFolder = getTripFolder(tripId, isManual)
        val framesDir = File(tripFolder, "frames")
        return framesDir.listFiles { _, name -> name.endsWith(".jpg") }?.size ?: 0
    }

    fun getTripFolderSize(tripId: Long, isManual: Boolean = false): Long {
        val tripFolder = getTripFolder(tripId, isManual)
        if (!tripFolder.exists()) return 0L
        return tripFolder.walkTopDown().filter { it.isFile }.sumOf { it.length() }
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
            val trips = sourceDir.listFiles { f -> f.isDirectory && f.name.startsWith("Trip_") }?.toList() ?: emptyList()
            val manualBatches = sourceDir.listFiles { f -> f.isDirectory && f.name.startsWith("Manual_Batch_") }?.toList() ?: emptyList()
            trips + manualBatches
        } else {
            // Check both locations for specific IDs
            tripIds.flatMap { id ->
                listOf(File(sourceDir, "Trip_$id"), File(sourceDir, "Manual_Batch_$id"))
            }.filter { it.exists() }
        }

        if (foldersToZip.isEmpty()) return null

        ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
            // If zipping multiple trips, we should create a flat manifest at the root
            // for the explorer script to be able to verify EVERYTHING.
            if (foldersToZip.size > 1) {
                val masterManifest = JSONObject()
                masterManifest.put("version", 1)
                masterManifest.put("algorithm", "sha256")
                val hashes = JSONObject()
                
                for (tripFolder in foldersToZip) {
                    tripFolder.walkTopDown().forEach { file ->
                        if (file.isFile && file.name != "manifest.json") {
                            val relPath = "${tripFolder.name}/${file.relativeTo(tripFolder).path}".replace("\\", "/")
                            hashes.put(relPath, calculateSHA256(file))
                        }
                    }
                }
                masterManifest.put("hashes", hashes)
                
                zos.putNextEntry(ZipEntry("manifest.json"))
                zos.write(masterManifest.toString(2).toByteArray())
                zos.closeEntry()
            }

            for (tripFolder in foldersToZip) {
                // If single trip, we don't prefix. If multiple, we prefix.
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

    fun getAllManualBatchIdsFromStorage(): List<Long> {
        val baseFolder = getBaseFolder()
        return baseFolder.listFiles { file -> file.isDirectory && file.name.startsWith("Manual_Batch_") }
            ?.mapNotNull { it.name.removePrefix("Manual_Batch_").toLongOrNull() }
            ?.sortedDescending() ?: emptyList()
    }

    fun getTripFiles(tripId: Long, isManual: Boolean = false): List<File> {
        val folder = if (isManual) {
            File(getBaseFolder(), "Manual_Batch_$tripId")
        } else {
            File(getBaseFolder(), "Trip_$tripId")
        }
        return folder.walkTopDown().filter { it.isFile }.toList()
    }
}
