package com.groundtruth.vision.data.storage

import android.content.Context
import android.util.Log
import com.groundtruth.vision.data.storage.PhotoOptimizer.calculateSHA256
import org.json.JSONObject
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PackageExporter @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: Context,
    private val imageStorage: ImageStorage
) {
    companion object {
        private const val TAG = "PackageExporter"
    }

    /**
     * Exports selected trips or manual batches into a `.rvtrip` zip package.
     * Supports Original, Mild, and Strong transfer quality options.
     * Leaves original source files completely untouched.
     */
    fun exportPackage(
        zipFileName: String,
        tripIds: List<Long>? = null,
        quality: TransferQuality = TransferQuality.ORIGINAL
    ): File? {
        val baseFolder = File(context.filesDir, "GroundTruth/Trips")
        if (!baseFolder.exists()) return null

        val finalName = if (zipFileName.endsWith(".rvtrip")) zipFileName else "$zipFileName.rvtrip"
        val zipFile = File(context.cacheDir, finalName)
        if (zipFile.exists()) {
            zipFile.delete()
        }

        val sourceFolders = if (tripIds == null) {
            val trips = baseFolder.listFiles { f -> f.isDirectory && f.name.startsWith("Trip_") }?.toList() ?: emptyList()
            val manualBatches = baseFolder.listFiles { f -> f.isDirectory && f.name.startsWith("Manual_Batch_") }?.toList() ?: emptyList()
            trips + manualBatches
        } else {
            tripIds.flatMap { id ->
                listOf(File(baseFolder, "Trip_$id"), File(baseFolder, "Manual_Batch_$id"))
            }.filter { it.exists() }
        }

        if (sourceFolders.isEmpty()) return null

        // If quality is ORIGINAL, zip original folders directly
        if (!quality.isDerivative()) {
            return imageStorage.zipDataForSharing(zipFileName, tripIds)
        }

        // Create temporary derivative staging directory in cacheDir
        val tempStagingDir = File(context.cacheDir, "gt_export_temp_${System.currentTimeMillis()}")
        tempStagingDir.mkdirs()

        try {
            val derivativeFolders = sourceFolders.map { srcDir ->
                val targetDir = File(tempStagingDir, srcDir.name)
                PhotoOptimizer.createDerivativeTripFolder(srcDir, targetDir, quality)
            }

            ZipOutputStream(BufferedOutputStream(FileOutputStream(zipFile))).use { zos ->
                if (derivativeFolders.size > 1) {
                    val masterManifest = JSONObject()
                    masterManifest.put("version", 1)
                    masterManifest.put("algorithm", "sha256")
                    masterManifest.put("is_derivative", true)
                    masterManifest.put("optimization", quality.name)
                    val hashes = JSONObject()

                    for (tripFolder in derivativeFolders) {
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

                for (tripFolder in derivativeFolders) {
                    val entryPrefix = if (derivativeFolders.size > 1) "${tripFolder.name}/" else ""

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
        } catch (e: Exception) {
            Log.e(TAG, "Failed creating optimized package", e)
            return null
        } finally {
            // Safely clean up temporary derivative directory
            tempStagingDir.deleteRecursively()
        }
    }
}
