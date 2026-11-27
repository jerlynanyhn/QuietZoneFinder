package com.batstateu.quietzonefinder

import android.Manifest
import android.content.pm.PackageManager
import android.os.Bundle
import android.text.format.DateUtils
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// Unpolished Lo-Fi Wireframe Grayscale Palette (Kate will replace with final theme colors)
private val WfCanvasBg = Color(0xFFF2F2F2)
private val WfCardBg = Color(0xFFFFFFFF)
private val WfSearchBg = Color(0xFFE0E0E0)
private val WfBorder = Color(0xFFBDBDBD)
private val WfRingOuter = Color(0xFFD6D6D6)
private val WfRingMid = Color(0xFF9E9E9E)
private val WfDarkFill = Color(0xFF333333)
private val WfMutedPill = Color(0xFF9E9E9E)
private val WfTextPrimary = Color(0xFF1F1F1F)
private val WfTextSecondary = Color(0xFF6E6E6E)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        FirebaseRepository.seedMasterZonesIfEmpty()
        setContent {
            MaterialTheme {
                QuietZoneWireframeFlow()
            }
        }
    }
}

sealed class WfState {
    data object Home : WfState()
    data class Listening(val preselectedZone: StudyLocation?) : WfState()
    data class SaveSheet(val measuredDb: Int, val preselectedZone: StudyLocation?) : WfState()
    data class SavedDone(val zoneName: String, val measuredDb: Int, val savedOffline: Boolean) : WfState()
}

@Composable
fun QuietZoneWireframeFlow() {
    val context = LocalContext.current
    // remember{} so the Firebase listeners are created once, not on every recomposition
    val locationsFlow = remember { FirebaseRepository.observeLocations() }
    val connectionFlow = remember { FirebaseRepository.observeConnectionState() }
    val locations by locationsFlow.collectAsState(initial = FirebaseRepository.masterZones)
    val isOnline by connectionFlow.collectAsState(initial = false)
    val pendingWrites by FirebaseRepository.pendingWrites.collectAsState()

    var uiState by remember { mutableStateOf<WfState>(WfState.Home) }
    var pendingZone by remember { mutableStateOf<StudyLocation?>(null) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            uiState = WfState.Listening(pendingZone)
        } else {
            Toast.makeText(
                context,
                "Microphone permission is required to measure noise. You can enable it in Settings > Apps > QuietZoneFinder.",
                Toast.LENGTH_LONG
            ).show()
        }
    }

    // Back returns to Home instead of closing the app mid-flow
    BackHandler(enabled = uiState !is WfState.Home) { uiState = WfState.Home }

    fun launchListening(zone: StudyLocation?) {
        pendingZone = zone
        val granted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED

        if (granted) {
            uiState = WfState.Listening(zone)
        } else {
            permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = WfCanvasBg) {
        // Home uses Scaffold (handles system bars itself); the other screens need explicit padding
        // so content isn't drawn under the status/navigation bar on Android 15+.
        val insetsModifier = if (uiState is WfState.Home) Modifier else Modifier.systemBarsPadding()
        Box(modifier = Modifier.fillMaxSize().then(insetsModifier)) {
            when (val state = uiState) {
                is WfState.Home -> WireframeFrame1Home(
                    locations = locations,
                    isOnline = isOnline,
                    pendingWrites = pendingWrites,
                    onCardClick = { zone -> launchListening(zone) },
                    onMicFabClick = { launchListening(null) }
                )

                is WfState.Listening -> WireframeFrame2Listening(
                    isOnline = isOnline,
                    onMeasured = { db ->
                        uiState = WfState.SaveSheet(db, state.preselectedZone)
                    },
                    onError = {
                        Toast.makeText(
                            context,
                            "Couldn't use the microphone. Close other apps that are using it and try again.",
                            Toast.LENGTH_LONG
                        ).show()
                        uiState = WfState.Home
                    },
                    onCancel = {
                        uiState = WfState.Home
                    }
                )

                is WfState.SaveSheet -> WireframeFrame3SaveSheet(
                    isOnline = isOnline,
                    measuredDb = state.measuredDb,
                    zones = locations,
                    preselectedZone = state.preselectedZone,
                    onSaved = { savedZoneName, savedDb ->
                        uiState = WfState.SavedDone(savedZoneName, savedDb, savedOffline = !isOnline)
                    },
                    onDiscard = {
                        uiState = WfState.Home
                    }
                )

                is WfState.SavedDone -> WireframeFrame5SavedCard(
                    zoneName = state.zoneName,
                    measuredDb = state.measuredDb,
                    savedOffline = state.savedOffline,
                    onDone = {
                        uiState = WfState.Home
                    }
                )
            }
        }
    }
}

