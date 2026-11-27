package com.batstateu.quietzonefinder

import com.google.firebase.database.Exclude

data class StudyLocation(
    val id: String = "",
    val name: String = "",
    val decibels: Int = 0,
    val timestamp: Long = 0L // Epoch milliseconds when measured
) {
    // @Exclude keeps Firebase from writing a stale "noiseCategory" field into the database.
    // Tiers match the project documentation: Quiet < 50, Moderate 50-64, Loud >= 65 dBA.
    @Exclude
    fun getNoiseCategory(): String = when {
        decibels <= 0 -> "No Data"
        decibels < 50 -> "Quiet"
        decibels < 65 -> "Moderate"
        else -> "Loud"
    }
}
