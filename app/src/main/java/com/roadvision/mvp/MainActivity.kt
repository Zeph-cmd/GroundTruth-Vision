package com.roadvision.mvp

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.roadvision.mvp.ui.MainUiState
import com.roadvision.mvp.ui.RoadVisionViewModel
import com.roadvision.mvp.ui.theme.RoadVisionTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import java.io.File

@AndroidEntryPoint
class MainActivity : ComponentActivity() {

    private var permissionsGranted by mutableStateOf(false)

    private val permissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
            permissionsGranted = result.values.all { it }
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        permissionsGranted = hasRequiredPermissions()

        setContent {
            RoadVisionTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val viewModel: RoadVisionViewModel = hiltViewModel()
                    val state by viewModel.uiState.collectAsStateWithLifecycle()

                    if (!state.isActivated) {
                        ActivationScreen(onActivate = { code -> viewModel.activate(code) })
                    } else if (permissionsGranted) {
                        MainScreen(viewModel)
                    } else {
                        PermissionScreen(onRequestPermissions = { requestPermissions() })
                    }
                }
            }
        }
    }

    private fun hasRequiredPermissions(): Boolean {
        val camera = ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA)
        val location = ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION)
        return camera == PackageManager.PERMISSION_GRANTED &&
                location == PackageManager.PERMISSION_GRANTED
    }

    private fun requestPermissions() {
        val permissions = buildList {
            add(Manifest.permission.CAMERA)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(permissions)
    }
}

@Composable
private fun ActivationScreen(onActivate: (String) -> Boolean) {
    var code by remember { mutableStateOf("") }
    var showError by remember { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.Sync,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "Welcome to RoadVision",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Please enter your access code to activate the app.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(32.dp))
        
        OutlinedTextField(
            value = code,
            onValueChange = { 
                code = it
                showError = false 
            },
            label = { Text("Access Code") },
            placeholder = { Text("RV-XXXX-XX") },
            modifier = Modifier.fillMaxWidth(),
            isError = showError,
            singleLine = true
        )
        
        if (showError) {
            Text(
                "Invalid access code. Please try again.",
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 4.dp)
            )
        }
        
        Spacer(modifier = Modifier.height(24.dp))
        
        Button(
            onClick = {
                val success = onActivate(code)
                if (!success) {
                    showError = true
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp)
        ) {
            Text("Activate App")
        }
        
        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "Device ID: ${android.os.Build.MODEL}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
        )
    }
}