// FRAME 1: Home List + Search + Mic FAB
@Composable
fun WireframeFrame1Home(
    locations: List<StudyLocation>,
    isOnline: Boolean,
    pendingWrites: Int,
    onCardClick: (StudyLocation) -> Unit,
    onMicFabClick: () -> Unit
) {
    var searchQuery by remember { mutableStateOf("") }
    var showDemoTools by remember { mutableStateOf(false) }
    val filtered = remember(locations, searchQuery) {
        if (searchQuery.isBlank()) locations
        else locations.filter { it.name.contains(searchQuery, ignoreCase = true) }
    }

    if (showDemoTools) {
        AlertDialog(
            onDismissRequest = { showDemoTools = false },
            title = { Text("Demo tools") },
            text = {
                Text("Seed fills all 12 zones with SIMULATED readings for the demo. Clear removes every reading.")
            },
            confirmButton = {
                TextButton(onClick = {
                    FirebaseRepository.seedDemoReadings()
                    showDemoTools = false
                }) { Text("Seed demo data") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        FirebaseRepository.clearAllReadings()
                        showDemoTools = false
                    }) { Text("Clear all") }
                    TextButton(onClick = { showDemoTools = false }) { Text("Close") }
                }
            }
        )
    }

    Scaffold(
        containerColor = WfCanvasBg,
        floatingActionButton = {
            FloatingActionButton(
                onClick = onMicFabClick,
                shape = CircleShape,
                containerColor = WfDarkFill,
                contentColor = Color.White,
                modifier = Modifier.size(60.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.Mic,
                    contentDescription = "Measure Noise",
                    modifier = Modifier.size(28.dp)
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 20.dp)
        ) {
            Spacer(modifier = Modifier.height(28.dp))

            Text(
                text = "Quiet Zones",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = WfTextPrimary,
                // Hidden demo tools: long-press the title
                modifier = Modifier.pointerInput(Unit) {
                    detectTapGestures(onLongPress = { showDemoTools = true })
                }
            )
            Text(
                text = (if (isOnline) "Live Sync" else "Offline Mode (Cached)") +
                    (if (pendingWrites > 0) " • $pendingWrites pending upload" else ""),
                fontSize = 12.sp,
                color = WfTextSecondary
            )

            Spacer(modifier = Modifier.height(16.dp))

            TextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = {
                    Text(
                        text = "SEARCH",
                        fontSize = 12.sp,
                        letterSpacing = 0.8.sp,
                        color = WfTextSecondary
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Default.Search,
                        contentDescription = "Search",
                        tint = WfTextPrimary,
                        modifier = Modifier.size(20.dp)
                    )
                },
                singleLine = true,
                shape = RoundedCornerShape(10.dp),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = WfSearchBg,
                    unfocusedContainerColor = WfSearchBg,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedTextColor = WfTextPrimary,
                    unfocusedTextColor = WfTextPrimary
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            )

            Spacer(modifier = Modifier.height(16.dp))

            LazyColumn(
                verticalArrangement = Arrangement.spacedBy(12.dp),
                contentPadding = PaddingValues(bottom = 96.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                items(filtered, key = { it.id }) { zone ->
                    WireframeLocationRow(zone = zone, onClick = { onCardClick(zone) })
                }
            }
        }
    }
}

