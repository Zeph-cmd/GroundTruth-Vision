package com.groundtruth.vision.capture

import android.annotation.SuppressLint
import android.content.Context
import android.location.Location
import android.os.Looper
import android.util.Log
import com.google.android.gms.location.FusedLocationProviderClient
import com.google.android.gms.location.LocationCallback
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationResult
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LocationTracker @Inject constructor(
    @ApplicationContext private val context: Context
) {
    companion object {
        private const val TAG = "LocationTracker"
        private const val INTERVAL_MS = 5_000L
        private const val FASTEST_INTERVAL_MS = 2_000L
    }

    private val fusedClient: FusedLocationProviderClient =
        LocationServices.getFusedLocationProviderClient(context)

    private val _currentLocation = MutableStateFlow<Location?>(null)
    val currentLocation: StateFlow<Location?> = _currentLocation.asStateFlow()

    private val _totalDistanceMeters = MutableStateFlow(0.0)
    val totalDistanceMeters: StateFlow<Double> = _totalDistanceMeters.asStateFlow()

    private var previousLocation: Location? = null
    private var isTracking = false

    private val locationCallback = object : LocationCallback() {
        override fun onLocationResult(result: LocationResult) {
            val location = result.lastLocation ?: return
            _currentLocation.value = location

            // Calculate cumulative distance
            previousLocation?.let { prev ->
                val distance = prev.distanceTo(location)
                // Only add if movement is significant (> 2 meters) to filter GPS jitter
                if (distance > 2f) {
                    _totalDistanceMeters.value += distance
                }
            }
            previousLocation = location

            Log.d(TAG, "Location update: ${location.latitude}, ${location.longitude} | Total: ${_totalDistanceMeters.value}m")
        }
    }

    @SuppressLint("MissingPermission")
    fun startTracking() {
        if (isTracking) return

        previousLocation = null
        _totalDistanceMeters.value = 0.0

        val locationRequest = LocationRequest.Builder(Priority.PRIORITY_HIGH_ACCURACY, INTERVAL_MS)
            .setMinUpdateIntervalMillis(FASTEST_INTERVAL_MS)
            .build()

        fusedClient.requestLocationUpdates(
            locationRequest,
            locationCallback,
            Looper.getMainLooper()
        )

        isTracking = true
        Log.d(TAG, "Location tracking started")
    }

    @SuppressLint("MissingPermission")
    suspend fun getCurrentFreshLocation(): Location? = kotlinx.coroutines.suspendCancellableCoroutine { cont ->
        try {
            fusedClient.getCurrentLocation(Priority.PRIORITY_HIGH_ACCURACY, null)
                .addOnSuccessListener { loc ->
                    if (loc != null) {
                        _currentLocation.value = loc
                        if (cont.isActive) cont.resume(loc, null)
                    } else {
                        val fallback = currentLocation.value
                        if (cont.isActive) cont.resume(fallback, null)
                    }
                }
                .addOnFailureListener {
                    val fallback = currentLocation.value
                    if (cont.isActive) cont.resume(fallback, null)
                }
        } catch (e: Exception) {
            val fallback = currentLocation.value
            if (cont.isActive) cont.resume(fallback, null)
        }
    }

    fun stopTracking() {
        if (!isTracking) return
        fusedClient.removeLocationUpdates(locationCallback)
        isTracking = false
        Log.d(TAG, "Location tracking stopped")
    }

    fun reset() {
        _totalDistanceMeters.value = 0.0
        previousLocation = null
        _currentLocation.value = null
    }
}
