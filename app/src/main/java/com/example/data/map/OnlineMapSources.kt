package com.example.data.map

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.util.MapTileIndex
import java.net.HttpURLConnection
import java.net.URL

/**
 * Free, no-API-key online raster tile sources for on-demand interactive viewing.
 * Never used for bulk downloading / scraping.
 */
enum class OnlineMapSource(
    val id: String,
    val label: String,
    val tileSourceName: String,
    val minZoom: Int,
    val maxZoom: Int,
    val baseUrls: Array<String>,
    val attribution: String,
    val tileExtension: String = ".png",
    val isYBeforeX: Boolean = false,
) {
    ESRI_STREET(
        id = "esri_street",
        label = "Street",
        tileSourceName = "EsriWorldStreetMap",
        minZoom = 0,
        maxZoom = 18,
        baseUrls = arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Street_Map/MapServer/tile/",
        ),
        attribution = "© Esri, © OpenStreetMap contributors",
        tileExtension = "",
        isYBeforeX = true,
    ),
    ESRI_TOPO(
        id = "esri_topo",
        label = "Esri Topo",
        tileSourceName = "EsriWorldTopoMap",
        minZoom = 0,
        maxZoom = 18,
        baseUrls = arrayOf(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Topo_Map/MapServer/tile/",
        ),
        attribution = "© Esri, © OpenStreetMap contributors",
        tileExtension = "",
        isYBeforeX = true,
    ),
    OSM_STANDARD(
        id = "osm_standard",
        label = "OSM",
        tileSourceName = "Mapnik",
        minZoom = 0,
        maxZoom = 19,
        baseUrls = arrayOf("https://tile.openstreetmap.org/"),
        attribution = "© OpenStreetMap contributors",
    ),
    OSM_DE(
        id = "osm_de",
        label = "OSM DE",
        tileSourceName = "OSM_DE",
        minZoom = 0,
        maxZoom = 19,
        baseUrls = arrayOf("https://tile.openstreetmap.de/"),
        attribution = "© OpenStreetMap contributors (DE)",
    ),
    OSM_HOT(
        id = "osm_hot",
        label = "HOT",
        tileSourceName = "OSM_HOT",
        minZoom = 0,
        maxZoom = 19,
        baseUrls = arrayOf(
            "https://a.tile.openstreetmap.fr/hot/",
            "https://b.tile.openstreetmap.fr/hot/",
        ),
        attribution = "© OpenStreetMap contributors, HOT",
    ),
    OPEN_TOPO(
        id = "open_topo",
        label = "Topo",
        tileSourceName = "OpenTopoMap",
        minZoom = 0,
        maxZoom = 17,
        baseUrls = arrayOf(
            "https://a.tile.opentopomap.org/",
            "https://b.tile.opentopomap.org/",
            "https://c.tile.opentopomap.org/",
        ),
        attribution = "© OpenStreetMap contributors, © OpenTopoMap",
    );

    fun tileUrl(zoom: Int, x: Int, y: Int, baseUrl: String = baseUrls.first()): String {
        return formatTileUrl(baseUrl, zoom, x, y, isYBeforeX, tileExtension)
    }

    fun probeUrl(): String = tileUrl(zoom = 0, x = 0, y = 0)

    fun toOsmdroidTileSource(): OnlineTileSourceBase {
        if (!isYBeforeX) {
            return XYTileSource(
                tileSourceName,
                minZoom,
                maxZoom,
                256,
                tileExtension,
                baseUrls,
                attribution,
            )
        }
        val source = this
        return object : OnlineTileSourceBase(
            source.tileSourceName,
            source.minZoom,
            source.maxZoom,
            256,
            source.tileExtension,
            source.baseUrls,
            source.attribution,
        ) {
            override fun getTileURLString(pMapTileIndex: Long): String {
                val z = MapTileIndex.getZoom(pMapTileIndex)
                val x = MapTileIndex.getX(pMapTileIndex)
                val y = MapTileIndex.getY(pMapTileIndex)
                return source.tileUrl(z, x, y, baseUrl)
            }
        }
    }

    companion object {
        fun byId(id: String): OnlineMapSource = entries.firstOrNull { it.id == id } ?: ESRI_STREET

        fun nextAfter(current: OnlineMapSource): OnlineMapSource {
            val idx = entries.indexOf(current)
            return entries[(idx + 1) % entries.size]
        }

        fun formatTileUrl(
            baseUrl: String,
            zoom: Int,
            x: Int,
            y: Int,
            isYBeforeX: Boolean,
            extension: String,
        ): String {
            return if (isYBeforeX) {
                "$baseUrl$zoom/$y/$x$extension"
            } else {
                "$baseUrl$zoom/$x/$y$extension"
            }
        }
    }
}

sealed class OnlineMapHealth {
    data object Checking : OnlineMapHealth()
    data class Available(
        val source: OnlineMapSource,
        val usedFallback: Boolean = false,
        val notice: String? = null,
    ) : OnlineMapHealth()
    data class Unavailable(val reason: String) : OnlineMapHealth()
}

object OnlineMapResolver {

    private const val PREFS_NAME = "online_map_prefs"
    private const val KEY_LAST_HEALTHY_SOURCE = "last_healthy_source_id"

    /**
     * Pure classifier for an HTTP probe response code + content type.
     */
    fun isHttpStatusHealthy(code: Int): Boolean {
        return code in 200..299 || code == 304 || code == 405
    }