@Composable
fun WireframeLocationRow(zone: StudyLocation, onClick: () -> Unit) {
    val hasData = zone.decibels > 0 && zone.timestamp > 0L

    val timeAgo = if (hasData) {
        val ageMs = System.currentTimeMillis() - zone.timestamp
        if (ageMs < 60_000L) {
            "Just now" // also covers small clock differences between devices
        } else {
            DateUtils.getRelativeTimeSpanString(
                zone.timestamp,
                System.currentTimeMillis(),
                DateUtils.MINUTE_IN_MILLIS
            ).toString()
        }
    } else {
        "No recent reading"
    }

    val dateLabel = if (hasData) {
        SimpleDateFormat("MM/dd/yyyy", Locale.getDefault()).format(Date(zone.timestamp))
    } else {
        ""
    }

    val pillLabel = if (zone.decibels > 0) {
        "${zone.decibels} dB • ${zone.getNoiseCategory()}"
    } else {
        "No Data"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable { onClick() },
        shape = RoundedCornerShape(14.dp),
        color = WfCardBg,
        border = BorderStroke(1.dp, WfBorder)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp)
            ) {
                Text(
                    text = zone.name,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Bold,
                    color = WfTextPrimary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(modifier = Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(text = timeAgo, fontSize = 11.sp, color = WfTextSecondary)
                    if (dateLabel.isNotEmpty()) {
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(text = dateLabel, fontSize = 10.sp, color = WfTextSecondary)
                    }
                }
            }

            Surface(
                shape = CircleShape,
                color = if (zone.decibels > 0) WfDarkFill else WfMutedPill
            ) {
                Text(
                    text = pillLabel,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = Color.White,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)
                )
            }
        }
    }
}

// FRAME 2: Concentric Ring Listening Screen (10s LAeq)
// The measurement always runs the full 10 seconds (objective #1 of the proposal) and then moves on
// by itself. The only way out early is Cancel / Back, which discards the reading.
@Composable
fun WireframeFrame2Listening(
    isOnline: Boolean,
    onMeasured: (Int) -> Unit,
    onError: () -> Unit,
    onCancel: () -> Unit
) {
    var liveDb by remember { mutableStateOf<Int?>(null) } // null until the first real reading
    var secondsLeft by remember { mutableIntStateOf(10) }
    var cancelled by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        val result = NoiseMeter.measureFor10Seconds(
            isStopped = { cancelled },
            onTick = { db, sec ->
                liveDb = db
                secondsLeft = sec
            }
        )
        if (cancelled) return@LaunchedEffect
        if (result != null) onMeasured(result) else onError()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Quiet Zones",
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                color = WfTextPrimary
            )
            Text(
                text = if (isOnline) "Live Sync" else "Offline Mode (Cached)",
                fontSize = 12.sp,
                color = WfTextSecondary
            )
        }

        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(230.dp)
                    .clip(CircleShape)
                    .background(WfRingOuter)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(175.dp)
                        .clip(CircleShape)
                        .background(WfRingMid)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(125.dp)
                            .clip(CircleShape)
                            .background(WfDarkFill)
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = liveDb?.toString() ?: "--",
                                fontSize = 36.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "dB",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(bottom = 6.dp)
                            )
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            Text(
                text = "Listening • ${secondsLeft}s",
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = WfTextPrimary
            )
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                text = "Sound is analysed on this phone only. No audio is recorded or stored.",
                fontSize = 11.sp,
                color = WfTextSecondary
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            OutlinedButton(
                onClick = {
                    cancelled = true
                    onCancel()
                },
                shape = CircleShape,
                border = BorderStroke(1.dp, WfBorder),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = WfCardBg),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Cancel", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WfTextPrimary)
            }
        }
    }
}

