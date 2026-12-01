package com.batstateu.quietzonefinder

import android.os.Build
import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ServerValue
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.update

object FirebaseRepository {
    private val database: FirebaseDatabase by lazy {
        FirebaseDatabase.getInstance().apply {
            try {
                setPersistenceEnabled(true)
            } catch (_: Exception) {
                // Already initialized
            }
        }
    }

    private val locationsRef by lazy {
        database.getReference("study_locations").apply {
            keepSynced(true)
        }
    }

    // Final 12 BatStateU Alangilan campus study zones (strictly alphabetical A -> Z)
    val masterZones = listOf(
        StudyLocation(id = "cet_central_bench", name = "CET Building – Central Bench Area"),
        StudyLocation(id = "cet_gate_benches", name = "CET Building – Gate-side Benches"),
        StudyLocation(id = "cet_rear_indoor", name = "CET Building – Rear Indoor Benches"),
        StudyLocation(id = "cics_central_silver", name = "CICS Lounge – Central Silver Bench Section"),
        StudyLocation(id = "cics_left_seating", name = "CICS Lounge – Left-side Seating Section"),
        StudyLocation(id = "cics_right_seating", name = "CICS Lounge – Right-side Seating Section"),
        StudyLocation(id = "einstein_outside_lib", name = "Einstein Building – Outside Library Bench"),
        StudyLocation(id = "gym_outdoor_chess", name = "Gymnasium – Outdoor Chess Table"),
        StudyLocation(id = "lib_quiet_area", name = "Library – Quiet Area"),
        StudyLocation(id = "main_lib_bookshelf", name = "Main Library – Bookshelf Study Area"),
        StudyLocation(id = "main_lib_general", name = "Main Library – General Study Area"),
        StudyLocation(id = "steer_front_bench", name = "STEER Hub – Front Bench Area")
    )

    fun seedMasterZonesIfEmpty() {
        locationsRef.addListenerForSingleValueEvent(object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                if (!snapshot.exists()) {
                    val initialMap = masterZones.associateBy { it.id }
                    locationsRef.setValue(initialMap)
                }
            }

            override fun onCancelled(error: DatabaseError) {}
        })
    }

    fun observeConnectionState(): Flow<Boolean> = callbackFlow {
        val connectedRef = database.getReference(".info/connected")
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val connected = snapshot.getValue(Boolean::class.java) ?: false
                trySend(connected)
            }

            override fun onCancelled(error: DatabaseError) {
                trySend(false)
            }
        }
        connectedRef.addValueEventListener(listener)
        awaitClose { connectedRef.removeEventListener(listener) }
    }

    fun observeLocations(): Flow<List<StudyLocation>> = callbackFlow {
        val listener = object : ValueEventListener {
            override fun onDataChange(snapshot: DataSnapshot) {
                val remoteMap = mutableMapOf<String, StudyLocation>()
                for (child in snapshot.children) {
                    val item = child.getValue(StudyLocation::class.java)
                    if (item != null && item.id.isNotEmpty()) {
                        remoteMap[item.id] = item
                    }
                }
                val merged = masterZones.map { master ->
                    remoteMap[master.id] ?: master
                }
                trySend(merged)
            }

            override fun onCancelled(error: DatabaseError) {}
        }
        locationsRef.addValueEventListener(listener)
        awaitClose { locationsRef.removeEventListener(listener) }
    }

    // Number of writes made on this device that the server has not acknowledged yet.
    // > 0 means "saved locally, pending cloud upload" (the sync indicator promised in the proposal).
    private val _pendingWrites = MutableStateFlow(0)
    val pendingWrites: StateFlow<Int> = _pendingWrites.asStateFlow()

    /**
     * Saves a reading. With disk persistence enabled the write is applied to the local cache
     * immediately and uploaded automatically once the device is online, so the caller must NOT
     * wait for the server before moving on (the success listener only fires after the server
     * acknowledges, which never happens while offline).
     */
    fun saveReading(zoneId: String, zoneName: String, decibels: Int) {
        val updated = StudyLocation(
            id = zoneId,
            name = zoneName,
            decibels = decibels,
            timestamp = System.currentTimeMillis()
        )
        _pendingWrites.update { it + 1 }
        locationsRef.child(zoneId).setValue(updated).addOnCompleteListener {
            _pendingWrites.update { n -> (n - 1).coerceAtLeast(0) }
        }

        // History log: every saved reading is also appended here and never overwritten.
        // Server time is used so a wrong phone clock cannot corrupt the history.
        database.getReference("readings").child(zoneId).push().setValue(
            mapOf(
                "decibels" to decibels,
                "timestamp" to ServerValue.TIMESTAMP,
                "device" to Build.MODEL
            )
        )
    }

    // ---- Demo tools (hidden: long-press the "Quiet Zones" title on the Home screen) ----
    // Simulated crowd data, as declared in the project proposal ("Simulated Rather Than Built").
    private val demoValues = mapOf(
        "lib_quiet_area" to 41,
        "main_lib_bookshelf" to 43,
        "main_lib_general" to 49,
        "cet_rear_indoor" to 52,
        "cics_left_seating" to 54,
        "einstein_outside_lib" to 57,
        "cics_central_silver" to 58,
        "steer_front_bench" to 60,
        "cics_right_seating" to 61,
        "cet_central_bench" to 63,
        "cet_gate_benches" to 68,
        "gym_outdoor_chess" to 71
    )

    fun seedDemoReadings() {
        val now = System.currentTimeMillis()
        val data = masterZones.mapIndexed { i, zone ->
            zone.id to zone.copy(
                decibels = demoValues[zone.id] ?: 50,
                timestamp = now - (i * 4L + 2L) * 60_000L
            )
        }.toMap()
        locationsRef.setValue(data)
    }

    fun clearAllReadings() {
        locationsRef.setValue(masterZones.associateBy { it.id })
    }
}
