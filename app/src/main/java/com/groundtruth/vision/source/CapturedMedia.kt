package com.groundtruth.vision.source

import java.io.File

/**
 * Unified media package produced by every capture source.
 * Each source adapter must transform its raw input into this format before handing off to the storage layer.
 */
data class CapturedMedia(
    val jpegBytes: ByteArray,
    val videoFile: File,
    val latitude: Double,
    val longitude: Double,
    val timestamp: Long = System.currentTimeMillis(),
    val sourceType: SourceType
) {
    override fun equals(other: Any?): Boolean {
        if (this === other) return true
        if (javaClass != other?.javaClass) return false
        other as CapturedMedia
        return jpegBytes.contentEquals(other.jpegBytes) &&
                videoFile == other.videoFile &&
                latitude == other.latitude &&
                longitude == other.longitude &&
                timestamp == other.timestamp &&
                sourceType == other.sourceType
    }

    override fun hashCode(): Int {
        var result = jpegBytes.contentHashCode()
        result = 31 * result + videoFile.hashCode()
        result = 31 * result + latitude.hashCode()
        result = 31 * result + longitude.hashCode()
        result = 31 * result + timestamp.hashCode()
        result = 31 * result + sourceType.hashCode()
        return result
    }
}
