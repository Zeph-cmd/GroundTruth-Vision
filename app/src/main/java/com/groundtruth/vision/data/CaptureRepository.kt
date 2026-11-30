package com.groundtruth.vision.data

import com.groundtruth.vision.data.db.PhotoDao
import com.groundtruth.vision.data.db.PhotoEntity
import com.groundtruth.vision.data.db.TripDao
import com.groundtruth.vision.data.db.TripEntity
import com.groundtruth.vision.data.storage.ImageStorage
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

    fun observeActiveManualBatch(): Flow<TripEntity?> = tripDao.observeActiveManualBatch()

    suspend fun getActiveManualBatch(): TripEntity? = withContext(Dispatchers.IO) {
        tripDao.getActiveManualBatch()
    }

    suspend fun getActiveTrip(): TripEntity? = withContext(Dispatchers.IO) {
        tripDao.getActiveTrip()
    }

    fun observeTripCount(): Flow<Int> = tripDao.observeTripMetricCount()

    fun observeManualBatchCount(): Flow<Int> = tripDao.observeManualBatchCount()

    fun observeUnsyncedCount(): Flow<Int> = photoDao.observeUnsyncedTripCount()

    fun observeUnsyncedManualCount(): Flow<Int> = photoDao.observeUnsyncedManualCount()

    fun observeTotalPhotoCount(): Flow<Int> = photoDao.observeTotalTripPhotoCount()

    fun observeManualPhotoCount(): Flow<Int> = photoDao.observeManualPhotoCount()

    fun observePhotoCountForTrip(tripId: Long): Flow<Int> =
        photoDao.observePhotoCountForTrip(tripId)

    suspend fun startTrip(name: String, sourceType: String = "ANDROID_CAMERA"): Long = withContext(Dispatchers.IO) {
        val isManual = sourceType == "EXTERNAL_UPLOAD"
        val existing = if (isManual) tripDao.getActiveManualBatch() else tripDao.getActiveTrip()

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
        val trip = tripDao.getTripById(tripId)
        val isManual = trip?.sourceType == "EXTERNAL_UPLOAD"
        val endTime = System.currentTimeMillis()
        tripDao.endTrip(tripId, endTime)

        val photos = photoDao.getPhotosForTrip(tripId)
        writeMetadataJson(tripId, endTime, photos, isManual)
        
        imageStorage.generateManifest(tripId, isManual)
    }

    suspend fun savePhotoWithVideo(
        tripId: Long,
        jpegBytes: ByteArray,
        videoFile: File,
        fullVideoFile: File? = null,
        latitude: Double? = null,
        longitude: Double? = null,
        accuracy: Float? = null,
        isManual: Boolean = false,
        sourceType: String = "ANDROID_CAMERA"
    ): Long = withContext(Dispatchers.IO) {
        val imageIndex = imageStorage.getImageCount(tripId, isManual) + 1
        val framePath = imageStorage.saveImage(tripId, imageIndex, jpegBytes, isManual)
        val videoPath = if (!isManual && videoFile.exists()) imageStorage.saveVideo(tripId, imageIndex, videoFile, isManual) else null
        val videoFullPath = if (!isManual && fullVideoFile != null && fullVideoFile.exists()) imageStorage.saveFullVideo(tripId, imageIndex, fullVideoFile, isManual) else null
        
        if (videoFile.exists()) videoFile.delete()
        if (fullVideoFile != null && fullVideoFile.exists()) fullVideoFile.delete()

        val photo = PhotoEntity(
            tripId = tripId,
            filePath = framePath,
            videoPath = videoPath,
            videoFullPath = videoFullPath,
            latitude = latitude,
            longitude = longitude,
            accuracy = accuracy,
            timestamp = System.currentTimeMillis(),
            isManual = isManual,
            sourceType = sourceType
        )
        photoDao.insert(photo)
    }

    suspend fun updateTripDistance(tripId: Long, distanceKm: Double) = withContext(Dispatchers.IO) {
        tripDao.updateDistance(tripId, distanceKm)
    }

    suspend fun markAllAsSynced(): Int = withContext(Dispatchers.IO) {
        photoDao.markAllTripAsSynced()
    }

    suspend fun markAllManualAsSynced(): Int = withContext(Dispatchers.IO) {
        photoDao.markAllManualAsSynced()
    }

    suspend fun prepareZipForSharing(
        zipFileName: String,
        tripIds: List<Long>? = null,
        quality: com.groundtruth.vision.data.storage.TransferQuality = com.groundtruth.vision.data.storage.TransferQuality.ORIGINAL,
        onProgress: ((Float, String) -> Unit)? = null
    ): File? = withContext(Dispatchers.IO) {
        val idsToExport = tripIds ?: (getAllTripIdsFromStorage() + getAllManualBatchIdsFromStorage())
        idsToExport.forEach { id ->
            val trip = tripDao.getTripById(id)
            val isManual = trip?.sourceType == "EXTERNAL_UPLOAD"
            val photos = photoDao.getPhotosForTrip(id)
            val endTime = trip?.endTime ?: System.currentTimeMillis()
            writeMetadataJson(id, endTime, photos, isManual)
            imageStorage.generateManifest(id, isManual)
        }
        com.groundtruth.vision.data.storage.PackageExporter(context, imageStorage)
            .exportPackage(zipFileName, tripIds, quality, onProgress)
    }

    suspend fun getAllTripIdsFromStorage(): List<Long> = withContext(Dispatchers.IO) {
        imageStorage.getAllTripIdsFromStorage()
    }

    suspend fun getAllManualBatchIdsFromStorage(): List<Long> = withContext(Dispatchers.IO) {
        imageStorage.getAllManualBatchIdsFromStorage()
    }

    suspend fun getTripFiles(tripId: Long, isManual: Boolean = false): List<File> = withContext(Dispatchers.IO) {
        imageStorage.getTripFiles(tripId, isManual)
    }

    suspend fun getImageCount(tripId: Long, isManual: Boolean = false): Int = withContext(Dispatchers.IO) {
        imageStorage.getImageCount(tripId, isManual)
    }

    suspend fun getTripFolderSize(tripId: Long, isManual: Boolean = false): Long = withContext(Dispatchers.IO) {
        imageStorage.getTripFolderSize(tripId, isManual)
    }

    private suspend fun writeMetadataJson(tripId: Long, endTime: Long, photos: List<PhotoEntity>, isManual: Boolean = false) = withContext(Dispatchers.IO) {
        val prefs = context.getSharedPreferences("groundtruth_prefs", android.content.Context.MODE_PRIVATE)
        val testerId = prefs.getString("tester_id", "UNKNOWN")
        val trip = tripDao.getTripById(tripId)
        val tripName = trip?.name ?: if (isManual) "Manual_Batch_$tripId" else "Trip_$tripId"

        val dateFormat = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US)
        val photosArray = JSONArray()
        photos.forEach { photo ->
            photosArray.put(JSONObject().apply {
                put("file", photo.filePath.substringAfterLast("/"))
                put("video", photo.videoPath?.substringAfterLast("/") ?: "")
                put("video_full", photo.videoFullPath?.substringAfterLast("/") ?: "")
                if (photo.latitude != null && photo.longitude != null) {
                    put("latitude", photo.latitude)
                    put("longitude", photo.longitude)
                    photo.accuracy?.let { put("accuracy", it) }
                } else {
                    put("latitude", JSONObject.NULL)
                    put("longitude", JSONObject.NULL)
                }
                put("timestamp", dateFormat.format(Date(photo.timestamp)))
                put("source", photo.sourceType)
            })
        }

        val tripSourceType = photos.firstOrNull()?.sourceType ?: "ANDROID_CAMERA"

        val metadata = JSONObject().apply {
            put("testerId", testerId)
            put("deviceModel", android.os.Build.MODEL)
            put("tripId", tripId)
            put("tripName", tripName)
            put("endTime", dateFormat.format(Date(endTime)))
            put("photoCount", photos.size)
            put("source", tripSourceType)
            put("photos", photosArray)
        }

        imageStorage.writeMetadata(tripId, metadata.toString(2), isManual)
    }
}