// FRAME 3: Bottom Sheet "Save recording" with LOCATION Dropdown
@Composable
fun WireframeFrame3SaveSheet(
    isOnline: Boolean,
    measuredDb: Int,
    zones: List<StudyLocation>,
    preselectedZone: StudyLocation?,
    onSaved: (String, Int) -> Unit,
    onDiscard: () -> Unit
) {
    // No silent default: if the user came from the mic button they must pick the location,
    // otherwise a reading could be saved to the wrong zone.
    var selectedZone by remember { mutableStateOf(preselectedZone) }
    var dropdownExpanded by remember { mutableStateOf(false) }

    Box(modifier = Modifier.fillMaxSize()) {
        // Dimmed background header & preview circle matching Frame 3
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Quiet Zones",
                    fontSize = 28.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = WfTextPrimary.copy(alpha = 0.45f)
                )
                Text(
                    text = if (isOnline) "Live Sync" else "Offline Mode (Cached)",
                    fontSize = 12.sp,
                    color = WfTextSecondary.copy(alpha = 0.45f)
                )
            }

            Spacer(modifier = Modifier.height(80.dp))

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(110.dp)
                    .clip(CircleShape)
                    .background(WfRingOuter)
            ) {
                Text(
                    text = "$measuredDb dB",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    color = WfTextSecondary
                )
            }
        }

        // Bottom Sheet matching Frame 3
        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = WfCanvasBg,
            border = BorderStroke(1.dp, WfBorder),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(44.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(WfBorder)
                )

                Spacer(modifier = Modifier.height(16.dp))

                Text(
                    text = "Save recording",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = WfTextPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                Box(modifier = Modifier.fillMaxWidth()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WfCardBg,
                        border = BorderStroke(1.dp, WfBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { dropdownExpanded = true }
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 14.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = selectedZone?.name ?: "Select location",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (selectedZone == null) WfTextSecondary else WfTextPrimary,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                imageVector = Icons.Default.ArrowDropDown,
                                contentDescription = "Select Location",
                                tint = WfTextPrimary
                            )
                        }
                    }

                    DropdownMenu(
                        expanded = dropdownExpanded,
                        onDismissRequest = { dropdownExpanded = false },
                        modifier = Modifier.background(WfCardBg)
                    ) {
                        zones.forEach { zone ->
                            DropdownMenuItem(
                                text = { Text(zone.name, fontSize = 13.sp, color = WfTextPrimary) },
                                onClick = {
                                    selectedZone = zone
                                    dropdownExpanded = false
                                }
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        selectedZone?.let { zone ->
                            // Written to the local cache instantly; uploads when online.
                            FirebaseRepository.saveReading(
                                zoneId = zone.id,
                                zoneName = zone.name,
                                decibels = measuredDb
                            )
                            onSaved(zone.name, measuredDb)
                        }
                    },
                    enabled = selectedZone != null,
                    shape = CircleShape,
                    colors = ButtonDefaults.buttonColors(containerColor = WfDarkFill),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text(
                        text = "Save",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedButton(
                    onClick = onDiscard,
                    shape = CircleShape,
                    border = BorderStroke(1.dp, WfBorder),
                    colors = ButtonDefaults.outlinedButtonColors(containerColor = WfCardBg),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                ) {
                    Text("Discard", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WfTextPrimary)
                }
            }
        }
    }
}

// FRAME 5: Saved Confirmation Card + DONE Button
@Composable
fun WireframeFrame5SavedCard(
    zoneName: String,
    measuredDb: Int,
    savedOffline: Boolean,
    onDone: () -> Unit
) {
    val category = StudyLocation(decibels = measuredDb).getNoiseCategory()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(24.dp))

        Surface(
            shape = RoundedCornerShape(20.dp),
            color = WfCardBg,
            border = BorderStroke(1.dp, WfBorder),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 36.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(72.dp)
                        .clip(CircleShape)
                        .background(WfDarkFill)
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "Saved",
                        tint = Color.White,
                        modifier = Modifier.size(38.dp)
                    )
                }

                Spacer(modifier = Modifier.height(18.dp))

                Text(
                    text = "Saved!",
                    fontSize = 22.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = WfTextPrimary
                )

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = zoneName,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WfTextPrimary
                )

                Spacer(modifier = Modifier.height(10.dp))

                Surface(
                    shape = CircleShape,
                    color = WfDarkFill
                ) {
                    Text(
                        text = "${measuredDb}dB $category",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 5.dp)
                    )
                }

                Spacer(modifier = Modifier.height(6.dp))

                Text(
                    text = if (savedOffline) "Saved on this phone • will upload when you're online" else "Updated just now",
                    fontSize = 10.sp,
                    color = WfTextSecondary
                )
            }
        }

        Button(
            onClick = onDone,
            shape = CircleShape,
            colors = ButtonDefaults.buttonColors(containerColor = WfDarkFill),
            modifier = Modifier
                .fillMaxWidth()
                .height(50.dp)
        ) {
            Text(
                text = "DONE",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = Color.White
            )
        }
    }
}