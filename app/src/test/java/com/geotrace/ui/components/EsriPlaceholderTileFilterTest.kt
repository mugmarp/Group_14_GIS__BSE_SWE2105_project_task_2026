package com.geotrace.ui.components

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.osmdroid.util.MapTileIndex

class EsriPlaceholderTileFilterTest {

    @Before
    fun setUp() {
        EsriPlaceholderRegistry.clear()
    }

    @Test
    fun detectsEsriLightGrayPlaceholderWithCenteredText() {
        val bg = 0xFFCCCCCC.toInt()
        val text = 0xFF6E6E6E.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { x, y ->
            if (x in 64..192 && y in 116..140 && (x + y) % 3 == 0) text else bg
        }
        assertTrue(detected)
    }

    @Test
    fun detectsBlankUniformLightGrayNoDataTile() {
        val bg = 0xFFD8D8D8.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { _, _ -> bg }
        assertTrue(detected)
    }

    @Test
    fun preservesTransparentReferenceLabelPngTiles() {
        val transparent = 0x00000000
        val labelGray = 0xFF444444.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { x, y ->
            if (x in 90..160 && y in 120..132) labelGray else transparent
        }
        assertFalse(detected)
    }

    @Test
    fun preservesDeepOceanTiles() {
        val oceanBlue = 0xFF0C2645.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { _, _ -> oceanBlue }
        assertFalse(detected)
    }

    @Test
    fun preservesTexturedSatelliteImageryTiles() {
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { x, y ->
            val r = (70 + (x * 13 + y * 5) % 90) and 0xFF
            val g = (95 + (x * 7 + y * 11) % 100) and 0xFF
            val b = (55 + (x * 3 + y * 17) % 60) and 0xFF
            (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        assertFalse(detected)
    }

    @Test
    fun detectsSemiTransparentGrayReferencePlaceholderTile() {
        val semiGrayBg = 0xA0D4D4D4.toInt()
        val semiDarkText = 0xB06A6A6A.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { x, y ->
            if (x in 68..188 && y in 120..136 && (x + y) % 2 == 0) semiDarkText else semiGrayBg
        }
        assertTrue(detected)
    }

    @Test
    fun detectsThinTwoPixelPlaceholderTextBetweenCoarseGridLines() {
        val bg = 0xFFE0E0E0.toInt()
        val text = 0xFF707070.toInt()
        val detected = EsriPlaceholderDetector.isEsriPlaceholderPixels(256, 256) { x, y ->
            if (x in 80..176 && y in 126..127) text else bg
        }
        assertTrue(detected)
    }

    @Test
    fun shouldInspectTile_onlyTargetsEsriSourcesAtHighZoom() {
        val lowZoomEsri = MapTileIndex.getTileIndex(10, 500, 500)
        val highZoomEsri = MapTileIndex.getTileIndex(18, 150000, 130000)

        assertFalse(EsriPlaceholderDetector.shouldInspectTile("EsriWorldImagery", lowZoomEsri))
        assertTrue(EsriPlaceholderDetector.shouldInspectTile("EsriWorldImagery", highZoomEsri))
        assertTrue(EsriPlaceholderDetector.shouldInspectTile("EsriReferenceLabels", highZoomEsri))
        assertFalse(EsriPlaceholderDetector.shouldInspectTile("Mapnik", highZoomEsri))
        assertFalse(EsriPlaceholderDetector.shouldInspectTile("OpenTopoMap", highZoomEsri))
    }

    @Test
    fun registryTracksAndClearsKnownPlaceholderCoordinates() {
        val idx = MapTileIndex.getTileIndex(18, 154230, 131072)
        assertFalse(EsriPlaceholderRegistry.isKnownPlaceholder("EsriWorldImagery", idx))

        EsriPlaceholderRegistry.markPlaceholder("EsriWorldImagery", idx)
        assertTrue(EsriPlaceholderRegistry.isKnownPlaceholder("EsriWorldImagery", idx))
        assertFalse(EsriPlaceholderRegistry.isKnownPlaceholder("EsriReferenceLabels", idx))

        EsriPlaceholderRegistry.clear()
        assertFalse(EsriPlaceholderRegistry.isKnownPlaceholder("EsriWorldImagery", idx))
    }
}
