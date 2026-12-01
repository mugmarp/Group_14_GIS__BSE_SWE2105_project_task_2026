package com.geotrace.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import org.osmdroid.tileprovider.BitmapPool
import org.osmdroid.tileprovider.ReusableBitmapDrawable
import org.osmdroid.tileprovider.modules.SqlTileWriter
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.util.MapTileIndex
import java.io.ByteArrayInputStream
import java.io.InputStream
import java.util.Collections
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Thread-safe bounded LRU tracking Esri tile coordinates that returned Esri's HTTP 200
 * "Map data not yet available" placeholder tile during this session so MapView avoids
 * redundant network re-fetches and falls back immediately to MapTileApproximater upscaling.
 */
object EsriPlaceholderRegistry {
    private const val MAX_ENTRIES = 4096

    private val knownPlaceholders: MutableSet<String> = Collections.synchronizedSet(
        Collections.newSetFromMap(
            object : LinkedHashMap<String, Boolean>(256, 0.75f, true) {
                override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Boolean>?): Boolean {
                    return size > MAX_ENTRIES
                }
            }
        )
    )

    private fun key(sourceName: String, tileIndex: Long): String = "$sourceName:$tileIndex"

    fun markPlaceholder(sourceName: String, tileIndex: Long) {
        knownPlaceholders.add(key(sourceName, tileIndex))
    }

    fun isKnownPlaceholder(sourceName: String, tileIndex: Long): Boolean {
        return knownPlaceholders.contains(key(sourceName, tileIndex))
    }

    fun clear() {
        knownPlaceholders.clear()
    }
}

/**
 * Detects Esri ArcGIS Online HTTP 200 "Map data not yet available" placeholder tiles while
 * preserving transparent PNG reference tiles, deep ocean tiles, and real aerial imagery.
 */
object EsriPlaceholderDetector {
    private const val MIN_INSPECT_ZOOM = 12
    private val ESRI_SOURCE_NAMES = setOf("EsriWorldImagery", "EsriReferenceLabels")

    fun shouldInspectTile(sourceName: String, tileIndex: Long): Boolean {
        return sourceName in ESRI_SOURCE_NAMES && MapTileIndex.getZoom(tileIndex) >= MIN_INSPECT_ZOOM
    }

    fun isEsriPlaceholderDrawable(drawable: Drawable?): Boolean {
        val bmp = (drawable as? BitmapDrawable)?.bitmap ?: return false
        return isEsriPlaceholderBitmap(bmp)
    }

    fun recycleTileDrawable(drawable: Drawable?) {
        when (drawable) {
            is ReusableBitmapDrawable -> BitmapPool.getInstance().asyncRecycle(drawable)
            is BitmapDrawable -> {
                val bmp = drawable.bitmap
                if (bmp != null && !bmp.isRecycled) {
                    bmp.recycle()
                }
            }
        }
    }

    fun isEsriPlaceholderBitmap(bitmap: Bitmap?): Boolean {
        if (bitmap == null || bitmap.isRecycled) return false
        if (bitmap.config == Bitmap.Config.HARDWARE) return false
        return isEsriPlaceholderPixels(bitmap.width, bitmap.height) { x, y ->
            bitmap.getPixel(x, y)
        }
    }

