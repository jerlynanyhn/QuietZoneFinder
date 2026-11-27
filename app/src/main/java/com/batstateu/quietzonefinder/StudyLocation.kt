package com.batstateu.quietzonefinder

data class StudyLocation(
    val id: String = "",
    val name: String = "",
    val decibels: Int = 0,
    val timestamp: Long = 0L // Epoch milliseconds when measured
) {
    fun getNoiseCategory(): String = when {
        decibels <= 0 -> "No Data"
        decibels < 45 -> "Quiet"
        decibels < 65 -> "Moderate"
        else -> "Loud"
    }
}