# GroundTruth Vision

A road intelligence data collection Android app. Captures geotagged road images automatically by selecting best frames while driving or walking, storing everything locally on the device.

## Features

- **Automatic image capture** by selecting best frames using CameraX (back camera)
- **GPS tracking** via FusedLocationProviderClient with 5-second updates
- **Foreground service** — continues capturing even when app is minimized
- **Room database** for trip and photo metadata
- **Local file storage** with per-trip folders and metadata.json
- **Offline-first** — no internet required

## Tech Stack

- Kotlin + Jetpack Compose (Material 3)
- CameraX (headless image capture)
- Room Database (trips + photos)
- Hilt (dependency injection)
- Google Play Services Location
- Foreground Service with notification

## Project Structure

```
app/src/main/java/com/groundtruth/vision/
├── MainActivity.kt              (UI + permissions)
├── GroundTruthApp.kt             (Hilt Application)
├── capture/
│   ├── CaptureService.kt       (Foreground service)
│   ├── CameraManager.kt        (CameraX auto-capture)
│   └── LocationTracker.kt      (GPS tracking)
├── source/
│   ├── SourceType.kt           (Source enumeration)
│   ├── CaptureSource.kt        (Source abstraction interface)
│   ├── CapturedMedia.kt        (Unified media package)
│   ├── CaptureContext.kt       (Lifecycle-aware context)
│   ├── AndroidCameraSource.kt  (Primary: Android camera)
│   ├── CameraImportAdapter.kt  (Future: external camera)
│   ├── DroneImportAdapter.kt   (Future: drone footage)
│   ├── ExternalUploadAdapter.kt(Future: external uploads)
│   └── CaptureSourceManager.kt (Source lifecycle + routing)
├── data/
│   ├── CaptureRepository.kt    (Data layer)
│   ├── db/
│   │   ├── GroundTruthDatabase.kt
│   │   ├── TripEntity.kt
│   │   ├── TripDao.kt
│   │   ├── PhotoEntity.kt
│   │   └── PhotoDao.kt
│   └── storage/
│       └── ImageStorage.kt     (File I/O)
├── di/
│   └── DatabaseModule.kt       (Hilt modules)
└── ui/
    ├── GroundTruthViewModel.kt
    └── theme/
```

## File Storage (on device)

```
<app-external-files>/GroundTruth/Trips/
├── Trip_1/
│   ├── image0001.jpg
│   ├── image0002.jpg
│   └── metadata.json
├── Trip_2/
│   └── ...
```

## Prerequisites

- Physical Android device with Android 8.0+ (API 26+)
- Device must have a camera and GPS

## How to Test Outdoors

1. Install the APK on your phone
2. Grant all permissions when prompted (Camera, Location, Notifications)
3. Tap **Start Trip**
4. Walk or drive — the app captures the best frames
5. Watch the photo count and GPS coordinates update in real-time
6. Tap **End Trip** when done
7. Check your trip data in the device files: `Android/data/com.groundtruth.vision/files/GroundTruth/Trips/`
