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
import androidx.compose.animation.core.*
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.roundToInt

// Unpolished Lo-Fi Wireframe Grayscale Palette (Kate will replace with final theme colors)
private val WfCanvasBg: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF0F141B) else Color(0xFFDBE4EA)
private val WfCardBg: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF1A212B) else Color(0xFFFFFFFF)
private val WfSearchBg: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF252E3A) else Color(0xFFD6DCE4)
private val WfBorder: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF334050) else Color(0xFFD0D7E2)
private val WfOuterRing: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF3A4656) else Color(0xFFB4BDC9)
private val WfMidRing: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF7C8CA3) else Color(0xFF5C697B)
private val WfTopRing: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF4A6FB5) else Color(0xFF222D41)
private val WfMutedPill: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF6B7280) else Color(0xFF9EA4AE)
private val WfQuietPill: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF3F7FB5) else Color(0xFF628EB6)
private val WfModeratePill: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF4A6E99) else Color(0xFF48688A)
private val WfLoudPill: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFF283D63) else Color(0xFF2A3E59)
private val WfTextPrimary: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFFE8EDF4) else Color(0xFF1E2530)
private val WfTextSecondary: Color @Composable get() = if (isSystemInDarkTheme()) Color(0xFFA3AEBD) else Color(0xFF758090)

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
private fun getPillColorForDb(db: Int): Color {
    return when {
        db <= 0 -> WfMutedPill
        db < 50 -> WfQuietPill
        db < 65 -> WfModeratePill
        else -> WfLoudPill
    }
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
                "Microphone permission is required to measure noise. You can enable it in Settings > Apps > Quiet Zones.",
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
            val fabBlue = if (isSystemInDarkTheme()) Color(0xFF3B6FD4) else Color(0xFF06193F)

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(84.dp)
                    .background(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                fabBlue.copy(alpha = 0.35f),
                                fabBlue.copy(alpha = 0.12f),
                                Color.Transparent
                            )
                        ),
                        shape = CircleShape
                    )
            ) {
                Surface(
                    onClick = onMicFabClick,
                    shape = CircleShape,
                    color = fabBlue,
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .size(62.dp)
                        .shadow(
                            elevation = 14.dp,
                            shape = CircleShape,
                            ambientColor = fabBlue,
                            spotColor = fabBlue
                        )
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.Mic,
                            contentDescription = "Measure Noise",
                            tint = Color.White,
                            modifier = Modifier.size(28.dp)
                        )
                    }
                }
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
                        fontWeight = FontWeight.Medium,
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
                trailingIcon = {
                    if (searchQuery.isNotEmpty()) {
                        IconButton(onClick = { searchQuery = "" }) {
                            Icon(
                                imageVector = Icons.Default.Close,
                                contentDescription = "Clear search",
                                tint = WfTextPrimary,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                },
                singleLine = true,
                textStyle = LocalTextStyle.current.copy(fontSize = 14.sp),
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
                    .heightIn(min = 52.dp)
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
            verticalAlignment = Alignment.Top,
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
                color = getPillColorForDb(zone.decibels),
                modifier = Modifier
                    .padding(top = 2.dp)
                    .size(width = 124.dp, height = 28.dp)
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = pillLabel,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis
                    )
                }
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
    var liveDb by remember { mutableIntStateOf(0) }
    var hasTicked by remember { mutableStateOf(false) }
    var secondsLeft by remember { mutableIntStateOf(10) }
    var stoppedEarly by remember { mutableStateOf(false) }
    var cancelled by remember { mutableStateOf(false) }

    val displayedDb by animateIntAsState(
        targetValue = liveDb,
        animationSpec = tween(durationMillis = 350, easing = FastOutSlowInEasing),
        label = "smooth_db_counter"
    )

    LaunchedEffect(Unit) {
        liveDb = 0
        hasTicked = false
        secondsLeft = 10

        val result = NoiseMeter.measureFor10Seconds(
            isStopped = { cancelled || stoppedEarly },
            onTick = { db, sec ->
                liveDb = db.coerceAtLeast(0)
                hasTicked = true
                secondsLeft = sec
            }
        )
        if (cancelled) return@LaunchedEffect
        if (stoppedEarly) {
            val earlyDb = if (hasTicked) liveDb else (result ?: 0)
            onMeasured(earlyDb)
            return@LaunchedEffect
        }
        if (result != null) onMeasured(result.coerceAtLeast(0)) else onError()
    }

    val infiniteTransition = rememberInfiniteTransition(label = "listening_pulse")
    val outerIdleScale by infiniteTransition.animateFloat(
        initialValue = 0.94f,
        targetValue = 1.06f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "outer_idle_scale"
    )
    val midIdleScale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.04f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1200, delayMillis = 180, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "mid_idle_scale"
    )

    val dbNormalized = displayedDb.coerceIn(0, 85) / 85f
    val soundBoost by animateFloatAsState(
        targetValue = dbNormalized * 0.12f,
        animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
        label = "sound_boost"
    )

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
                fontWeight = FontWeight.Black,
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
                modifier = Modifier.size(260.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(230.dp)
                        .graphicsLayer {
                            val scale = outerIdleScale + soundBoost
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(CircleShape)
                        .background(WfOuterRing)
                )

                Box(
                    modifier = Modifier
                        .size(175.dp)
                        .graphicsLayer {
                            val scale = midIdleScale + (soundBoost * 0.65f)
                            scaleX = scale
                            scaleY = scale
                        }
                        .clip(CircleShape)
                        .background(WfMidRing)
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(125.dp)
                        .clip(CircleShape)
                        .background(WfTopRing)
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = displayedDb.toString(),
                            fontSize = 38.sp,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                        Spacer(modifier = Modifier.width(3.dp))
                        Text(
                            text = "dB",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(bottom = 7.dp)
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(10.dp))

            Text(
                text = "Listening • ${secondsLeft}s",
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
                color = WfTextPrimary
            )
        }

        Column(modifier = Modifier.fillMaxWidth()) {
            Button(
                onClick = {
                    stoppedEarly = true
                    onMeasured(liveDb)
                },
                enabled = hasTicked,
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(containerColor = WfTopRing),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text(
                    text = "Stop & Save",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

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
                Text(
                    text = "Cancel",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WfTextPrimary
                )
            }
        }
    }
}

