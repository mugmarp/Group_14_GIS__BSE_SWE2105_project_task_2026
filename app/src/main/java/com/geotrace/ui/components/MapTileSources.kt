package com.geotrace.ui.components

import android.graphics.drawable.Drawable
import com.geotrace.model.MapTileType
import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.TileSourcePolicy
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex
import java.io.InputStream

/**
 * Shared osmdroid tile source definitions used by both the live MapView and OfflineMapManager
 * so downloaded tiles resolve cleanly under identical tile source names when offline.
 */
object MapTileSources {

    private fun createEsriTileSource(
        name: String,
        extension: String,
        baseUrl: String,
        copyright: String,
        skipKnownPlaceholders: Boolean
    ): OnlineTileSourceBase = object : OnlineTileSourceBase(
        name,
        0,
        19,
        256,
        extension,
        arrayOf(baseUrl),
        copyright,
        TileSourcePolicy(2, TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL)
    ) {
        override fun getTileURLString(pMapTileIndex: Long): String {
            val z = MapTileIndex.getZoom(pMapTileIndex)
            if (skipKnownPlaceholders && z >= 12 && EsriPlaceholderRegistry.isKnownPlaceholder(name(), pMapTileIndex)) {
                return ""
            }
            val y = MapTileIndex.getY(pMapTileIndex)
            val x = MapTileIndex.getX(pMapTileIndex)
            return "$baseUrl$z/$y/$x"
        }

        override fun getDrawable(aTileInputStream: InputStream): Drawable? {
            val drawable = super.getDrawable(aTileInputStream) ?: return null
            if (EsriPlaceholderDetector.isEsriPlaceholderDrawable(drawable)) {
                EsriPlaceholderDetector.recycleTileDrawable(drawable)
                return null
            }
            return drawable
        }

        override fun getDrawable(aFilePath: String): Drawable? {
            val drawable = super.getDrawable(aFilePath) ?: return null
            if (EsriPlaceholderDetector.isEsriPlaceholderDrawable(drawable)) {
                EsriPlaceholderDetector.recycleTileDrawable(drawable)
                return null
            }
            return drawable
        }
    }

    val esriWorldImagery: OnlineTileSourceBase = createEsriTileSource(
        name = "EsriWorldImagery",
        extension = ".jpg",
        baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/",
        copyright = "Tiles © Esri — Source: Esri, Maxar, Earthstar Geographics",
        skipKnownPlaceholders = true
    )

    private val esriWorldImageryForBulkDownload: OnlineTileSourceBase = createEsriTileSource(
        name = "EsriWorldImagery",
        extension = ".jpg",
        baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/",
        copyright = "Tiles © Esri — Source: Esri, Maxar, Earthstar Geographics",
        skipKnownPlaceholders = false
    )

    val hybridLabelsOverlay: OnlineTileSourceBase = createEsriTileSource(
        name = "EsriReferenceLabels",
        extension = ".png",
        baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/",
        copyright = "Labels © Esri — Source: Esri, HERE, Garmin, OpenStreetMap contributors",
        skipKnownPlaceholders = true
    )

    private val hybridLabelsOverlayForBulkDownload: OnlineTileSourceBase = createEsriTileSource(
        name = "EsriReferenceLabels",
        extension = ".png",
        baseUrl = "https://server.arcgisonline.com/ArcGIS/rest/services/Reference/World_Boundaries_and_Places/MapServer/tile/",
        copyright = "Labels © Esri — Source: Esri, HERE, Garmin, OpenStreetMap contributors",
        skipKnownPlaceholders = false
    )

    val humanitarianOsm: OnlineTileSourceBase = XYTileSource(
        "HumanitarianOSM",
        0,
        19,
        256,
        ".png",
        arrayOf(
            "https://a.tile.openstreetmap.fr/hot/",
            "https://b.tile.openstreetmap.fr/hot/"
        ),
        "© OpenStreetMap contributors, Humanitarian OpenStreetMap Team",
        TileSourcePolicy(2, TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL)
    )

    val openTopoDownloadable: OnlineTileSourceBase = XYTileSource(
        "OpenTopoMap",
        0,
        17,
        256,
        ".png",
        arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/"
        ),
        "© OpenStreetMap contributors, SRTM | OpenTopoMap",
        TileSourcePolicy(2, TileSourcePolicy.FLAG_USER_AGENT_MEANINGFUL)
    )

    fun baseTileSourceFor(type: MapTileType, skipKnownPlaceholders: Boolean = true): ITileSource {
        return when (type) {
            MapTileType.STANDARD -> TileSourceFactory.MAPNIK
            MapTileType.SATELLITE -> if (skipKnownPlaceholders) esriWorldImagery else esriWorldImageryForBulkDownload
            MapTileType.HYBRID -> if (skipKnownPlaceholders) esriWorldImagery else esriWorldImageryForBulkDownload
            MapTileType.TOPO -> openTopoDownloadable
            MapTileType.HUMANITARIAN -> humanitarianOsm
        }
    }

    fun overlayTileSourceFor(type: MapTileType, skipKnownPlaceholders: Boolean = true): OnlineTileSourceBase? {
        return if (type == MapTileType.HYBRID) {
            if (skipKnownPlaceholders) hybridLabelsOverlay else hybridLabelsOverlayForBulkDownload
        } else {
            null
        }
    }
}