    /**
     * Verifies a GET probe returned an image payload (not an HTML block/error page).
     */
    fun isProbeResponseImage(code: Int, contentType: String?, headerBytes: ByteArray): Boolean {
        if (code == 304) return true
        if (code !in 200..299) return false
        val ct = contentType?.lowercase().orEmpty()
        if (ct.startsWith("image/")) return true
        if (headerBytes.size >= 4) {
            val isPng = headerBytes[0] == 0x89.toByte() && headerBytes[1] == 0x50.toByte() &&
                headerBytes[2] == 0x4E.toByte() && headerBytes[3] == 0x47.toByte()
            val isJpeg = headerBytes[0] == 0xFF.toByte() && headerBytes[1] == 0xD8.toByte() &&
                headerBytes[2] == 0xFF.toByte()
            if (isPng || isJpeg) return true
        }
        return false
    }

    /**
     * Backoff delay (ms) between automatic reload attempts when all servers are unreachable.
     */
    fun retryDelayMs(attempt: Int): Long {
        return when (attempt) {
            0 -> 5_000L
            1 -> 12_000L
            2 -> 25_000L
            else -> 45_000L
        }
    }

    fun getLastHealthySource(context: Context): OnlineMapSource {
        return try {
            val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            val id = prefs.getString(KEY_LAST_HEALTHY_SOURCE, OnlineMapSource.ESRI_STREET.id)
                ?: OnlineMapSource.ESRI_STREET.id
            OnlineMapSource.byId(id)
        } catch (_: Exception) {
            OnlineMapSource.ESRI_STREET
        }
    }

    fun saveLastHealthySource(context: Context, source: OnlineMapSource) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_HEALTHY_SOURCE, source.id)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun resetLastHealthySource(context: Context) {
        try {
            context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_LAST_HEALTHY_SOURCE, OnlineMapSource.ESRI_STREET.id)
                .apply()
        } catch (_: Exception) {
        }
    }

    fun isNetworkConnected(context: Context): Boolean {
        return try {
            val cm = context.getSystemService(ConnectivityManager::class.java) ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (_: Exception) {
            true
        }
    }

    /**
     * Performs a lightweight GET probe (reading at most 16 bytes then disconnecting immediately,
     * without Range headers that some CDNs reject) so blocked HTTP 403/429 responses and HTML WAF
     * error pages are detected reliably, then persists the first working free online map source.
     */
    fun resolveHealthySource(
        context: Context,
        preferred: OnlineMapSource = getLastHealthySource(context),
        excluded: Set<OnlineMapSource> = emptySet(),
    ): OnlineMapHealth {
        if (!isNetworkConnected(context)) {
            return OnlineMapHealth.Unavailable("No internet connection — will auto-reload when back online")
        }

        val ordered = buildList {
            if (preferred !in excluded) add(preferred)
            for (candidate in OnlineMapSource.entries) {
                if (candidate != preferred && candidate !in excluded) add(candidate)
            }
            // If every source was excluded, fall back to full list so we never dead-end
            if (isEmpty()) addAll(OnlineMapSource.entries)
        }

        val userAgent = Configuration.getInstance().userAgentValue
            ?.takeIf { it.isNotBlank() }
            ?: "MyTrafficLightAI/1.0 (${context.packageName})"

        var preferredErrorCode: Int? = null
        var lastError: String? = null

        for ((index, candidate) in ordered.withIndex()) {
            val result = probeSingleSource(candidate.probeUrl(), userAgent)
            if (result.healthy) {
                saveLastHealthySource(context, candidate)
                val usedFallback = index > 0
                val notice = if (usedFallback) {
                    val reason = if (preferredErrorCode != null && preferredErrorCode > 0) {
                        "HTTP $preferredErrorCode"
                    } else {
                        "unreachable"
                    }
                    "${preferred.label} unavailable ($reason) — using ${candidate.label}"
                } else {
                    null
                }
                return OnlineMapHealth.Available(
                    source = candidate,
                    usedFallback = usedFallback,
                    notice = notice,
                )
            } else {
                if (index == 0) preferredErrorCode = result.httpCode
                lastError = "${candidate.label}: ${result.error ?: "failed"}"
            }
        }

        val message = when {
            preferredErrorCode == 403 || preferredErrorCode == 429 ->
                "Online map servers blocked requests (HTTP $preferredErrorCode) — retrying automatically or use Offline"
            !lastError.isNullOrBlank() ->
                "Online map unreachable ($lastError) — retrying automatically"
            else ->
                "Online map unavailable — retrying automatically"
        }
        return OnlineMapHealth.Unavailable(message)
    }

    private data class ProbeResult(
        val healthy: Boolean,
        val httpCode: Int = 0,
        val error: String? = null,
    )

    private fun probeSingleSource(urlStr: String, userAgent: String): ProbeResult {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(urlStr).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 6_000
                readTimeout = 6_000
                instanceFollowRedirects = true
                useCaches = false
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "image/png,image/jpeg,image/*;q=0.8")
            }
            val code = conn.responseCode
            val contentType = conn.contentType
            val header = if (code in 200..299) {
                val buf = ByteArray(16)
                val n = conn.inputStream.use { it.read(buf) }
                if (n > 0) buf.copyOf(n) else ByteArray(0)
            } else {
                ByteArray(0)
            }

            if (isProbeResponseImage(code, contentType, header)) {
                ProbeResult(healthy = true, httpCode = code)
            } else if (code in 200..299) {
                ProbeResult(healthy = false, httpCode = code, error = "Non-image response")
            } else {
                ProbeResult(healthy = false, httpCode = code, error = "HTTP $code")
            }
        } catch (e: Exception) {
            ProbeResult(healthy = false, httpCode = 0, error = e.javaClass.simpleName)
        } finally {
            conn?.disconnect()
        }
    }
}
