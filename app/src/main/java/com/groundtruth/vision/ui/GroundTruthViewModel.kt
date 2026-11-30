package com.groundtruth.vision.ui

import android.app.Application
import android.location.Location
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.groundtruth.vision.capture.CaptureService
import com.groundtruth.vision.capture.LocationTracker
import com.groundtruth.vision.data.CaptureRepository
import com.groundtruth.vision.data.storage.TransferQuality
import com.groundtruth.vision.license.DeviceUtils
import com.groundtruth.vision.license.LicenseManager
import com.groundtruth.vision.license.TripRelayClient
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class MainUiState(
    val isActivated: Boolean = false,
    val isExpired: Boolean = false,
    val licenseDaysLeft: Int? = null,
    val licenseExpiry: String? = null,
    val licensePlan: String? = null,
    val licenseMessage: String = "",
    val isPaidSubscriber: Boolean = false,
    val isRelayEnabled: Boolean = false,
    val isCloudUploadAvailable: Boolean = false,
    val hasCloudSharingCredential: Boolean = false,
    val isCapturing: Boolean = false,
    val tripId: Long? = null,
    val tripName: String = "",
    val availableTripIds: List<Long> = emptyList(),
    val availableManualBatchIds: List<Long> = emptyList(),
    val photoCount: Int = 0,
    val totalPhotos: Int = 0,
    val unsyncedCount: Int = 0,
    val manualPhotoCount: Int = 0,
    val unsyncedManualCount: Int = 0,
    val manualBatchCount: Int = 0,
    val tripCount: Int = 0,
    val distanceKm: Double = 0.0,
    val currentLatitude: Double = 0.0,
    val currentLongitude: Double = 0.0,
    val elapsedSeconds: Long = 0,
    val statusMessage: String = "Ready to start",
    val isUploadingCloud: Boolean = false,
    val cloudUploadProgress: Float = 0f,
    val cloudUploadStatus: String? = null
)

