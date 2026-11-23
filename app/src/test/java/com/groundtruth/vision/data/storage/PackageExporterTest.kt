package com.groundtruth.vision.data.storage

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
    fun testDerivativeTripFolderContainsMetadataJsonAndVideosFull() {
        val sourceTripFolder = tempFolder.newFolder("Trip_202")
        val framesDir = File(sourceTripFolder, "frames").apply { mkdirs() }
        val videosDir = File(sourceTripFolder, "videos").apply { mkdirs() }
        val videosFullDir = File(sourceTripFolder, "videos_full").apply { mkdirs() }

        // Create sample frame
        File(framesDir, "image0001.jpg").writeText("dummy frame data")
        File(videosDir, "video0001.mp4").writeText("short clip data")
        File(videosFullDir, "video0001_full.mp4").writeText("30sec full recording data")

        // Create metadata.json with tripName and video_full
        val metadataFile = File(sourceTripFolder, "metadata.json")
        metadataFile.writeText(
            """{
                "testerId":"TESTER_2",
                "tripName":"Trip_20261114_141500",
                "source":"ANDROID_CAMERA",
                "photoCount":1,
                "photos":[{"file":"image0001.jpg","video":"video0001.mp4","video_full":"video0001_full.mp4"}]
            }""".trimIndent()
        )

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
        assertTrue(File(derivativeDir, "videos_full").exists())

        val manifestText = File(derivativeDir, "manifest.json").readText()
        assertTrue(manifestText.contains("video_full_hashes"))
        assertTrue(manifestText.contains("video0001_full.mp4"))

        val metadataText = File(derivativeDir, "metadata.json").readText()
        assertTrue(metadataText.contains("tripName"))
        assertTrue(metadataText.contains("video_full"))
    }

    @Test
    fun testRvtripArchiveEntryStructureWithVideosFull() {
        val tripFolder = tempFolder.newFolder("Trip_303")
        File(tripFolder, "frames").apply { mkdirs() }
        File(tripFolder, "videos").apply { mkdirs() }
        val fullDir = File(tripFolder, "videos_full").apply { mkdirs() }
        File(fullDir, "video0001_full.mp4").writeText("full video bytes")

        File(tripFolder, "metadata.json").writeText("""{"tripId":303,"tripName":"Trip_303","photoCount":0}""")
        File(tripFolder, "manifest.json").writeText("""{"trip_id":"Trip_303","video_full_hashes":[]}""")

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
        assertTrue("Archive must contain videos_full entry", entries.contains("videos_full/video0001_full.mp4"))
    }
}
