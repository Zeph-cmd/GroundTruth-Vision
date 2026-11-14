package com.groundtruth.vision.data.storage

/**
 * Transfer quality options for exporting and uploading trip packages (.rvtrip).
 *
 * - ORIGINAL: Unmodified photos at full resolution and quality.
 * - MILD: Resizes photos so the longest dimension is no more than 2400 pixels.
 * - STRONG: Resizes photos so the longest dimension is no more than 1600 pixels.
 */
enum class TransferQuality(
    val displayName: String,
    val maxDimension: Int?,
    val description: String,
    val warningNote: String?
) {
    ORIGINAL(
        displayName = "Original Quality",
        maxDimension = null,
        description = "Full original quality and resolution. Unmodified source photos.",
        warningNote = null
    ),
    MILD(
        displayName = "Mild Optimization",
        maxDimension = 2400,
        description = "Longest dimension scaled to max 2400px. Moderate compression.",
        warningNote = "Mild optimization reduces image detail. This may affect zoom clarity or object detection accuracy."
    ),
    STRONG(
        displayName = "Strong Optimization",
        maxDimension = 1600,
        description = "Longest dimension scaled to max 1600px. Maximum compression.",
        warningNote = "Strong optimization significantly reduces image detail. This may noticeably affect zoom clarity and detection accuracy."
    );

    fun isDerivative(): Boolean = maxDimension != null
}
