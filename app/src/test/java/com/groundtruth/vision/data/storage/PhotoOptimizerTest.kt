package com.groundtruth.vision.data.storage

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class PhotoOptimizerTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun testTransferQualityProperties() {
        assertEquals("Original Quality", TransferQuality.ORIGINAL.displayName)
        assertFalse(TransferQuality.ORIGINAL.isDerivative())

        assertEquals(2400, TransferQuality.MILD.maxDimension)
        assertTrue(TransferQuality.MILD.isDerivative())

        assertEquals(1600, TransferQuality.STRONG.maxDimension)
        assertTrue(TransferQuality.STRONG.isDerivative())
    }

    @Test
    fun testCalculateSHA256() {
        val testFile = tempFolder.newFile("test_file.txt")
        testFile.writeText("GroundTruth Vision Test Content")

        val sha256 = PhotoOptimizer.calculateSHA256(testFile)
        assertNotNull(sha256)
        assertEquals(64, sha256.length)
    }

    @Test
    fun testCreateDerivativeTripFolderStructure() {
        val sourceTripFolder = tempFolder.newFolder("Trip_101")
        val framesDir = File(sourceTripFolder, "frames").apply { mkdirs() }
        val videosDir = File(sourceTripFolder, "videos").apply { mkdirs() }

        // Create sample frame
        val frameFile = File(framesDir, "image0001.jpg")
        frameFile.writeText("dummy frame data")

        // Create sample metadata
        val metadataFile = File(sourceTripFolder, "metadata.json")
        metadataFile.writeText("""{"testerId":"TESTER_1","source":"ANDROID_CAMERA"}""")

        val destTempFolder = File(tempFolder.root, "Trip_101_Mild")
        val derivativeDir = PhotoOptimizer.createDerivativeTripFolder(
            sourceTripFolder = sourceTripFolder,
            tempTargetFolder = destTempFolder,
            quality = TransferQuality.MILD
        )

        assertTrue(derivativeDir.exists())
        val manifestFile = File(derivativeDir, "manifest.json")
        assertTrue(manifestFile.exists())

        val manifestText = manifestFile.readText()
        assertTrue(manifestText.contains("\"is_derivative\": true"))
        assertTrue(manifestText.contains("\"optimization\": \"MILD\""))
        assertTrue(manifestText.contains("\"max_dimension_px\": 2400"))
        assertTrue(manifestText.contains("image0001.jpg"))
    }
}
