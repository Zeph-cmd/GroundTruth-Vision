package com.roadvision.mvp.data

import com.roadvision.mvp.data.db.PhotoDao
import com.roadvision.mvp.data.db.PhotoEntity
import com.roadvision.mvp.data.db.TripDao
import com.roadvision.mvp.data.db.TripEntity
import com.roadvision.mvp.data.storage.ImageStorage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class CaptureRepository @Inject constructor(
    private val tripDao: TripDao,
    private val photoDao: PhotoDao,
    private val imageStorage: ImageStorage,
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context
) {
    fun observeActiveTrip(): Flow<TripEntity?> = tripDao.observeActiveTrip()

    fun observeTripCount(): Flow<Int> = tripDao.observeTripCount()

    fun observeUnsyncedCount(): Flow<Int> = photoDao.observeUnsyncedCount()

    fun observeTotalPhotoCount(): Flow<Int> = photoDao.observeTotalPhotoCount()

    fun observePhotoCountForTrip(tripId: Long): Flow<Int> =
        photoDao.observePhotoCountForTrip(tripId)

    suspend fun startTrip(name: String, sourceType: String = "ANDROID_CAMERA"): Long = withContext(Dispatchers.IO) {
        val existing = tripDao.getActiveTrip()
        if (existing != null) {
            endTrip(existing.id)
        }
        val trip = TripEntity(
            name = name,
            startTime = System.currentTimeMillis(),
            isActive = true,
            sourceType = sourceType
        )
        tripDao.insert(trip)
    }

    suspend fun endTrip(tripId: Long): Boolean = withContext(Dispatchers.IO) {
        val endTime = System.currentTimeMillis()
        tripDao.endTrip(tripId, endTime)

        val photos = photoDao.getPhotosForTrip(tripId)
        writeMetadataJson(tripId, endTime, photos)
        
        imageStorage.generateManifest(tripId)
    }

    suspend fun savePhotoWithVideo(
        tripId: Long,
        jpegBytes: ByteArray,
        videoFile: File,
        latitude: Double,
        longitude: Double,
        sourceType: String = "ANDROID_CAMERA"
    ): Long = withContext(Dispatchers.IO) {
        val imageIndex = imageStorage.getImageCount(tripId) + 1
        val framePath = imageStorage.saveImage(tripId, imageIndex, jpegBytes)
        val videoPath = imageStorage.saveVideo(tripId, imageIndex, videoFile)
        
        if (videoFile.exists()) videoFile.delete()

        val photo = PhotoEntity(
            tripId = tripId,
            filePath = framePath,
            videoPath = videoPath,
            latitude = latitude,
            longitude = longitude,
            timestamp = System.currentTimeMillis(),
            sourceType = sourceType
        )
        photoDao.insert(photo)
    }

    suspend fun updateTripDistance(tripId: Long, distanceKm: Double) = withContext(Dispatchers.IO) {
        tripDao.updateDistance(tripId, distanceKm)
    }

    suspend fun markAllAsSynced(): Int = withContext(Dispatchers.IO) {
        photoDao.markAllAsSynced()
    }

    suspend fun prepareZipForSharing(zipFileName: String, tripIds: List<Long>? = null): File? = withContext(Dispatchers.IO) {
        tripIds?.forEach { id ->
            imageStorage.generateManifest(id)
        }
        imageStorage.zipDataForSharing(zipFileName, tripIds)
    }

    suspend fun getAllTripIdsFromStorage(): List<Long> = withContext(Dispatchers.IO) {
        imageStorage.getAllTripIdsFromStorage()
    }

    suspend fun getTripFiles(tripId: Long): List<File> = withContext(Dispatchers.IO) {
        imageStorage.getTripFiles(tripId)
    }

    private suspend fun writeMetadataJson(tripId: Long, endTime: Long, photos: List<PhotoEntity>) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("roadvision_prefs", android.content.Context.MODE_PRIVATE)
        val testerId = prefs.getString("tester_id", "UNKNOWN")

        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        val photosArray = JSONArray()
        photos.forEach { photo ->
            photosArray.put(JSONObject().apply {
                put("file", photo.filePath.substringAfterLast("/"))
                put("video", photo.videoPath?.substringAfterLast("/") ?: "")
                put("latitude", photo.latitude)
                put("longitude", photo.longitude)
                put("timestamp", dateFormat.format(Date(photo.timestamp)))
                put("source", photo.sourceType)
            })
        }

        val tripSourceType = photos.firstOrNull()?.sourceType ?: "ANDROID_CAMERA"

        val metadata = JSONObject().apply {
            put("testerId", testerId)
            put("deviceModel", android.os.Build.MODEL)
            put("tripId", tripId)
            put("endTime", dateFormat.format(Date(endTime)))
            put("photoCount", photos.size)
            put("source", tripSourceType)
            put("photos", photosArray)
        }

        imageStorage.writeMetadata(tripId, metadata.toString(2))
    }
}
