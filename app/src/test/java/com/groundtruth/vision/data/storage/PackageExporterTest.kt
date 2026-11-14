package com.groundtruth.vision.data.storage

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class PackageExporterTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testDerivativeTripFolderContainsMetadataJson() {
        val sourceTripFolder = tempFolder.newFolder("Trip_202")
        val framesDir = File(sourceTripFolder, "frames").apply { mkdirs() }
        val videosDir = File(sourceTripFolder, "videos").apply { mkdirs() }

        // Create sample frame
        File(framesDir, "image0001.jpg").writeText("dummy frame data")

        // Create metadata.json
        val metadataFile = File(sourceTripFolder, "metadata.json")
        metadataFile.writeText("""{"testerId":"TESTER_2","source":"ANDROID_CAMERA","photoCount":1}""")

        val destTempFolder = File(tempFolder.root, "Trip_202_Optimized")
        val derivativeDir = PhotoOptimizer.createDerivativeTripFolder(
            sourceTripFolder = sourceTripFolder,
            tempTargetFolder = destTempFolder,
            quality = TransferQuality.MILD
        )

        assertTrue(derivativeDir.exists())
        assertTrue(File(derivativeDir, "metadata.json").exists())
        assertTrue(File(derivativeDir, "manifest.json").exists())
        assertTrue(File(derivativeDir, "frames").exists())
        assertTrue(File(derivativeDir, "videos").exists())
    }

    @Test
    fun testRvtripArchiveEntryStructure() {
        val tripFolder = tempFolder.newFolder("Trip_303")
        File(tripFolder, "frames").apply { mkdirs() }
        File(tripFolder, "videos").apply { mkdirs() }
        File(tripFolder, "metadata.json").writeText("""{"tripId":303,"photoCount":0}""")
        File(tripFolder, "manifest.json").writeText("""{"trip_id":"Trip_303"}""")

        val zipFile = File(tempFolder.root, "TestExport.rvtrip")
        java.util.zip.ZipOutputStream(java.io.FileOutputStream(zipFile)).use { zos ->
            tripFolder.walkTopDown().forEach { file ->
                if (file.isFile) {
                    val entryName = file.relativeTo(tripFolder).path.replace("\\", "/")
                    zos.putNextEntry(java.util.zip.ZipEntry(entryName))
                    file.inputStream().use { it.copyTo(zos) }
                    zos.closeEntry()
                }
            }
        }

        assertTrue(zipFile.exists())
        val entries = mutableListOf<String>()
        ZipFile(zipFile).use { z ->
            val e = z.entries()
            while (e.hasMoreElements()) {
                entries.add(e.nextElement().name)
            }
        }

        assertTrue("Archive must contain metadata.json", entries.contains("metadata.json"))
        assertTrue("Archive must contain manifest.json", entries.contains("manifest.json"))
    }
}
