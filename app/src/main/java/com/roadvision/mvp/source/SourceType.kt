package com.roadvision.mvp.source

/**
 * Enumeration of supported media capture sources.
 * All sources must transform captured media into the unified RoadVision package format (.rvtrip).
 */
enum class SourceType(val displayName: String, val requiresCameraPermission: Boolean, val requiresLocationPermission: Boolean) {
    ANDROID_CAMERA("Android Camera", true, true),
    CAMERA_IMPORT("Camera Import", false, true),
    DRONE_IMPORT("Drone Import", false, true),
    EXTERNAL_UPLOAD("External Upload", false, false)
}
