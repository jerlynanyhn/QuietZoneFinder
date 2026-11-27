package com.batstateu.quietzonefinder

import com.google.firebase.database.DataSnapshot
import com.google.firebase.database.DatabaseError
import com.google.firebase.database.FirebaseDatabase
import com.google.firebase.database.ValueEventListener
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow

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

    fun saveReading(
        zoneId: String,
        zoneName: String,
        decibels: Int,
        onComplete: (Boolean) -> Unit = {}
    ) {
        val updated = StudyLocation(
            id = zoneId,
            name = zoneName,
            decibels = decibels,
            timestamp = System.currentTimeMillis()
        )
        locationsRef.child(zoneId).setValue(updated)
            .addOnSuccessListener { onComplete(true) }
            .addOnFailureListener { onComplete(false) }
    }
}