// FRAME 3: Bottom Sheet "Save recording" with LOCATION Dropdown
@Composable
fun WireframeFrame3SaveSheet(
    isOnline: Boolean,
    measuredDb: Int,
    zones: List<StudyLocation> = FirebaseRepository.masterZones,
    preselectedZone: StudyLocation?,
    onSaved: (String, Int) -> Unit,
    onDiscard: () -> Unit
) {
    // No silent default: if the user came from the mic button they must pick the location,
    // otherwise a reading could be saved to the wrong zone.
    var selectedZone by remember { mutableStateOf(preselectedZone) }
    val density = LocalDensity.current
    val coroutineScope = rememberCoroutineScope()

    // Always fall back to FirebaseRepository.masterZones if an empty list is passed in
    val locationList = remember(zones) {
        zones.ifEmpty { FirebaseRepository.masterZones }
    }

    val collapsedListHeightDp = 220f
    val expandedListHeightDp = 520f
    var listHeightDp by remember { mutableFloatStateOf(collapsedListHeightDp) }
    var dismissOffsetY by remember { mutableFloatStateOf(0f) }

    Box(modifier = Modifier.fillMaxSize()) {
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
                    fontWeight = FontWeight.Black,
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
                    modifier = Modifier.size(260.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(230.dp)
                            .clip(CircleShape)
                            .background(WfOuterRing)
                    )

                    Box(
                        modifier = Modifier
                            .size(175.dp)
                            .clip(CircleShape)
                            .background(WfMidRing)
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(125.dp)
                            .clip(CircleShape)
                            .background(WfTopRing)
                    ) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(
                                text = measuredDb.toString(),
                                fontSize = 38.sp,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Spacer(modifier = Modifier.width(3.dp))
                            Text(
                                text = "dB",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                                modifier = Modifier.padding(bottom = 7.dp)
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = " ",
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Bold
                )
            }
            Column(modifier = Modifier.fillMaxWidth()) {
                Spacer(modifier = Modifier.height(48.dp))
                Spacer(modifier = Modifier.height(12.dp))
                Spacer(modifier = Modifier.height(48.dp))
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.25f))
        )


        Surface(
            shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
            color = WfCanvasBg,
            border = BorderStroke(1.dp, WfBorder),
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .offset { IntOffset(0, dismissOffsetY.roundToInt()) }
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 20.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .draggable(
                            orientation = Orientation.Vertical,
                            state = rememberDraggableState { delta ->
                                val deltaDp = with(density) { delta.toDp().value }
                                if (deltaDp < 0f) {
                                    // Dragging UP: first reset any downward offset, then expand list height
                                    if (dismissOffsetY > 0f) {
                                        dismissOffsetY = (dismissOffsetY + delta).coerceAtLeast(0f)
                                    } else {
                                        listHeightDp = (listHeightDp - deltaDp)
                                            .coerceIn(collapsedListHeightDp, expandedListHeightDp)
                                    }
                                } else {
                                    if (listHeightDp > collapsedListHeightDp) {
                                        listHeightDp = (listHeightDp - deltaDp)
                                            .coerceIn(collapsedListHeightDp, expandedListHeightDp)
                                    } else {
                                        dismissOffsetY = (dismissOffsetY + delta).coerceAtLeast(0f)
                                    }
                                }
                            },
                            onDragStopped = {
                                coroutineScope.launch {
                                    if (dismissOffsetY > 140f) {
                                        animate(
                                            initialValue = dismissOffsetY,
                                            targetValue = 1000f,
                                            animationSpec = tween(200)
                                        ) { value, _ -> dismissOffsetY = value }
                                        onDiscard()
                                    } else if (dismissOffsetY > 0f) {
                                        animate(
                                            initialValue = dismissOffsetY,
                                            targetValue = 0f,
                                            animationSpec = tween(200)
                                        ) { value, _ -> dismissOffsetY = value }
                                    } else {
                                        val midpoint = (collapsedListHeightDp + expandedListHeightDp) / 2f
                                        val targetHeight = if (listHeightDp >= midpoint) {
                                            expandedListHeightDp
                                        } else {
                                            collapsedListHeightDp
                                        }
                                        animate(
                                            initialValue = listHeightDp,
                                            targetValue = targetHeight,
                                            animationSpec = tween(220)
                                        ) { value, _ -> listHeightDp = value }
                                    }
                                }
                            }
                        )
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
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = WfTextPrimary
                    )
                }

                Spacer(modifier = Modifier.height(12.dp))

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = listHeightDp.dp)
                ) {
                    itemsIndexed(locationList, key = { _, zone -> zone.id }) { index, zone ->
                        val isSelected = selectedZone?.id == zone.id

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedZone = zone }
                                .padding(vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = zone.name,
                                fontSize = 14.sp,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                color = WfTextPrimary,
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(end = 12.dp)
                            )

                            if (isSelected) {
                                Icon(
                                    imageVector = Icons.Default.Check,
                                    contentDescription = "Selected",
                                    tint = WfTextPrimary,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }

                        if (index < locationList.lastIndex) {
                            HorizontalDivider(
                                thickness = 1.dp,
                                color = WfBorder
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                Button(
                    onClick = {
                        selectedZone?.let { zone ->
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
                    colors = ButtonDefaults.buttonColors(containerColor = WfTopRing),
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
                    Text(
                        text = "Discard",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = WfTextPrimary
                    )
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
    val badgeSize = 84.dp

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        Spacer(modifier = Modifier.height(36.dp))

        Box(
            contentAlignment = Alignment.TopCenter,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(22.dp),
                color = WfCardBg,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = badgeSize / 2)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 20.dp,
                            end = 20.dp,
                            top = (badgeSize / 2) + 14.dp,
                            bottom = 32.dp
                        ),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Saved!",
                        fontSize = 22.sp,
                        fontWeight = FontWeight.ExtraBold,
                        color = WfTextPrimary
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    Text(
                        text = zoneName,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = WfTextPrimary,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(10.dp))

                    Surface(
                        shape = CircleShape,
                        color = WfTopRing
                    ) {
                        Text(
                            text = "${measuredDb}dB $category",
                            fontSize = 10.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 4.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(22.dp))

                    Text(
                        text = if (savedOffline) {
                            "Saved on this device. It will upload automatically once you are back online."
                        } else {
                            "Updated just now"
                        },
                        fontSize = 13.sp,
                        lineHeight = 18.sp,
                        color = WfTextSecondary,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(horizontal = 12.dp)
                    )
                }
            }

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(badgeSize)
                    .offset(y = -(badgeSize / 2) + (badgeSize / 2))
                    .shadow(elevation = 4.dp, shape = CircleShape)
                    .clip(CircleShape)
                    .background(WfTopRing)
            ) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "Saved",
                    tint = Color.White,
                    modifier = Modifier.size(42.dp)
                )
            }
        }

        Button(
            onClick = onDone,
            shape = CircleShape,
            elevation = ButtonDefaults.buttonElevation(defaultElevation = 4.dp),
            colors = ButtonDefaults.buttonColors(containerColor = WfTopRing),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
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
