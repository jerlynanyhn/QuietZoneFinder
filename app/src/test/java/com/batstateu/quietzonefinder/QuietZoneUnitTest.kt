package com.batstateu.quietzonefinder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class QuietZoneUnitTest {

    // ---- Noise category tiers (documented: Quiet < 50, Moderate 50-64, Loud >= 65) ----
    @Test fun category_noData() = assertEquals("No Data", StudyLocation(decibels = 0).getNoiseCategory())
    @Test fun category_quiet() = assertEquals("Quiet", StudyLocation(decibels = 49).getNoiseCategory())
    @Test fun category_moderateLowerBound() = assertEquals("Moderate", StudyLocation(decibels = 50).getNoiseCategory())
    @Test fun category_moderateUpperBound() = assertEquals("Moderate", StudyLocation(decibels = 64).getNoiseCategory())
    @Test fun category_loud() = assertEquals("Loud", StudyLocation(decibels = 65).getNoiseCategory())

    // ---- Calibration curve (Realme 6 / VOICE_RECOGNITION) ----
    private fun rmsFromDbfs(dbfs: Double) = 10.0.pow(dbfs / 20.0)

    @Test fun calibration_anchorQuietFloor() = assertEquals(44, NoiseMeter.rmsToCalibratedDba(rmsFromDbfs(-82.0)))
    @Test fun calibration_anchorMidpoint() = assertEquals(64, NoiseMeter.rmsToCalibratedDba(rmsFromDbfs(-56.0)))
    @Test fun calibration_silenceIsFloor() = assertEquals(40, NoiseMeter.rmsToCalibratedDba(0.0))

    @Test fun calibration_isMonotonic() {
        var previous = NoiseMeter.rmsToCalibratedDba(rmsFromDbfs(-90.0))
        var dbfs = -89.0
        while (dbfs <= 0.0) {
            val current = NoiseMeter.rmsToCalibratedDba(rmsFromDbfs(dbfs))
            assertTrue("curve must never decrease (at $dbfs dBFS)", current >= previous)
            previous = current
            dbfs += 1.0
        }
    }

    @Test fun calibration_isClampedToDisplayRange() {
        val loudest = NoiseMeter.rmsToCalibratedDba(rmsFromDbfs(0.0))
        assertTrue(loudest in 38..110)
    }

    // ---- Campus dataset ----
    @Test fun masterZones_hasTwelveUniqueIds() {
        assertEquals(12, FirebaseRepository.masterZones.size)
        assertEquals(12, FirebaseRepository.masterZones.map { it.id }.toSet().size)
    }

    @Test fun masterZones_areSortedAlphabetically() {
        val names = FirebaseRepository.masterZones.map { it.name }
        assertEquals(names.sorted(), names)
    }
}
