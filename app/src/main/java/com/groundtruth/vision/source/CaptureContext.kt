package com.groundtruth.vision.source

import androidx.lifecycle.LifecycleOwner

/**
 * Lifecycle-aware setup context passed to a [CaptureSource] before starting.
 * A [CaptureSource] may ignore the context if it doesn't need it (e.g. file imports).
 */
data class CaptureContext(
    val coroutineScope: kotlinx.coroutines.CoroutineScope,
    val lifecycleOwner: LifecycleOwner? = null
)
