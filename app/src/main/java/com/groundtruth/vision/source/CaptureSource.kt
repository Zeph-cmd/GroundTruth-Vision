package com.groundtruth.vision.source

import kotlinx.coroutines.flow.Flow

/**
 * Contract for all capture sources.
 * Implementations must produce a stream of [CapturedMedia] that conforms to the unified .rvtrip format.
 * Explorer can process any source identically once the package is created.
 */
interface CaptureSource {
    /** The concrete type of this source. */
    val type: SourceType

    /**
     * Start capturing media.
     * Returns a Flow of [CapturedMedia] that emits each completed capture.
     * The caller is responsible for collecting and persisting the emissions.
     */
    fun startCapture(context: CaptureContext): Flow<CapturedMedia>

    /** Stop capturing and release any held resources. */
    fun stopCapture()

    /** Returns true if the source is currently active. */
    fun isRunning(): Boolean
}