@HiltViewModel
class GroundTruthViewModel @Inject constructor(
    private val application: Application,
    private val repository: CaptureRepository,
    private val locationTracker: LocationTracker,
    private val sourceManager: com.groundtruth.vision.source.CaptureSourceManager
) : AndroidViewModel(application) {

    private val licenseManager = LicenseManager(application)
    private val relayClient = TripRelayClient(application)
    private var cloudUploadJob: Job? = null

    private val _isActivated = MutableStateFlow(false)
    private val _isExpired = MutableStateFlow(false)
    private val _licenseDaysLeft = MutableStateFlow<Int?>(null)
    private val _licenseExpiry = MutableStateFlow<String?>(null)
    private val _licensePlan = MutableStateFlow<String?>(null)
    private val _licenseMessage = MutableStateFlow("")
    private val _isPaidSubscriber = MutableStateFlow(false)
    private val _isRelayEnabled = MutableStateFlow(false)

    private val _isCapturing = MutableStateFlow(false)
    private val _currentTripId = MutableStateFlow<Long?>(null)
    private val _tripStartTime = MutableStateFlow<Long?>(null)
    private val _statusMessage = MutableStateFlow("Ready to start")
    private val _exportStatus = MutableStateFlow<String?>(null)
    private val _availableTrips = MutableStateFlow<List<Long>>(emptyList())
    private val _availableManualBatches = MutableStateFlow<List<Long>>(emptyList())

    private val _isUploadingCloud = MutableStateFlow(false)
    private val _cloudUploadProgress = MutableStateFlow(0f)
    private val _cloudUploadStatus = MutableStateFlow<String?>(null)

    private val _shareEvent = MutableSharedFlow<File>()
    val shareEvent = _shareEvent.asSharedFlow()

    init {
        viewModelScope.launch {
            refreshLicenseStatus()
            checkRelayStatus()
        }
        updateAvailableTrips()
    }

    fun updateAvailableTrips() {
        viewModelScope.launch {
            _availableTrips.value = repository.getAllTripIdsFromStorage()
            _availableManualBatches.value = repository.getAllManualBatchIdsFromStorage()
        }
    }

    fun checkRelayStatus() {
        viewModelScope.launch {
            val probe = relayClient.probeStatus()
            _isRelayEnabled.value = probe.isEnabled
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        combine(
            _isActivated,
            _isExpired,
            _licenseDaysLeft,
            _licenseExpiry,
            _licensePlan,
            _licenseMessage,
            _isPaidSubscriber,
            _isRelayEnabled,
            _isCapturing
        ) { args -> args },
        combine(
            repository.observeTotalPhotoCount(),
            repository.observeUnsyncedCount(),
            repository.observeManualPhotoCount(),
            repository.observeUnsyncedManualCount(),
            repository.observeManualBatchCount(),
            repository.observeTripCount(),
            locationTracker.currentLocation,
            locationTracker.totalDistanceMeters,
            _exportStatus
        ) { args -> args },
        combine(
            _availableTrips,
            _availableManualBatches,
            _isUploadingCloud,
            _cloudUploadProgress,
            _cloudUploadStatus
        ) { args -> args }
    ) { group1, group2, group3 ->
        val isActivated = group1[0] as Boolean
        val isExpired = group1[1] as Boolean
        val licenseDaysLeft = group1[2] as Int?
        val licenseExpiry = group1[3] as String?
        val licensePlan = group1[4] as String?
        val licenseMessage = group1[5] as String
        val isPaidSubscriber = group1[6] as Boolean
        val isRelayEnabled = group1[7] as Boolean
        val isCapturing = group1[8] as Boolean

        val totalPhotos = group2[0] as Int
        val unsyncedCount = group2[1] as Int
        val manualPhotos = group2[2] as Int
        val unsyncedManual = group2[3] as Int
        val manualBatches = group2[4] as Int
        val tripCount = group2[5] as Int
        @Suppress("UNCHECKED_CAST")
        val location = group2[6] as Location?
        val distanceMeters = group2[7] as Double
        val exportStatus = group2[8] as String?

        @Suppress("UNCHECKED_CAST")
        val availableTrips = group3[0] as List<Long>
        @Suppress("UNCHECKED_CAST")
        val availableManualBatches = group3[1] as List<Long>
        val isUploading = group3[2] as Boolean
        val uploadProgress = group3[3] as Float
        val uploadStatus = group3[4] as String?

        val elapsed = _tripStartTime.value?.let {
            (System.currentTimeMillis() - it) / 1000
        } ?: 0L

        MainUiState(
            isActivated = isActivated,
            isExpired = isExpired,
            licenseDaysLeft = licenseDaysLeft,
            licenseExpiry = licenseExpiry,
            licensePlan = licensePlan,
            licenseMessage = licenseMessage,
            isPaidSubscriber = isPaidSubscriber,
            isRelayEnabled = isRelayEnabled,
            isCloudUploadAvailable = isRelayEnabled,
            hasCloudSharingCredential = relayClient.hasCredential(),
            isCapturing = isCapturing,
            tripId = _currentTripId.value,
            tripName = if (isCapturing) "Trip ${_currentTripId.value}" else "",
            availableTripIds = availableTrips,
            availableManualBatchIds = availableManualBatches,
            photoCount = totalPhotos,
            totalPhotos = totalPhotos,
            unsyncedCount = unsyncedCount,
            manualPhotoCount = manualPhotos,
            unsyncedManualCount = unsyncedManual,
            manualBatchCount = manualBatches,
            tripCount = tripCount,
            distanceKm = distanceMeters / 1000.0,
            currentLatitude = location?.latitude ?: 0.0,
            currentLongitude = location?.longitude ?: 0.0,
            elapsedSeconds = elapsed,
            statusMessage = exportStatus ?: _statusMessage.value,
            isUploadingCloud = isUploading,
            cloudUploadProgress = uploadProgress,
            cloudUploadStatus = uploadStatus
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        MainUiState()
    )

    fun startTrip(sourceType: com.groundtruth.vision.source.SourceType = com.groundtruth.vision.source.SourceType.ANDROID_CAMERA) {
        viewModelScope.launch {
            val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            val tripName = "Trip_${dateFormat.format(Date())}"
            val tripId = repository.startTrip(tripName, sourceType.name)
            _currentTripId.value = tripId
            _tripStartTime.value = System.currentTimeMillis()
            _isCapturing.value = true
            _statusMessage.value = "Capturing..."

            val intent = CaptureService.startIntent(application, tripId, sourceType)
            application.startForegroundService(intent)
        }
    }

    fun endTrip() {
        viewModelScope.launch {
            val tripId = _currentTripId.value
            if (tripId != null) {
                repository.endTrip(tripId)
            }

            val intent = CaptureService.stopIntent(application)
            application.startService(intent)

            _isCapturing.value = false
            _currentTripId.value = null
            _tripStartTime.value = null
            _statusMessage.value = "Trip ended. Ready to start."
            updateAvailableTrips()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val count = repository.markAllAsSynced()
            _statusMessage.value = "Marked $count photos as synced"
        }
    }

    fun syncManualNow() {
        viewModelScope.launch {
            val activeBatch = repository.getActiveManualBatch()
            if (activeBatch != null) {
                repository.endTrip(activeBatch.id)
            }
            val count = repository.markAllManualAsSynced()
            updateAvailableTrips()
            _statusMessage.value = "Marked $count manual photos as synced"
        }
    }

    fun startNewManualBatch() {
        viewModelScope.launch {
            val activeBatch = repository.getActiveManualBatch()
            if (activeBatch != null) {
                repository.endTrip(activeBatch.id)
            }

            val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
            val batchName = "Manual_Batch_${dateFormat.format(Date())}"
            repository.startTrip(batchName, com.groundtruth.vision.source.SourceType.EXTERNAL_UPLOAD.name)
            updateAvailableTrips()
            _statusMessage.value = "Started new manual batch"
        }
    }

    fun takeManualPhoto(lifecycleOwner: androidx.lifecycle.LifecycleOwner? = null) {
        viewModelScope.launch {
            val location = locationTracker.getCurrentFreshLocation()
            val hasGpsFix = location != null && (location.latitude != 0.0 || location.longitude != 0.0)
            val lat = if (hasGpsFix) location?.latitude else null
            val lng = if (hasGpsFix) location?.longitude else null
            val accuracy = if (hasGpsFix) location?.accuracy else null

            if (!hasGpsFix) {
                _statusMessage.value = "No GPS fix yet"
            }

            var activeBatch = repository.getActiveManualBatch()

            if (activeBatch != null) {
                val count = repository.getImageCount(activeBatch.id, isManual = true)
                if (count >= 60) {
                    repository.endTrip(activeBatch.id)
                    activeBatch = null
                }
            }

            val tripId = if (activeBatch == null) {
                val dateFormat = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US)
                val batchName = "Manual_Batch_${dateFormat.format(Date())}"
                repository.startTrip(batchName, com.groundtruth.vision.source.SourceType.EXTERNAL_UPLOAD.name)
            } else {
                activeBatch.id
            }

            val media = sourceManager.captureManualPhoto(lifecycleOwner)
            if (media != null) {
                repository.savePhotoWithVideo(
                    tripId = tripId,
                    jpegBytes = media.jpegBytes,
                    videoFile = media.videoFile,
                    latitude = lat,
                    longitude = lng,
                    accuracy = accuracy,
                    isManual = true,
                    sourceType = com.groundtruth.vision.source.SourceType.ANDROID_CAMERA.name
                )
                if (hasGpsFix) {
                    _statusMessage.value = "Manual photo taken (${String.format(Locale.US, "%.1fm", accuracy ?: 0f)})"
                }
            } else {
                _statusMessage.value = "Capture failed"
            }
        }
    }

    fun activate(code: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val result = licenseManager.activate(code)
            if (result.isSuccess) {
                refreshLicenseStatus()
                onResult(true, result.getOrDefault("Activated."))
            } else {
                onResult(false, result.exceptionOrNull()?.message ?: "Activation failed.")
            }
        }
    }

    fun refreshLicenseStatus() {
        viewModelScope.launch {
            val status = licenseManager.currentStatus()
            _isActivated.value = status.isActivated
            _isExpired.value = status.isExpired
            _licenseDaysLeft.value = status.daysLeft
            _licenseExpiry.value = status.expiryIso
            _licensePlan.value = status.plan
            _licenseMessage.value = status.message

            val plan = status.plan ?: ""
            _isPaidSubscriber.value = status.isActivated && !status.isExpired && (plan == "1Y" || plan == "30D" || plan == "DEVELOPER")
        }
    }

    /**
     * Local export with quality option selection (Original, Mild, Strong).
     */
    fun shareData(
        zipFileName: String,
        tripIds: List<Long>? = null,
        isManualType: Boolean = false,
        quality: TransferQuality = TransferQuality.ORIGINAL
    ) {
        viewModelScope.launch {
            _exportStatus.value = "Preparing ${quality.displayName} package..."
            try {
                val targetIds = if (tripIds != null) {
                    tripIds
                } else if (isManualType) {
                    repository.getAllManualBatchIdsFromStorage()
                } else {
                    repository.getAllTripIdsFromStorage()
                }

                val zipFile = repository.prepareZipForSharing(zipFileName, targetIds, quality)
                if (zipFile != null && zipFile.exists()) {
                    _shareEvent.emit(zipFile)
                    _exportStatus.value = "Export ready! (${formatFileSize(zipFile.length())})"
                    delay(2500)
                    _exportStatus.value = null
                } else {
                    _exportStatus.value = "Export failed: No data found"
                    delay(3000)
                    _exportStatus.value = null
                }
            } catch (e: Exception) {
                _exportStatus.value = "Export failed: ${e.message}"
                delay(3000)
                _exportStatus.value = null
            }
        }
    }

    /** One-time connection for Cloud Sharing. */
    fun connectCloudSharing(code: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            val fingerprint = DeviceUtils.getDeviceFingerprint(application)
            val result = relayClient.connectCloudSharing(code, fingerprint)
            if (result.isSuccess) {
                refreshLicenseStatus()
                onResult(true, "Cloud sharing connected.")
            } else {
                onResult(false, result.exceptionOrNull()?.message ?: "This code is not an active paid license for this device.")
            }
        }
    }

    /** Cancel ongoing Cloud Upload. */
    fun cancelCloudUpload() {
        cloudUploadJob?.cancel()
        cloudUploadJob = null
        _isUploadingCloud.value = false
        _cloudUploadStatus.value = null
        _statusMessage.value = "Upload cancelled."
    }

    /**
     * Cloud Relay upload flow with packaging watchdog (120s), pre-flight connectivity check,
     * phase progress updates, and automatic stall retries.
     */
    fun uploadToCloudRelay(
        zipFileName: String,
        tripIds: List<Long>? = null,
        isManualType: Boolean = false,
        quality: TransferQuality = TransferQuality.ORIGINAL
    ) {
        cloudUploadJob?.cancel()
        cloudUploadJob = viewModelScope.launch {
            // 1. Pre-flight network check
            if (!relayClient.isNetworkAvailable(application)) {
                _isUploadingCloud.value = false
                _cloudUploadStatus.value = null
                _statusMessage.value = TripRelayClient.MSG_NO_INTERNET
                return@launch
            }

            _isUploadingCloud.value = true
            _cloudUploadProgress.value = 0.05f
            _cloudUploadStatus.value = "Preparing package…"

            var zipFile: File? = null

            try {
                val targetIds = if (tripIds != null) {
                    tripIds
                } else if (isManualType) {
                    repository.getAllManualBatchIdsFromStorage()
                } else {
                    repository.getAllTripIdsFromStorage()
                }

                // 2. Packaging watchdog (120 seconds timeout) with live progress reporting
                zipFile = withTimeoutOrNull(120_000L) {
                    repository.prepareZipForSharing(zipFileName, targetIds, quality) { progress, message ->
                        _cloudUploadProgress.value = progress
                        _cloudUploadStatus.value = message
                    }
                }

                if (zipFile == null || !zipFile.exists()) {
                    _isUploadingCloud.value = false
                    _cloudUploadStatus.value = null
                    _statusMessage.value = "Packaging is taking too long. Try Mild optimization or a shorter trip."
                    return@launch
                }

                // Pre-check package size before calling reserve
                if (zipFile.length() > TripRelayClient.MAX_CLOUD_UPLOAD_BYTES) {
                    _isUploadingCloud.value = false
                    _cloudUploadStatus.value = null
                    _statusMessage.value = TripRelayClient.MSG_FILE_TOO_LARGE
                    return@launch
                }

                // 3. Perform cloud upload with per-chunk progress updates
                val result = relayClient.performCloudUpload(file = zipFile) { progress, message ->
                    _cloudUploadProgress.value = progress
                    _cloudUploadStatus.value = message
                }

                _isUploadingCloud.value = false
                _cloudUploadStatus.value = null
                _statusMessage.value = result.userMessage
            } catch (e: Exception) {
                _isUploadingCloud.value = false
                _cloudUploadStatus.value = null
                if (e is CancellationException) {
                    _statusMessage.value = "Upload cancelled."
                } else {
                    _statusMessage.value = TripRelayClient.MSG_UPLOAD_FAILED
                }
            } finally {
                // Ensure dialog is dismissed in all paths
                _isUploadingCloud.value = false
                zipFile?.let {
                    if (it.exists()) it.delete()
                }
            }
        }
    }

    suspend fun getTripFiles(tripId: Long, isManual: Boolean = false): List<File> {
        return repository.getTripFiles(tripId, isManual)
    }

    suspend fun getTripFolderSize(tripId: Long, isManual: Boolean = false): Long {
        return repository.getTripFolderSize(tripId, isManual)
    }

    private fun formatFileSize(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return if (mb >= 1.0) {
            String.format(Locale.US, "%.1f MB", mb)
        } else {
            String.format(Locale.US, "%.0f KB", kb)
        }
    }
}
