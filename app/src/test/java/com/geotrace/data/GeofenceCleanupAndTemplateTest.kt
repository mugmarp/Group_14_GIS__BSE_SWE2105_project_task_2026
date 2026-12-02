package com.geotrace.data

import com.geotrace.model.GeofenceCategory
import com.geotrace.model.GeofenceZone
import com.geotrace.ui.screens.isUsableMapCenterBounds
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GeofenceCleanupAndTemplateTest {

    private fun zone(
        id: String = "custom_1",
        name: String = "Home Base",
        isEnabled: Boolean = false,
        lastTransitionTime: Long? = null
    ) = GeofenceZone(
        id = id,
        name = name,
        latitude = 0.3476,
        longitude = 32.5825,
        radiusMeters = 200f,
        category = GeofenceCategory.SAFE_ZONE,
        isEnabled = isEnabled,
        lastTransitionTime = lastTransitionTime
    )

    @Test
    fun `shouldPruneLegacySampleZone returns true only for untouched disabled legacy sample zones`() {
        assertTrue(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "zone_must_kihumuro", name = "Anything", isEnabled = false, lastTransitionTime = null)
            )
        )
        assertTrue(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "legacy_uuid_row", name = "Wandegeya Boda Hotspot", isEnabled = false, lastTransitionTime = null)
            )
        )
    }

    @Test
    fun `shouldPruneLegacySampleZone preserves enabled or historically triggered legacy zones`() {
        assertFalse(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "zone_must_kihumuro", name = "MUST Kihumuro Campus", isEnabled = true, lastTransitionTime = null)
            )
        )
        assertFalse(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "zone_must_main", name = "MUST Main Town Campus", isEnabled = false, lastTransitionTime = 1_700_000_000_000L)
            )
        )
    }

    @Test
    fun `shouldPruneLegacySampleZone never prunes user-created custom zones`() {
        assertFalse(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "uuid-user-home", name = "Home Base", isEnabled = false, lastTransitionTime = null)
            )
        )
        assertFalse(
            LocationRepository.shouldPruneLegacySampleZone(
                zone(id = "uuid-user-work", name = "Workplace / Office", isEnabled = false, lastTransitionTime = null)
            )
        )
    }

    @Test
    fun `isUsableMapCenterBounds rejects Null Island and global Z3 fallback bounds`() {
        // Default osmdroid initial world viewport at (0.0, 0.0)
        assertFalse(
            isUsableMapCenterBounds(
                latNorth = 60.0,
                latSouth = -60.0,
                lonEast = 80.0,
                lonWest = -80.0,
                centerLat = 0.0,
                centerLon = 0.0
            )
        )
        // Null Island center even with narrow bounds
        assertFalse(
            isUsableMapCenterBounds(
                latNorth = 0.005,
                latSouth = -0.005,
                lonEast = 0.005,
                lonWest = -0.005,
                centerLat = 0.0,
                centerLon = 0.0
            )
        )
        // Wide continental viewport not centered on Null Island
        assertFalse(
            isUsableMapCenterBounds(
                latNorth = 25.0,
                latSouth = -20.0,
                lonEast = 50.0,
                lonWest = 10.0,
                centerLat = 2.5,
                centerLon = 30.0
            )
        )
        // Non-finite inputs
        assertFalse(
            isUsableMapCenterBounds(
                latNorth = Double.NaN,
                latSouth = 0.3,
                lonEast = 32.6,
                lonWest = 32.5,
                centerLat = 0.35,
                centerLon = 32.55
            )
        )
    }

    @Test
    fun `isUsableMapCenterBounds accepts local city and antimeridian viewports`() {
        // Local urban viewport
        assertTrue(
            isUsableMapCenterBounds(
                latNorth = 0.38,
                latSouth = 0.31,
                lonEast = 32.62,
                lonWest = 32.54,
                centerLat = 0.345,
                centerLon = 32.58
            )
        )
        // Antimeridian local viewport (e.g., Fiji / Taveuni ~179.9E to -179.8W)
        assertTrue(
            isUsableMapCenterBounds(
                latNorth = -16.5,
                latSouth = -17.0,
                lonEast = -179.8,
                lonWest = 179.8,
                centerLat = -16.75,
                centerLon = 180.0
            )
        )
    }
}
