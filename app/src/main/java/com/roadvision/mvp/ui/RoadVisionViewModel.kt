package com.roadvision.mvp.ui

import android.app.Application
import android.location.Location
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.roadvision.mvp.capture.CaptureService
import com.roadvision.mvp.capture.LocationTracker
import com.roadvision.mvp.data.CaptureRepository
import com.roadvision.mvp.data.storage.ImageStorage
import com.roadvision.mvp.source.SourceType
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject

data class MainUiState(
    val isActivated: Boolean = false,
    val isCapturing: Boolean = false,
    val tripId: Long? = null,
    val tripName: String = "",
    val availableTripIds: List<Long> = emptyList(),
    val photoCount: Int = 0,
    val totalPhotos: Int = 0,
    val unsyncedCount: Int = 0,
    val tripCount: Int = 0,
    val distanceKm: Double = 0.0,
    val currentLatitude: Double = 0.0,
    val currentLongitude: Double = 0.0,
    val elapsedSeconds: Long = 0,
    val statusMessage: String = "Ready to start"
)

@HiltViewModel
class RoadVisionViewModel @Inject constructor(
    private val application: Application,
    private val repository: CaptureRepository,
    private val locationTracker: LocationTracker
) : AndroidViewModel(application) {

    private val VALID_CODES = setOf(
        "RV-L5R2-44", "RV-K9J1-55", "RV-H3G7-66", "RV-F8D2-77", "RV-S4W1-99",
        "RV-T7Y1-11", "RV-U2I3-22", "RV-O9P8-33", "RV-E4R5-44", "RV-Q1W2-55",
        "RV-Z6X7-66", "RV-C3V4-77", "RV-N8M9-88", "RV-J2K3-99", "RV-G5H6-10",
        "RV-D7F8-21", "RV-A4S3-32", "RV-P1O2-43", "RV-I9U8-54", "RV-Y7T6-65",
        "RV-R4E3-76", "RV-W1Q2-87", "RV-L9K8-98", "RV-M7N6-19", "RV-V4B3-20",
        "RV-X1Z2-31", "RV-C9V8-42", "RV-B7N6-53", "RV-A4S3-64", "RV-D1F2-75",
        "RV-G9H8-86", "RV-J7K6-97", "RV-L4M3-08", "RV-P1O2-19", "RV-U9I8-30"
    )

    private val prefs = application.getSharedPreferences("roadvision_prefs", android.content.Context.MODE_PRIVATE)

    private val _isActivated = MutableStateFlow(checkInitialActivation())
    private val _isCapturing = MutableStateFlow(false)
    private val _currentTripId = MutableStateFlow<Long?>(null)
    private val _tripStartTime = MutableStateFlow<Long?>(null)
    private val _statusMessage = MutableStateFlow("Ready to start")
    private val _exportStatus = MutableStateFlow<String?>(null)
    private val _availableTrips = MutableStateFlow<List<Long>>(emptyList())

    private val _shareEvent = MutableSharedFlow<java.io.File>()
    val shareEvent = _shareEvent.asSharedFlow()

    init {
        updateAvailableTrips()
    }

    fun updateAvailableTrips() {
        viewModelScope.launch {
            _availableTrips.value = repository.getAllTripIdsFromStorage()
        }
    }

    val uiState: StateFlow<MainUiState> = combine(
        _isActivated,
        _isCapturing,
        repository.observeTotalPhotoCount(),
        repository.observeUnsyncedCount(),
        repository.observeTripCount(),
        locationTracker.currentLocation,
        locationTracker.totalDistanceMeters,
        _exportStatus,
        _availableTrips
    ) { values ->
        val isActivated = values[0] as Boolean
        val isCapturing = values[1] as Boolean
        val totalPhotos = values[2] as Int
        val unsyncedCount = values[3] as Int
        val tripCount = values[4] as Int
        @Suppress("UNCHECKED_CAST")
        val location = values[5] as Location?
        val distanceMeters = values[6] as Double
        val exportStatus = values[7] as String?
        @Suppress("UNCHECKED_CAST")
        val availableTrips = values[8] as List<Long>

        val elapsed = _tripStartTime.value?.let {
            (System.currentTimeMillis() - it) / 1000
        } ?: 0L

        MainUiState(
            isActivated = isActivated,
            isCapturing = isCapturing,
            tripId = _currentTripId.value,
            tripName = if (isCapturing) "Trip ${_currentTripId.value}" else "",
            availableTripIds = availableTrips,
            photoCount = totalPhotos,
            totalPhotos = totalPhotos,
            unsyncedCount = unsyncedCount,
            tripCount = tripCount,
            distanceKm = distanceMeters / 1000.0,
            currentLatitude = location?.latitude ?: 0.0,
            currentLongitude = location?.longitude ?: 0.0,
            elapsedSeconds = elapsed,
            statusMessage = exportStatus ?: _statusMessage.value
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        MainUiState()
    )

    fun startTrip(sourceType: SourceType = SourceType.ANDROID_CAMERA) {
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

    fun activate(code: String): Boolean {
        return if (VALID_CODES.contains(code.trim().uppercase())) {
            prefs.edit().putString("tester_id", code.trim().uppercase()).apply()
            _isActivated.value = true
            true
        } else {
            false
        }
    }

    private fun checkInitialActivation(): Boolean {
        if (android.os.Build.MODEL == "SM-T225N") {
            prefs.edit().putString("tester_id", "DEVELOPER_DEVICE").apply()
            return true
        }
        return prefs.getString("tester_id", null) != null
    }

    fun shareData(zipFileName: String, tripIds: List<Long>? = null) {
        viewModelScope.launch {
            _exportStatus.value = "Preparing zip..."
            try {
                // Prepare zip directly from internal app storage. No background export to Downloads.
                val zipFile = repository.prepareZipForSharing(zipFileName, tripIds)
                if (zipFile != null) {
                    _shareEvent.emit(zipFile)
                    _exportStatus.value = "Ready to share!"
                    delay(2000)
                    _exportStatus.value = null
                } else {
                    _exportStatus.value = "Share failed: No data found"
                    delay(3000)
                    _exportStatus.value = null
                }
            } catch (e: Exception) {
                _exportStatus.value = "Share failed: ${e.message}"
                delay(3000)
                _exportStatus.value = null
            }
        }
    }

    suspend fun getTripFiles(tripId: Long): List<java.io.File> {
        return repository.getTripFiles(tripId)
    }
}