@Composable
private fun PermissionScreen(onRequestPermissions: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Default.CameraAlt,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(modifier = Modifier.height(24.dp))
        Text(
            "RoadVision",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            "Camera and Location permissions are required to capture road images with GPS coordinates.",
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(32.dp))
        Button(onClick = onRequestPermissions) {
            Text("Grant Permissions")
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MainScreen(viewModel: RoadVisionViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current
    var showShareOptions by remember { mutableStateOf(false) }
    var showTripSelection by remember { mutableStateOf(false) }
    var showNamingDialog by remember { mutableStateOf(false) }
    var showViewTripsDialog by remember { mutableStateOf(false) }
    var selectedTripIdsForNaming by remember { mutableStateOf<List<Long>?>(null) }
    
    var viewTripFiles by remember { mutableStateOf<List<File>?>(null) }
    var viewingTripId by remember { mutableStateOf<Long?>(null) }

    LaunchedEffect(viewModel.shareEvent) {
        viewModel.shareEvent.collectLatest { file ->
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share Trip Data"))
        }
    }

    if (showShareOptions) {
        AlertDialog(
            onDismissRequest = { showShareOptions = false },
            title = { Text("Share Trip Data") },
            text = { Text("Do you want to share all collected data or select specific trips?") },
            confirmButton = {
                TextButton(onClick = {
                    showShareOptions = false
                    selectedTripIdsForNaming = null
                    showNamingDialog = true
                }) {
                    Text("Share All")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showShareOptions = false
                    showTripSelection = true
                }) {
                    Text("Select Trips")
                }
            }
        )
    }

    if (showNamingDialog) {
        var zipName by remember { mutableStateOf("RoadVision_Export_${System.currentTimeMillis() / 1000}") }
        
        AlertDialog(
            onDismissRequest = { showNamingDialog = false },
            title = { Text("Name Your Export") },
            text = {
                Column {
                    Text("Enter a name for the .rvtrip file:")
                    Spacer(modifier = Modifier.height(8.dp))
                    OutlinedTextField(
                        value = zipName,
                        onValueChange = { zipName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showNamingDialog = false
                        viewModel.shareData(zipName, selectedTripIdsForNaming)
                    },
                    enabled = zipName.isNotBlank()
                ) {
                    Text("Share")
                }
            },
            dismissButton = {
                TextButton(onClick = { showNamingDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showTripSelection) {
        val selectedTrips = remember { mutableStateListOf<Long>() }
        AlertDialog(
            onDismissRequest = { showTripSelection = false },
            title = { Text("Select Trips to Share") },
            text = {
                Box(modifier = Modifier.height(300.dp).fillMaxWidth()) {
                    if (state.availableTripIds.isEmpty()) {
                        Text("No trips found in storage.", modifier = Modifier.align(Alignment.Center))
                    } else {
                        LazyColumn {
                            items(state.availableTripIds) { tripId ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (selectedTrips.contains(tripId)) selectedTrips.remove(tripId) 
                                            else selectedTrips.add(tripId)
                                        }
                                        .padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(
                                        checked = selectedTrips.contains(tripId),
                                        onCheckedChange = {
                                            if (it) selectedTrips.add(tripId) else selectedTrips.remove(tripId)
                                        }
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Trip $tripId")
                                }
                                HorizontalDivider()
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showTripSelection = false
                        if (selectedTrips.isNotEmpty()) {
                            selectedTripIdsForNaming = selectedTrips.toList()
                            showNamingDialog = true
                        }
                    },
                    enabled = selectedTrips.isNotEmpty()
                ) {
                    Text("Next")
                }
            },
            dismissButton = {
                TextButton(onClick = { showTripSelection = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    if (showViewTripsDialog) {
        AlertDialog(
            onDismissRequest = { 
                showViewTripsDialog = false
                viewingTripId = null
                viewTripFiles = null
            },
            title = { Text(if (viewingTripId == null) "Recorded Trips" else "Files in Trip $viewingTripId") },
            text = {
                Box(modifier = Modifier.height(400.dp).fillMaxWidth()) {
                    if (viewingTripId == null) {
                        if (state.availableTripIds.isEmpty()) {
                            Text("No trips recorded yet.", modifier = Modifier.align(Alignment.Center))
                        } else {
                            LazyColumn {
                                items(state.availableTripIds) { tripId ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable {
                                                viewingTripId = tripId
                                                androidx.compose.runtime.snapshots.Snapshot.withoutReadObservation {
                                                    // This is a quick way to launch a coroutine in compose to fetch files
                                                }
                                            }
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Text("Trip $tripId", style = MaterialTheme.typography.bodyLarge)
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    } else {
                        // Trip contents view
                        LaunchedEffect(viewingTripId) {
                            viewingTripId?.let { viewTripFiles = viewModel.getTripFiles(it) }
                        }
                        
                        Column {
                            TextButton(onClick = { 
                                viewingTripId = null
                                viewTripFiles = null
                            }) {
                                Text("< Back to Trips")
                            }
                            if (viewTripFiles == null) {
                                Text("Loading files...", modifier = Modifier.padding(16.dp))
                            } else {
                                LazyColumn {
                                    items(viewTripFiles!!) { file ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            val icon = if (file.extension == "mp4") Icons.Default.Sync else Icons.Default.CameraAlt
                                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Column {
                                                Text(file.name, style = MaterialTheme.typography.bodySmall)
                                                Text("${file.length() / 1024} KB", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                            }
                                        }
                                        HorizontalDivider(alpha = 0.5f)
                                    }
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { 
                    showViewTripsDialog = false
                    viewingTripId = null
                    viewTripFiles = null
                }) {
                    Text("Close")
                }
            }
        )
    }

    var elapsedSeconds by remember { mutableLongStateOf(0L) }
    LaunchedEffect(state.isCapturing) {
        if (state.isCapturing) {
            while (true) {
                elapsedSeconds = state.elapsedSeconds
                delay(1000)
            }
        } else {
            elapsedSeconds = 0
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("RoadVision", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            )
        }
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            StatusCard(state)
            GpsCard(state)
            MetricsCard(state)
            ActionButtons(
                isCapturing = state.isCapturing,
                onStart = { viewModel.startTrip() },
                onEnd = { viewModel.endTrip() },
                onSync = { viewModel.syncNow() },
                onViewTrips = { 
                    viewModel.updateAvailableTrips()
                    showViewTripsDialog = true 
                },
                onShare = { showShareOptions = true }
            )
        }
    }
}

@Composable
private fun StatusCard(state: MainUiState) {
    val isConflict = state.statusMessage.startsWith("Conflict")
    val containerColor = when {
        state.isCapturing -> Color(0xFF16A34A)
        isConflict -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val contentColor = if (state.isCapturing || isConflict) Color.White else MaterialTheme.colorScheme.onSurfaceVariant

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(modifier = Modifier.size(12.dp).clip(CircleShape).background(if (state.isCapturing || isConflict) Color.White else Color(0xFF94A3B8)))
            Column {
                Text(
                    when {
                        state.isCapturing -> "CAPTURING"
                        isConflict -> "CONFLICT"
                        else -> "IDLE"
                    },
                    fontWeight = FontWeight.Bold, fontSize = 18.sp, color = contentColor
                )
                Text(state.statusMessage, color = contentColor.copy(alpha = 0.9f))
                if (state.isCapturing) {
                    Text(formatElapsed(state.elapsedSeconds), color = contentColor.copy(alpha = 0.9f), fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun GpsCard(state: MainUiState) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.LocationOn, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(modifier = Modifier.width(8.dp))
                Text("GPS Coordinates", fontWeight = FontWeight.Bold)
            }
            if (state.currentLatitude != 0.0 || state.currentLongitude != 0.0) {
                Text("Lat: ${String.format("%.6f", state.currentLatitude)}", style = MaterialTheme.typography.bodyLarge, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Text("Lng: ${String.format("%.6f", state.currentLongitude)}", style = MaterialTheme.typography.bodyLarge, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace)
                Text("Distance: ${String.format("%.2f", state.distanceKm)} km", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Text("Waiting for GPS fix...", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MetricsCard(state: MainUiState) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Text("Metrics", fontWeight = FontWeight.Bold)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MetricItem(Icons.Default.CameraAlt, "${state.photoCount}", "Photos")
                MetricItem(Icons.Default.Sync, "${state.unsyncedCount}", "Queued")
                MetricItem(Icons.Default.CloudDone, "${state.tripCount}", "Trips")
            }
        }
    }
}

@Composable
private fun MetricItem(icon: ImageVector, value: String, label: String) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(modifier = Modifier.height(4.dp))
        Text(value, fontWeight = FontWeight.Bold, fontSize = 20.sp)
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ActionButtons(
    isCapturing: Boolean,
    onStart: () -> Unit,
    onEnd: () -> Unit,
    onSync: () -> Unit,
    onViewTrips: () -> Unit,
    onShare: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!isCapturing) {
            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
            ) {
                Icon(Icons.Default.PlayArrow, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Start Trip", fontSize = 16.sp)
            }
        } else {
            Button(
                onClick = onEnd,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
            ) {
                Icon(Icons.Default.Stop, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("End Trip", fontSize = 16.sp)
            }
        }

        OutlinedButton(onClick = onSync, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Icon(Icons.Default.Sync, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Sync Now (Mark as Uploaded)")
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onViewTrips,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Icon(Icons.Default.FolderOpen, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("View Trips")
            }

            Button(
                onClick = onShare,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
            ) {
                Icon(Icons.Default.Share, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Share")
            }
        }
    }
}

private fun formatElapsed(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
