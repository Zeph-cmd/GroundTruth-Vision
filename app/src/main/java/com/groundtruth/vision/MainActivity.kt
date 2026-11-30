package com.groundtruth.vision

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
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
import androidx.compose.material.icons.filled.CloudUpload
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
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.groundtruth.vision.data.storage.TransferQuality
import com.groundtruth.vision.license.TripRelayClient
import com.groundtruth.vision.ui.GroundTruthViewModel
import com.groundtruth.vision.ui.MainUiState
import com.groundtruth.vision.ui.theme.GroundTruthTheme
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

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
            GroundTruthTheme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background
                ) {
                    val viewModel: GroundTruthViewModel = hiltViewModel()
                    val state by viewModel.uiState.collectAsStateWithLifecycle()
                    val lifecycleOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current

                    LaunchedEffect(Unit) {
                        viewModel.updateAvailableTrips()
                        viewModel.checkRelayStatus()
                    }

                    if (!state.isActivated) {
                        ActivationScreen(
                            message = state.licenseMessage,
                            onActivate = { code, onResult -> viewModel.activate(code, onResult) }
                        )
                    } else if (permissionsGranted) {
                        MainScreen(viewModel, lifecycleOwner)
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
private fun ActivationScreen(
    message: String,
    onActivate: (String, (Boolean, String) -> Unit) -> Unit
) {
    var code by remember { mutableStateOf("") }
    var isLoading by remember { mutableStateOf(false) }
    var feedback by remember { mutableStateOf(message) }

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
            "GroundTruth Vision",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            feedback,
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        Spacer(modifier = Modifier.height(32.dp))

        OutlinedTextField(
            value = code,
            onValueChange = { code = it },
            label = { Text("Activation Code") },
            placeholder = { Text("GT-30D-XXXX-...") },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true
        )

        Spacer(modifier = Modifier.height(24.dp))

        Button(
            onClick = {
                isLoading = true
                onActivate(code) { success, msg ->
                    isLoading = false
                    feedback = msg
                }
            },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            enabled = !isLoading && code.isNotBlank()
        ) {
            Text(if (isLoading) "Activating..." else "Activate App")
        }

        Spacer(modifier = Modifier.height(16.dp))
        Text(
            "Device Model: ${android.os.Build.MODEL}",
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
            "GroundTruth Vision",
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
private fun MainScreen(
    viewModel: GroundTruthViewModel,
    lifecycleOwner: androidx.lifecycle.LifecycleOwner
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val context = androidx.compose.ui.platform.LocalContext.current

    var showShareTypeDialog by remember { mutableStateOf(false) }
    var isCloudUploadMode by remember { mutableStateOf(false) }
    var selectedShareTypeIsManual by remember { mutableStateOf(false) }
    var showShareOptions by remember { mutableStateOf(false) }
    var showTripSelection by remember { mutableStateOf(false) }
    var showExportQualityDialog by remember { mutableStateOf(false) }
    var showConnectCloudSharingDialog by remember { mutableStateOf(false) }

    var selectedTripIdsForExport by remember { mutableStateOf<List<Long>?>(null) }
    var selectedQuality by remember { mutableStateOf(TransferQuality.ORIGINAL) }

    var showViewTripsDialog by remember { mutableStateOf(false) }
    var isViewingManualBatches by remember { mutableStateOf(false) }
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
            context.startActivity(Intent.createChooser(intent, "Share Trip Data Package"))
        }
    }

    // Step 1: Choose data type (Trips vs Batches)
    if (showShareTypeDialog) {
        AlertDialog(
            onDismissRequest = { showShareTypeDialog = false },
            title = { Text(if (isCloudUploadMode) "Upload to Cloud Relay" else "Export & Share Package") },
            text = { Text("Select the type of data you want to ${if (isCloudUploadMode) "upload" else "export"}.") },
            confirmButton = {
                TextButton(onClick = {
                    showShareTypeDialog = false
                    selectedShareTypeIsManual = false
                    showShareOptions = true
                }) {
                    Text("Recorded Trips")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showShareTypeDialog = false
                    selectedShareTypeIsManual = true
                    showShareOptions = true
                }) {
                    Text("Manual Batches")
                }
            }
        )
    }

    // Step 2: Choose all vs select specific
    if (showShareOptions) {
        AlertDialog(
            onDismissRequest = { showShareOptions = false },
            title = { Text("Select ${if (selectedShareTypeIsManual) "Manual Batches" else "Trip Data"}") },
            text = { Text("Do you want to include all ${if (selectedShareTypeIsManual) "batches" else "trips"} or pick specific ones?") },
            confirmButton = {
                TextButton(onClick = {
                    showShareOptions = false
                    selectedTripIdsForExport = null
                    showExportQualityDialog = true
                }) {
                    Text(if (isCloudUploadMode) "Upload All" else "Export All")
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    showShareOptions = false
                    showTripSelection = true
                }) {
                    Text("Select Items")
                }
            }
        )
    }

    // Step 3: Selection list with individual item total sizes
    if (showTripSelection) {
        val selectedTrips = remember { mutableStateListOf<Long>() }
        val idsToSelectFrom = if (selectedShareTypeIsManual) state.availableManualBatchIds else state.availableTripIds
        var tripSizes by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }

        LaunchedEffect(idsToSelectFrom) {
            val sizes = mutableMapOf<Long, Long>()
            withContext(Dispatchers.IO) {
                idsToSelectFrom.forEach { id ->
                    sizes[id] = viewModel.getTripFolderSize(id, selectedShareTypeIsManual)
                }
            }
            tripSizes = sizes
        }

        AlertDialog(
            onDismissRequest = { showTripSelection = false },
            title = { Text("Select ${if (selectedShareTypeIsManual) "Batches" else "Trips"}") },
            text = {
                Box(modifier = Modifier.height(280.dp).fillMaxWidth()) {
                    if (idsToSelectFrom.isEmpty()) {
                        Text("No items found in storage.", modifier = Modifier.align(Alignment.Center))
                    } else {
                        LazyColumn {
                            items(idsToSelectFrom) { tripId ->
                                val sizeBytes = tripSizes[tripId] ?: 0L
                                val formattedSize = formatDisplayFileSize(sizeBytes)
                                val isOverLimit = isCloudUploadMode && sizeBytes > TripRelayClient.MAX_CLOUD_UPLOAD_BYTES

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
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("${if (selectedShareTypeIsManual) "Batch" else "Trip"} $tripId", fontWeight = FontWeight.Medium)
                                        Text(
                                            "Total Size: $formattedSize${if (isOverLimit) " (Exceeds 50 MB limit - use Mild/Strong optimization)" else ""}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (isOverLimit) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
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
                            selectedTripIdsForExport = selectedTrips.toList()
                            showExportQualityDialog = true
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

    // Step 4: Quality Selection & Action
    if (showExportQualityDialog) {
        var zipName by remember { mutableStateOf("GroundTruth_Export_${System.currentTimeMillis() / 1000}") }

        AlertDialog(
            onDismissRequest = { showExportQualityDialog = false },
            title = { Text(if (isCloudUploadMode) "Cloud Upload Quality" else "Export Package Quality") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text("Package Name:", fontWeight = FontWeight.Medium)
                    OutlinedTextField(
                        value = zipName,
                        onValueChange = { zipName = it },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )

                    HorizontalDivider()
                    Text("Select Photo Quality:", fontWeight = FontWeight.Bold)

                    TransferQuality.values().forEach { quality ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selectedQuality = quality }
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = (selectedQuality == quality),
                                onClick = { selectedQuality = quality }
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Column {
                                Text(quality.displayName, fontWeight = FontWeight.Bold)
                                Text(
                                    quality.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                quality.warningNote?.let { warning ->
                                    Text(
                                        warning,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.padding(top = 2.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        showExportQualityDialog = false
                        if (isCloudUploadMode) {
                            viewModel.uploadToCloudRelay(zipName, selectedTripIdsForExport, selectedShareTypeIsManual, selectedQuality)
                        } else {
                            viewModel.shareData(zipName, selectedTripIdsForExport, selectedShareTypeIsManual, selectedQuality)
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = if (isCloudUploadMode) Color(0xFF16A34A) else MaterialTheme.colorScheme.primary
                    ),
                    enabled = zipName.isNotBlank() && !state.isUploadingCloud
                ) {
                    Icon(
                        if (isCloudUploadMode) Icons.Default.CloudUpload else Icons.Default.Share,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isCloudUploadMode) "Upload to Cloud Relay" else "Export / Share Package")
                }
            },
            dismissButton = {
                TextButton(onClick = { showExportQualityDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // One-time "Connect Cloud Sharing" dialog
    if (showConnectCloudSharingDialog) {
        var codeInput by remember { mutableStateOf("") }
        var isConnecting by remember { mutableStateOf(false) }
        var errorMessage by remember { mutableStateOf<String?>(null) }

        AlertDialog(
            onDismissRequest = { showConnectCloudSharingDialog = false },
            title = { Text("Connect Cloud Sharing") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Enter your paid activation code to connect this device to Cloud Relay:")
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it },
                        label = { Text("Activation Code") },
                        placeholder = { Text("GT-CLOUD-E5D3-...") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    errorMessage?.let { err ->
                        Text(
                            err,
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        isConnecting = true
                        errorMessage = null
                        viewModel.connectCloudSharing(codeInput) { success, msg ->
                            isConnecting = false
                            if (success) {
                                showConnectCloudSharingDialog = false
                                isCloudUploadMode = true
                                showShareTypeDialog = true
                            } else {
                                errorMessage = msg
                            }
                        }
                    },
                    enabled = codeInput.isNotBlank() && !isConnecting
                ) {
                    Text(if (isConnecting) "Connecting..." else "Connect Phone")
                }
            },
            dismissButton = {
                TextButton(onClick = { showConnectCloudSharingDialog = false }) {
                    Text("Cancel")
                }
            }
        )
    }

    // Cloud upload progress overlay dialog with prominent red Cancel Upload button
    if (state.isUploadingCloud) {
        AlertDialog(
            onDismissRequest = { viewModel.cancelCloudUpload() },
            title = { Text("Uploading to Cloud Relay", fontWeight = FontWeight.Bold) },
            text = {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Text(
                        state.cloudUploadStatus ?: "Preparing package…",
                        style = MaterialTheme.typography.bodyMedium
                    )
                    LinearProgressIndicator(
                        progress = { state.cloudUploadProgress },
                        modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp))
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Button(
                        onClick = { viewModel.cancelCloudUpload() },
                        colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Default.Stop, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Cancel Upload")
                    }
                }
            },
            confirmButton = {},
            dismissButton = null
        )
    }

    // Trip inspector dialog showing size for each trip
    if (showViewTripsDialog) {
        var tripSizes by remember { mutableStateOf<Map<Long, Long>>(emptyMap()) }
        val ids = if (isViewingManualBatches) state.availableManualBatchIds else state.availableTripIds

        LaunchedEffect(ids) {
            val sizes = mutableMapOf<Long, Long>()
            withContext(Dispatchers.IO) {
                ids.forEach { id ->
                    sizes[id] = viewModel.getTripFolderSize(id, isViewingManualBatches)
                }
            }
            tripSizes = sizes
        }

        AlertDialog(
            onDismissRequest = {
                showViewTripsDialog = false
                viewingTripId = null
                viewTripFiles = null
                isViewingManualBatches = false
            },
            title = {
                val baseTitle = if (isViewingManualBatches) "Manual Batches" else "Recorded Trips"
                Text(if (viewingTripId == null) baseTitle else "Files in $viewingTripId")
            },
            text = {
                Box(modifier = Modifier.height(380.dp).fillMaxWidth()) {
                    if (viewingTripId == null) {
                        if (ids.isEmpty()) {
                            Text("No ${if (isViewingManualBatches) "batches" else "trips"} recorded yet.", modifier = Modifier.align(Alignment.Center))
                        } else {
                            LazyColumn {
                                items(ids) { tripId ->
                                    val sizeBytes = tripSizes[tripId] ?: 0L
                                    val formattedSize = formatDisplayFileSize(sizeBytes)

                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clickable { viewingTripId = tripId }
                                            .padding(16.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Default.FolderOpen, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                        Spacer(modifier = Modifier.width(12.dp))
                                        Column {
                                            Text("${if (isViewingManualBatches) "Batch" else "Trip"} $tripId", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                                            Text("Total Size: $formattedSize", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                        }
                                    }
                                    HorizontalDivider()
                                }
                            }
                        }
                    } else {
                        LaunchedEffect(viewingTripId) {
                            viewingTripId?.let {
                                viewTripFiles = viewModel.getTripFiles(it, isViewingManualBatches).filter { file -> file.extension != "mp4" && file.extension != "json" }
                            }
                        }

                        Column {
                            TextButton(onClick = {
                                viewingTripId = null
                                viewTripFiles = null
                            }) {
                                Text("< Back")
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
                                            FilePreview(file)
                                            Spacer(modifier = Modifier.width(12.dp))
                                            Column {
                                                Text(file.name, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium)
                                                Text("${file.length() / 1024} KB", style = MaterialTheme.typography.labelSmall, color = Color.Gray)
                                            }
                                        }
                                        HorizontalDivider()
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
                    isViewingManualBatches = false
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
                title = { Text("GroundTruth Vision", fontWeight = FontWeight.Bold) },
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
            LicenseCard(state)
            StatusCard(state)
            GpsCard(state)
            MetricsCard(state, onSync = { viewModel.syncNow() })
            ManualVaultCard(
                state = state,
                onSync = { viewModel.syncManualNow() },
                onNewBatch = { viewModel.startNewManualBatch() }
            )
            ActionButtons(
                isCapturing = state.isCapturing,
                onStart = { viewModel.startTrip() },
                onEnd = { viewModel.endTrip() },
                onTakePhoto = { viewModel.takeManualPhoto(lifecycleOwner) },
                onViewTrips = {
                    viewModel.updateAvailableTrips()
                    isViewingManualBatches = false
                    showViewTripsDialog = true
                },
                onViewManualBatches = {
                    viewModel.updateAvailableTrips()
                    isViewingManualBatches = true
                    showViewTripsDialog = true
                },
                onShare = {
                    isCloudUploadMode = false
                    showShareTypeDialog = true
                },
                onUploadCloud = {
                    viewModel.checkRelayStatus()
                    if (!state.hasCloudSharingCredential) {
                        showConnectCloudSharingDialog = true
                    } else {
                        isCloudUploadMode = true
                        showShareTypeDialog = true
                    }
                }
            )
        }
    }
}

@Composable
private fun LicenseCard(state: MainUiState) {
    val containerColor = when {
        state.licenseDaysLeft == null -> MaterialTheme.colorScheme.surfaceVariant
        state.licenseDaysLeft <= 3 -> MaterialTheme.colorScheme.errorContainer
        state.licenseDaysLeft <= 14 -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.primaryContainer
    }
    val contentColor = when {
        state.licenseDaysLeft == null -> MaterialTheme.colorScheme.onSurfaceVariant
        state.licenseDaysLeft <= 3 -> MaterialTheme.colorScheme.onErrorContainer
        state.licenseDaysLeft <= 14 -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onPrimaryContainer
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = containerColor)
    ) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text("License", fontWeight = FontWeight.Bold, color = contentColor)
            Text(
                state.licenseMessage.ifBlank { "Checking license..." },
                color = contentColor.copy(alpha = 0.9f)
            )
            state.licensePlan?.let { plan ->
                state.licenseExpiry?.let { expiry ->
                    Text(
                        "Plan: $plan • Expires: $expiry",
                        style = MaterialTheme.typography.bodySmall,
                        color = contentColor.copy(alpha = 0.8f)
                    )
                }
            }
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
private fun MetricsCard(state: MainUiState, onSync: () -> Unit) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Trip Metrics", fontWeight = FontWeight.Bold)
                TextButton(onClick = onSync) {
                    Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text("Sync Trip")
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MetricItem(Icons.Default.CameraAlt, "${state.photoCount}", "Photos")
                MetricItem(Icons.Default.Sync, "${state.unsyncedCount}", "Queued")
                MetricItem(Icons.Default.CloudDone, "${state.tripCount}", "Trips")
            }
        }
    }
}

@Composable
private fun ManualVaultCard(state: MainUiState, onSync: () -> Unit, onNewBatch: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(modifier = Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Manual Photo Vault", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSecondaryContainer)
                Row {
                    TextButton(onClick = onNewBatch) {
                        Icon(Icons.Default.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("New Batch")
                    }
                    TextButton(onClick = onSync) {
                        Icon(Icons.Default.Sync, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Sync Vault")
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
                MetricItem(Icons.Default.CameraAlt, "${state.manualPhotoCount}", "Photos")
                MetricItem(Icons.Default.Sync, "${state.unsyncedManualCount}", "Unsynced")
                MetricItem(Icons.Default.CloudDone, "${state.manualBatchCount}", "Batches")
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
    onTakePhoto: () -> Unit,
    onViewTrips: () -> Unit,
    onViewManualBatches: () -> Unit,
    onShare: () -> Unit,
    onUploadCloud: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Button(
                onClick = onTakePhoto,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Take Photo")
            }

            if (!isCapturing) {
                Button(
                    onClick = onStart,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
                ) {
                    Icon(Icons.Default.PlayArrow, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Start Trip")
                }
            } else {
                Button(
                    onClick = onEnd,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFDC2626))
                ) {
                    Icon(Icons.Default.Stop, contentDescription = null)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("End Trip")
                }
            }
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
                onClick = onViewManualBatches,
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondary)
            ) {
                Icon(Icons.Default.CameraAlt, contentDescription = null)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Manual Batches")
            }
        }

        Button(
            onClick = onUploadCloud,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF16A34A))
        ) {
            Icon(Icons.Default.CloudUpload, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Upload to Cloud Relay")
        }

        Button(
            onClick = onShare,
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF3B82F6))
        ) {
            Icon(Icons.Default.Share, contentDescription = null)
            Spacer(modifier = Modifier.width(8.dp))
            Text("Export & Share Package (Local)")
        }
    }
}

@Composable
private fun FilePreview(file: File) {
    var bitmap by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(file) {
        withContext(Dispatchers.IO) {
            val options = BitmapFactory.Options().apply {
                inSampleSize = 8
            }
            bitmap = BitmapFactory.decodeFile(file.absolutePath, options)
        }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop
        )
    } ?: Box(
        modifier = Modifier
            .size(64.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Default.CameraAlt, contentDescription = null, tint = Color.Gray)
    }
}

private fun formatDisplayFileSize(bytes: Long): String {
    val mb = bytes / (1024.0 * 1024.0)
    val kb = bytes / 1024.0
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", kb)
    }
}

private fun formatElapsed(seconds: Long): String {
    val h = seconds / 3600
    val m = (seconds % 3600) / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}