    /**
     * Pure pixel-grid classifier (testable on JVM without Android Bitmap).
     * Signature of Esri's "Map data not yet available" tile:
     * 1. Opaque border (alpha >= 240; skips transparent EsriReferenceLabels tiles).
     * 2. Flat, neutral light-gray border across all 16 perimeter samples (RGB in 180..245,
     *    chroma <= 10, border channel spread <= 10; skips ocean & real textured terrain).
     * 3. Interior 16x16 grid is >= 95% achromatic, >= 70% matching the flat light-gray
     *    background, and either shows darker neutral text in the middle band or is >= 97.6%
     *    uniform light gray.
     */
    internal fun isEsriPlaceholderPixels(
        width: Int,
        height: Int,
        pixelAt: (x: Int, y: Int) -> Int
    ): Boolean {
        if (width < 64 || height < 64) return false

        val marginX = max(4, width / 32)
        val marginY = max(4, height / 32)
        val left = marginX
        val right = width - 1 - marginX
        val top = marginY
        val bottom = height - 1 - marginY
        if (right <= left || bottom <= top) return false

        val qx1 = width / 4
        val midX = width / 2
        val qx3 = (width * 3) / 4
        val qy1 = height / 4
        val midY = height / 2
        val qy3 = (height * 3) / 4

        val borderCoords = intArrayOf(
            left, top,
            qx1, top,
            midX, top,
            qx3, top,
            right, top,
            right, qy1,
            right, midY,
            right, qy3,
            right, bottom,
            qx3, bottom,
            midX, bottom,
            qx1, bottom,
            left, bottom,
            left, qy3,
            left, midY,
            left, qy1
        )

        var sumR = 0
        var sumG = 0
        var sumB = 0
        var minR = 255
        var maxR = 0
        var minG = 255
        var maxG = 0
        var minB = 255
        var maxB = 0

        val sampleCount = borderCoords.size / 2
        var i = 0
        while (i < borderCoords.size) {
            val px = pixelAt(borderCoords[i], borderCoords[i + 1])
            val a = (px ushr 24) and 0xFF
            if (a < 240) return false

            val r = (px ushr 16) and 0xFF
            val g = (px ushr 8) and 0xFF
            val b = px and 0xFF

            // Must be neutral light gray (excludes dark ocean, forest, soil, saturated roofs)
            if (r !in 180..245 || g !in 180..245 || b !in 180..245) return false
            val chroma = max(r, max(g, b)) - min(r, min(g, b))
            if (chroma > 10) return false

            sumR += r
            sumG += g
            sumB += b
            if (r < minR) minR = r
            if (r > maxR) maxR = r
            if (g < minG) minG = g
            if (g > maxG) maxG = g
            if (b < minB) minB = b
            if (b > maxB) maxB = b
            i += 2
        }

        if ((maxR - minR) > 10 || (maxG - minG) > 10 || (maxB - minB) > 10) {
            return false
        }

        val bgR = sumR / sampleCount
        val bgG = sumG / sampleCount
        val bgB = sumB / sampleCount
        val bgLuma = (bgR + bgG + bgB) / 3

        val gridSteps = 16
        val totalGrid = gridSteps * gridSteps
        var achromaticCount = 0
        var matchingBgCount = 0
        var darkerTextCount = 0

        val middleMinY = height / 4
        val middleMaxY = (height * 3) / 4

        for (gy in 0 until gridSteps) {
            val y = top + ((bottom - top) * gy) / (gridSteps - 1)
            val inMiddleBand = y in middleMinY..middleMaxY
            for (gx in 0 until gridSteps) {
                val x = left + ((right - left) * gx) / (gridSteps - 1)
                val px = pixelAt(x, y)
                if (((px ushr 24) and 0xFF) < 235) return false

                val r = (px ushr 16) and 0xFF
                val g = (px ushr 8) and 0xFF
                val b = px and 0xFF
                val chroma = max(r, max(g, b)) - min(r, min(g, b))
                if (chroma <= 18) {
                    achromaticCount++
                }
                if (abs(r - bgR) <= 14 && abs(g - bgG) <= 14 && abs(b - bgB) <= 14) {
                    matchingBgCount++
                } else if (inMiddleBand && chroma <= 20) {
                    val luma = (r + g + b) / 3
                    if (luma <= bgLuma - 18) {
                        darkerTextCount++
                    }
                }
            }
        }

        // >= 95% neutral grayscale, >= 70% matching flat border gray, and either centered dark text or completely blank gray
        val isMostlyGrayscale = achromaticCount >= (totalGrid * 95) / 100
        val isMostlyFlatBg = matchingBgCount >= (totalGrid * 70) / 100
        val hasTextOrBlank = darkerTextCount >= 2 || matchingBgCount >= (totalGrid * 97) / 100
        return isMostlyGrayscale && isMostlyFlatBg && hasTextOrBlank
    }
}

/**
 * SqlTileWriter subclass that intercepts Esri placeholder tiles ("Map data not yet available")
 * BEFORE persisting them to SQLite (`cache.db`), removes any stale copy for that tile index,
 * records the tile in [EsriPlaceholderRegistry], and returns `true` so offline CacheManager
 * downloads do not treat missing high-zoom Esri tiles as fatal errors.
 */
class FilteringSqlTileWriter(
    private val onPlaceholderDetected: ((ITileSource, Long) -> Unit)? = null
) : SqlTileWriter() {

    override fun saveFile(
        pTileSourceInfo: ITileSource,
        pMapTileIndex: Long,
        pStream: InputStream,
        pExpirationTime: Long?
    ): Boolean {
        val sourceName = pTileSourceInfo.name()
        if (!EsriPlaceholderDetector.shouldInspectTile(sourceName, pMapTileIndex)) {
            return super.saveFile(pTileSourceInfo, pMapTileIndex, pStream, pExpirationTime)
        }

        val bytes = try {
            pStream.readBytes()
        } catch (_: Exception) {
            return false
        }
        if (bytes.isEmpty()) return false

        val isPlaceholder = try {
            val opts = BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val bmp = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, opts)
            val detected = EsriPlaceholderDetector.isEsriPlaceholderBitmap(bmp)
            if (bmp != null && !bmp.isRecycled) {
                bmp.recycle()
            }
            detected
        } catch (_: Exception) {
            false
        }

        if (isPlaceholder) {
            EsriPlaceholderRegistry.markPlaceholder(sourceName, pMapTileIndex)
            try {
                remove(pTileSourceInfo, pMapTileIndex)
            } catch (_: Exception) {
            }
            onPlaceholderDetected?.invoke(pTileSourceInfo, pMapTileIndex)
            return true
        }

        return super.saveFile(
            pTileSourceInfo,
            pMapTileIndex,
            ByteArrayInputStream(bytes),
            pExpirationTime
        )
    }
}
