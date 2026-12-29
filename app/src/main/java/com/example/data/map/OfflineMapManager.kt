package com.example.data.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.MapTileProviderBase
import org.osmdroid.tileprovider.modules.OfflineTileProvider
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.tileprovider.tilesource.XYTileSource
import org.osmdroid.tileprovider.util.SimpleRegisterReceiver
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.ZipFile
import kotlin.math.PI
import kotlin.math.atan
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sinh
import kotlin.math.tan

data class OfflineMapInfo(
    val isLoaded: Boolean = false,
    val fileName: String = "",
    val filePath: String = "",
    val sizeBytes: Long = 0L,
    val format: String = "",
    val tileSourceName: String = "Mapnik",
    val tileExtension: String = ".png",
    val minZoom: Int = 0,
    val maxZoom: Int = 19,
    val centerLat: Double? = null,
    val centerLon: Double? = null,
    val statusMessage: String = "No offline OpenStreetMap archive uploaded",
    val error: String? = null,
)

/**
 * Manages manual upload, validation, inspection, and deletion of offline OpenStreetMap tile archives
 * (`.mbtiles`, `.sqlite`, `.zip`, `.gemf`) inside app-internal storage via Android Storage Access Framework.
 * Requires zero broad storage permissions.
 */
object OfflineMapManager {

    private const val MAPS_DIR_NAME = "offline_maps"
    private const val SQLITE_MAGIC = "SQLite format 3\u0000"
    private const val POLICY_CLEANUP_MARKER = ".osm_policy_cleanup_v4"
    const val VIEWED_CACHE_FILE_NAME = "viewed_osm_cache.sqlite"
    const val DEFAULT_KL_LAT = 3.1390
    const val DEFAULT_KL_LON = 101.6869
    val LEGACY_AUTO_MAP_FILES: Set<String> = setOf(
        "malaysia_local_auto.sqlite",
        "malaysia_local_auto_v2.sqlite",
    )
    val SUPPORTED_EXTENSIONS: Set<String> = setOf("mbtiles", "sqlite", "zip", "gemf")

    data class OsmTileCoord(val zoom: Int, val x: Int, val y: Int)

    fun isLegacyAutoArchiveName(fileName: String): Boolean {
        return fileName.lowercase() in LEGACY_AUTO_MAP_FILES
    }

    /**
     * Exact SQLite primary key formula expected by OSMDroid's `DatabaseFileArchive` & `SqlTileWriter`:
     * `key = ((z << z) + x << z) + y` using 64-bit Long math to prevent overflow at zoom >= 12.
     */
    fun sqliteTileKey(zoom: Int, x: Int, y: Int): Long {
        val z = zoom.toLong()
        return ((z shl zoom) + x.toLong() shl zoom) + y.toLong()
    }

    /**
     * Inverse of [sqliteTileKey] for zoom levels 0..21.
     * Each zoom occupies the disjoint interval `[z * 2^(2z), (z + 1) * 2^(2z))`.
     */
    fun decodeSqliteTileKey(key: Long): OsmTileCoord? {
        if (!isValidOsmdroidSqliteKey(key)) return null
        if (key == 0L) return OsmTileCoord(0, 0, 0)
        for (zoom in 1..21) {
            val z = zoom.toLong()
            val start = z shl (zoom * 2)
            val end = (z + 1L) shl (zoom * 2)
            if (key in start until end) {
                val offset = key - start
                val mask = (1L shl zoom) - 1L
                val x = (offset shr zoom).toInt()
                val y = (offset and mask).toInt()
                return OsmTileCoord(zoom, x, y)
            }
        }
        return null
    }

    /**
     * Converts a Web Mercator tile coordinate back to the WGS84 latitude/longitude of the tile center.
     */
    fun tileCenterLatLon(coord: OsmTileCoord): Pair<Double, Double> {
        val n = 2.0.pow(coord.zoom.toDouble())
        val lon = ((coord.x + 0.5) / n) * 360.0 - 180.0
        val latRad = atan(sinh(PI * (1.0 - 2.0 * (coord.y + 0.5) / n)))
        val lat = Math.toDegrees(latRad)
        return lat to lon
    }

    /**
     * Detects corrupt SQLite tile archives that accidentally stored `MapTileIndex.getTileIndex()`
     * (which sets zoom bits >= 58) instead of `DatabaseFileArchive`'s `((z << z) + x << z) + y` key.
     */
    fun isValidOsmdroidSqliteKey(key: Long): Boolean {
        return key >= 0L && key < (1L shl 52)
    }

    /**
     * Verifies tile bytes are an actual PNG, JPEG, or WebP image (never an HTML error page).
     */
    fun isValidImageTile(bytes: ByteArray): Boolean {
        if (bytes.size < 16) return false
        val isPng = bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte() &&
            bytes[2] == 0x4E.toByte() && bytes[3] == 0x47.toByte()
        val isJpeg = bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() && bytes[2] == 0xFF.toByte()
        val isWebp = bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() &&
            bytes[2] == 'F'.code.toByte() && bytes[3] == 'F'.code.toByte() &&
            bytes[8] == 'W'.code.toByte() && bytes[9] == 'E'.code.toByte() &&
            bytes[10] == 'B'.code.toByte() && bytes[11] == 'P'.code.toByte()
        return isPng || isJpeg || isWebp
    }

    /**
     * Converts WGS84 lat/lon coordinates into Web Mercator slippy-map tile indices (z/x/y).
     */
    fun latLonToTile(lat: Double, lon: Double, zoom: Int): OsmTileCoord {
        val clampedLat = lat.coerceIn(-85.0511, 85.0511)
        val n = 2.0.pow(zoom.toDouble())
        val x = floor(((lon + 180.0) / 360.0) * n).toInt().coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
        val latRad = clampedLat * PI / 180.0
        val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) / 2.0 * n).toInt()
            .coerceIn(0, (n.toInt() - 1).coerceAtLeast(0))
        return OsmTileCoord(zoom, x, y)
    }

    fun sanitizeArchiveName(rawName: String): String {
        val cleaned = rawName.trim()
            .replace(Regex("[^a-zA-Z0-9._-]"), "_")
            .trim('_')
        return cleaned.ifBlank { "offline_osm.mbtiles" }
    }

    fun extensionOf(fileName: String): String {
        val idx = fileName.lastIndexOf('.')
        return if (idx >= 0 && idx < fileName.length - 1) {
            fileName.substring(idx + 1).lowercase()
        } else {
            ""
        }
    }

    fun isSupportedExtension(fileName: String): Boolean = extensionOf(fileName) in SUPPORTED_EXTENSIONS

    /**
     * Guards against Zip Slip traversal paths when inspecting uploaded `.zip` tile archives.
     */
    fun isValidZipEntryPath(entryName: String): Boolean {
        if (entryName.isBlank()) return false
        if (entryName.startsWith("/") || entryName.startsWith("\\")) return false
        val normalized = entryName.replace('\\', '/')
        return normalized.split('/').none { it == ".." }
    }

    fun formatFileSize(bytes: Long): String {
        return when {
            bytes < 1024L -> "$bytes B"
            bytes < 1024L * 1024L -> "${"%.1f".format(bytes / 1024.0)} KB"
            bytes < 1024L * 1024L * 1024L -> "${"%.1f".format(bytes / (1024.0 * 1024.0))} MB"
            else -> "${"%.2f".format(bytes / (1024.0 * 1024.0 * 1024.0))} GB"
        }
    }

    fun importFromUri(context: Context, uri: Uri, displayName: String): OfflineMapInfo {
        val safeName = sanitizeArchiveName(displayName)
        if (!isSupportedExtension(safeName)) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Unsupported offline map format",
                error = "Please select a .mbtiles, .sqlite, .zip, or .gemf OpenStreetMap tile archive.",
            )
        }

        val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
        val tempFile = File(mapsDir, "importing_$safeName")
        val targetFile = File(mapsDir, safeName)

        return try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output, bufferSize = 64 * 1024)
                }
            } ?: return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Failed to open selected archive",
                error = "InputStream returned null",
            )

            if (tempFile.length() == 0L) {
                tempFile.delete()
                return OfflineMapInfo(
                    isLoaded = false,
                    statusMessage = "Uploaded file is empty",
                    error = "Selected archive contains 0 bytes",
                )
            }

            val inspected = inspectArchive(tempFile, safeName)
            if (!inspected.isLoaded) {
                tempFile.delete()
                return inspected
            }

            if (targetFile.exists() && targetFile != tempFile) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            inspected.copy(
                filePath = targetFile.absolutePath,
                fileName = targetFile.name,
                sizeBytes = targetFile.length(),
                statusMessage = "Offline map ready: ${targetFile.name} (${formatFileSize(targetFile.length())})",
            )
        } catch (e: Exception) {
            tempFile.delete()
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Offline map upload failed",
                error = e.message ?: "Unknown error reading archive",
            )
        }
    }

    /**
     * Validates that a user-supplied offline map archive URL uses HTTPS and points to a supported extension.
     */
    fun validateArchiveUrl(rawUrl: String): String? {
        val trimmed = rawUrl.trim()
        if (trimmed.isBlank()) return "Please enter an HTTPS URL to a .mbtiles, .sqlite, .zip, or .gemf file."
        if (!trimmed.startsWith("https://", ignoreCase = true)) {
            return "Only HTTPS URLs are allowed for downloading offline map archives."
        }
        val parsed = try {
            URL(trimmed)
        } catch (_: Exception) {
            return "Invalid URL format."
        }
        if (parsed.host.isNullOrBlank()) return "URL is missing a hostname."
        // Never allow bulk scraping against tile.openstreetmap.org tile paths
        if (parsed.host.contains("tile.openstreetmap.org", ignoreCase = true)) {
            return "Direct downloads from tile.openstreetmap.org are blocked by OSM policy. Provide a .mbtiles/.sqlite/.zip/.gemf archive URL instead."
        }
        val pathName = parsed.path.substringAfterLast('/')
        if (pathName.isNotBlank() && !isSupportedExtension(pathName)) {
            return "URL must point to a .mbtiles, .sqlite, .zip, or .gemf archive."
        }
        return null
    }

    /**
     * Downloads a user-provided offline OpenStreetMap archive (`.mbtiles`, `.sqlite`, `.zip`, `.gemf`)
     * over HTTPS with size limit (250 MB), redirect safety, progress reporting, and schema validation.
     */
    fun downloadArchiveFromUrl(
        context: Context,
        rawUrl: String,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): OfflineMapInfo {
        val trimmed = rawUrl.trim()
        val validationError = validateArchiveUrl(trimmed)
        if (validationError != null) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Invalid archive URL",
                error = validationError,
            )
        }

        val maxBytes = 250L * 1024L * 1024L
        val rawName = try {
            URL(trimmed).path.substringAfterLast('/').ifBlank { "downloaded_map.mbtiles" }
        } catch (_: Exception) {
            "downloaded_map.mbtiles"
        }
        val safeName = sanitizeArchiveName(
            if (isSupportedExtension(rawName)) rawName else "$rawName.mbtiles"
        )
        val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
        val tempFile = File(mapsDir, "downloading_$safeName")
        val targetFile = File(mapsDir, safeName)
        if (tempFile.exists()) tempFile.delete()

        var conn: HttpURLConnection? = null
        return try {
            val userAgent = Configuration.getInstance().userAgentValue
                ?.takeIf { it.isNotBlank() }
                ?: "MyTrafficLightAI/1.0 (${context.packageName})"
            var currentUrl = URL(trimmed)
            var redirects = 0
            while (true) {
                conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                    requestMethod = "GET"
                    connectTimeout = 10_000
                    readTimeout = 20_000
                    instanceFollowRedirects = false
                    setRequestProperty("User-Agent", userAgent)
                }
                val code = conn.responseCode
                if (code in 301..308) {
                    val loc = conn.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header")
                    conn.disconnect()
                    conn = null
                    if (redirects >= 4) throw IllegalStateException("Too many redirects")
                    val resolved = URL(currentUrl, loc)
                    if (!resolved.protocol.equals("https", ignoreCase = true)) {
                        throw IllegalStateException("Blocked non-HTTPS redirect")
                    }
                    if (resolved.host.contains("tile.openstreetmap.org", ignoreCase = true)) {
                        throw IllegalStateException("Blocked redirect to tile.openstreetmap.org")
                    }
                    currentUrl = resolved
                    redirects++
                    continue
                }
                if (code != 200) {
                    throw IllegalStateException("Server returned HTTP $code")
                }
                break
            }

            val totalBytes = conn.contentLengthLong
            if (totalBytes > maxBytes) {
                throw IllegalStateException("Archive exceeds 250 MB limit (${formatFileSize(totalBytes)})")
            }

            var downloaded = 0L
            val buf = ByteArray(32 * 1024)
            conn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        downloaded += read
                        if (downloaded > maxBytes) {
                            throw IllegalStateException("Download exceeded 250 MB safety limit")
                        }
                        output.write(buf, 0, read)
                        if (totalBytes > 0) {
                            val pct = (downloaded.toFloat() / totalBytes.toFloat()).coerceIn(0f, 0.98f)
                            onProgress(pct, "Downloading ${formatFileSize(downloaded)} / ${formatFileSize(totalBytes)}")
                        } else {
                            onProgress(0.5f, "Downloading ${formatFileSize(downloaded)}...")
                        }
                    }
                }
            }

            onProgress(0.99f, "Validating offline map archive...")
            val inspected = inspectArchive(tempFile, safeName)
            if (!inspected.isLoaded) {
                tempFile.delete()
                return inspected
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            inspected.copy(
                filePath = targetFile.absolutePath,
                fileName = targetFile.name,
                sizeBytes = targetFile.length(),
                statusMessage = "Downloaded offline map: ${targetFile.name} (${formatFileSize(targetFile.length())})",
            )
        } catch (e: Exception) {
            tempFile.delete()
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Offline map download failed",
                error = e.message ?: "Unable to download archive",
            )
        } finally {
            conn?.disconnect()
        }
    }

    fun inspectArchive(file: File, displayName: String = file.name): OfflineMapInfo {
        if (!file.exists() || file.length() == 0L) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "No offline OpenStreetMap archive found",
            )
        }
        val ext = extensionOf(displayName.ifBlank { file.name })
        return when (ext) {
            "mbtiles" -> inspectMbTiles(file, displayName)
            "sqlite" -> inspectSqliteArchive(file, displayName)
            "zip" -> inspectZipArchive(file, displayName)
            "gemf" -> OfflineMapInfo(
                isLoaded = true,
                fileName = displayName,
                filePath = file.absolutePath,
                sizeBytes = file.length(),
                format = "GEMF",
                tileSourceName = "Mapnik",
                statusMessage = "Offline GEMF archive ready (${formatFileSize(file.length())})",
            )
            else -> OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Unsupported offline map format",
                error = "Supported extensions: .mbtiles, .sqlite, .zip, .gemf",
            )
        }
    }

    fun deleteArchive(filePath: String) {
        if (filePath.isBlank()) return
        try {
            val file = File(filePath)
            if (file.exists()) file.delete()
        } catch (_: Exception) {
        }
    }

    /**
     * Checks APK assets (`assets/offline_map.mbtiles`, `assets/offline_map.sqlite`, or `assets/maps/<supported>`)
     * and extracts the first bundled offline OpenStreetMap archive into app-private storage automatically.
     */
    fun loadBundledOfflineMapIfAvailable(context: Context): OfflineMapInfo? {
        val candidatePaths = mutableListOf<Pair<String, String>>()
        val rootAssets = try {
            context.assets.list("")?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        for (name in rootAssets) {
            if (isSupportedExtension(name)) candidatePaths.add(name to name)
        }
        val mapsAssets = try {
            context.assets.list("maps")?.toList().orEmpty()
        } catch (_: Exception) {
            emptyList()
        }
        for (name in mapsAssets) {
            if (isSupportedExtension(name)) candidatePaths.add("maps/$name" to name)
        }
        val (assetPath, fileName) = candidatePaths.firstOrNull() ?: return null
        val safeName = sanitizeArchiveName(fileName)
        val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(mapsDir, safeName)
        val tempFile = File(mapsDir, "extracting_$safeName")

        return try {
            if (!targetFile.exists() || targetFile.length() == 0L) {
                context.assets.open(assetPath).use { input ->
                    FileOutputStream(tempFile).use { output ->
                        input.copyTo(output, bufferSize = 64 * 1024)
                    }
                }
                if (targetFile.exists()) targetFile.delete()
                if (!tempFile.renameTo(targetFile)) {
                    tempFile.copyTo(targetFile, overwrite = true)
                    tempFile.delete()
                }
            }
            val info = inspectArchive(targetFile, safeName)
            if (info.isLoaded) {
                info.copy(statusMessage = "Bundled offline map auto-loaded: ${targetFile.name}")
            } else {
                targetFile.delete()
                null
            }
        } catch (_: Exception) {
            tempFile.delete()
            null
        }
    }

    /**
     * Removes legacy auto-scraped SQLite files that violated OSM's bulk-download policy.
     */
    fun cleanupLegacyScrapedCaches(context: Context): Boolean {
        val mapsDir = File(context.filesDir, MAPS_DIR_NAME)
        if (!mapsDir.exists()) return false
        var deletedAny = false
        for (legacyName in LEGACY_AUTO_MAP_FILES) {
            val f = File(mapsDir, legacyName)
            if (f.exists() && f.delete()) deletedAny = true
            val tmp = File(mapsDir, "downloading_$legacyName")
            if (tmp.exists()) tmp.delete()
        }
        return deletedAny
    }

    /**
     * Clears OSMDroid's local `cache.db` so stale cached error/blocked tiles are purged.
     */
    fun clearOsmdroidTileCache(context: Context): Boolean {
        val cacheDir = Configuration.getInstance().osmdroidTileCache
            ?: File(context.cacheDir, "osmdroid/tiles")
        if (!cacheDir.exists()) return false
        var removed = false
        for (name in listOf("cache.db", "cache.db-journal", "cache.db-wal", "cache.db-shm")) {
            val f = File(cacheDir, name)
            if (f.exists() && f.delete()) removed = true
        }
        return removed
    }

    /**
     * Runs once after upgrading to remove legacy scraped archives and any previously cached
     * "Access blocked" tile images from OSMDroid's tile cache.
     */
    fun runOneTimeOsmPolicyCleanup(context: Context) {
        try {
            val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
            val marker = File(mapsDir, POLICY_CLEANUP_MARKER)
            if (marker.exists()) return
            cleanupLegacyScrapedCaches(context)
            clearOsmdroidTileCache(context)
            OnlineMapResolver.resetLastHealthySource(context)
            marker.writeText("cleaned")
        } catch (_: Exception) {
        }
    }

    /**
     * Policy-compliant offline export: snapshots ONLY the tiles already viewed during normal
     * online browsing from OSMDroid's local `cache.db` into an offline SQLite archive.
     * Makes zero network requests to OpenStreetMap tile servers.
     */
    fun saveViewedTilesOffline(
        context: Context,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): OfflineMapInfo {
        val cacheDir = Configuration.getInstance().osmdroidTileCache
            ?: File(context.cacheDir, "osmdroid/tiles")
        val cacheDbFile = File(cacheDir, "cache.db")
        if (!cacheDbFile.exists() || cacheDbFile.length() == 0L) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "No viewed tiles cached yet",
                error = "Pan around the online map first to cache tiles naturally (OSM policy prohibits bulk pre-downloading), or upload a .mbtiles/.sqlite/.zip/.gemf map.",
            )
        }

        val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(mapsDir, VIEWED_CACHE_FILE_NAME)
        val tempFile = File(mapsDir, "saving_$VIEWED_CACHE_FILE_NAME")
        if (tempFile.exists()) tempFile.delete()

        var srcDb: SQLiteDatabase? = null
        var dstDb: SQLiteDatabase? = null

        return try {
            onProgress(0.15f, "Reading locally cached tiles...")
            srcDb = SQLiteDatabase.openDatabase(cacheDbFile.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            val totalRows = try {
                srcDb.rawQuery("SELECT COUNT(*) FROM tiles WHERE tile IS NOT NULL", null).use { c ->
                    if (c.moveToFirst()) c.getInt(0) else 0
                }
            } catch (_: Exception) {
                0
            }

            if (totalRows == 0) {
                srcDb.close()
                return OfflineMapInfo(
                    isLoaded = false,
                    statusMessage = "No viewed tiles cached yet",
                    error = "Pan around the online map first to cache tiles naturally, or upload a .mbtiles/.sqlite/.zip/.gemf map.",
                )
            }

            dstDb = SQLiteDatabase.openOrCreateDatabase(tempFile, null)
            dstDb.execSQL("CREATE TABLE IF NOT EXISTS tiles (key INTEGER PRIMARY KEY, provider TEXT, tile BLOB)")
            dstDb.execSQL("CREATE INDEX IF NOT EXISTS tiles_provider_idx ON tiles(provider)")
            dstDb.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT PRIMARY KEY, value TEXT)")

            val insertStmt = dstDb.compileStatement(
                "INSERT OR REPLACE INTO tiles (key, provider, tile) VALUES (?, ?, ?)"
            )

            var savedTiles = 0
            var minZ = Int.MAX_VALUE
            var maxZ = Int.MIN_VALUE
            val providerCounts = mutableMapOf<String, Int>()
            var sumLat = 0.0
            var sumLon = 0.0
            var centerSamples = 0
            var processed = 0

            dstDb.beginTransaction()
            try {
                srcDb.rawQuery(
                    "SELECT key, provider, tile FROM tiles WHERE tile IS NOT NULL",
                    null,
                ).use { cursor ->
                    while (cursor.moveToNext()) {
                        processed++
                        val key = cursor.getLong(0)
                        val provider = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: "Mapnik"
                        val blob = cursor.getBlob(2)
                        if (blob != null && isValidOsmdroidSqliteKey(key) && isValidImageTile(blob)) {
                            insertStmt.clearBindings()
                            insertStmt.bindLong(1, key)
                            insertStmt.bindString(2, provider)
                            insertStmt.bindBlob(3, blob)
                            insertStmt.executeInsert()
                            savedTiles++
                            providerCounts[provider] = (providerCounts[provider] ?: 0) + 1
                            decodeSqliteTileKey(key)?.let { coord ->
                                if (coord.zoom < minZ) minZ = coord.zoom
                                if (coord.zoom > maxZ) maxZ = coord.zoom
                                val (lat, lon) = tileCenterLatLon(coord)
                                sumLat += lat
                                sumLon += lon
                                centerSamples++
                            }
                        }
                        if (processed % 20 == 0 || processed == totalRows) {
                            val pct = 0.15f + 0.8f * (processed.toFloat() / totalRows.toFloat()).coerceIn(0f, 1f)
                            onProgress(pct, "Saving viewed tiles $savedTiles/$totalRows...")
                        }
                    }
                }

                if (savedTiles > 0) {
                    val resolvedMinZ = if (minZ == Int.MAX_VALUE) 4 else minZ.coerceIn(0, 20)
                    val resolvedMaxZ = if (maxZ == Int.MIN_VALUE) 19 else maxZ.coerceIn(resolvedMinZ, 21)
                    val centerLat = if (centerSamples > 0) sumLat / centerSamples else DEFAULT_KL_LAT
                    val centerLon = if (centerSamples > 0) sumLon / centerSamples else DEFAULT_KL_LON
                    val metaStmt = dstDb.compileStatement(
                        "INSERT OR REPLACE INTO metadata (name, value) VALUES (?, ?)"
                    )
                    val metaEntries = listOf(
                        "format" to "png",
                        "minzoom" to resolvedMinZ.toString(),
                        "maxzoom" to resolvedMaxZ.toString(),
                        "center" to "$centerLon,$centerLat,${14.coerceIn(resolvedMinZ, resolvedMaxZ)}",
                        "key_schema" to "osmdroid_database_v1",
                    )
                    for ((k, v) in metaEntries) {
                        metaStmt.clearBindings()
                        metaStmt.bindString(1, k)
                        metaStmt.bindString(2, v)
                        metaStmt.executeInsert()
                    }
                    metaStmt.close()
                    dstDb.setTransactionSuccessful()
                }
            } finally {
                dstDb.endTransaction()
            }

            insertStmt.close()
            dstDb.close()
            dstDb = null
            srcDb.close()
            srcDb = null

            if (savedTiles == 0) {
                tempFile.delete()
                return OfflineMapInfo(
                    isLoaded = false,
                    statusMessage = "No valid viewed tiles found",
                    error = "Pan around the online map to load street tiles first, or upload a .mbtiles/.sqlite/.zip/.gemf map.",
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            val resolvedMinZ = if (minZ == Int.MAX_VALUE) 4 else minZ.coerceIn(0, 20)
            val resolvedMaxZ = if (maxZ == Int.MIN_VALUE) 19 else maxZ.coerceIn(resolvedMinZ, 21)
            val primaryProvider = providerCounts.maxByOrNull { it.value }?.key ?: "Mapnik"
            val centerLat = if (centerSamples > 0) sumLat / centerSamples else DEFAULT_KL_LAT
            val centerLon = if (centerSamples > 0) sumLon / centerSamples else DEFAULT_KL_LON

            OfflineMapInfo(
                isLoaded = true,
                fileName = VIEWED_CACHE_FILE_NAME,
                filePath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                format = "SQLITE",
                tileSourceName = primaryProvider,
                tileExtension = ".png",
                minZoom = resolvedMinZ,
                maxZoom = resolvedMaxZ,
                centerLat = centerLat,
                centerLon = centerLon,
                statusMessage = "Saved $savedTiles viewed tiles offline (${formatFileSize(targetFile.length())})",
            )
        } catch (e: Exception) {
            try {
                srcDb?.close()
            } catch (_: Exception) {
            }
            try {
                dstDb?.close()
            } catch (_: Exception) {
            }
            tempFile.delete()
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Could not save viewed tiles offline",
                error = e.message ?: "Unable to read local OSMDroid tile cache",
            )
        }
    }

    /**
     * Builds an OSMDroid offline tile provider + matching tile source backed solely by [archiveFile].
     */
    fun createOfflineProviderAndSource(
        context: Context,
        info: OfflineMapInfo,
    ): Pair<MapTileProviderBase, XYTileSource>? {
        val archiveFile = File(info.filePath)
        if (!archiveFile.exists()) return null
        return try {
            val minZ = info.minZoom.coerceIn(0, 20)
            val maxZ = info.maxZoom.coerceIn(minZ, 21)
            val sourceName = if (info.format == "MBTILES") {
                TileSourceFactory.MAPNIK.name()
            } else {
                info.tileSourceName.ifBlank { TileSourceFactory.MAPNIK.name() }
            }
            val source = XYTileSource(
                sourceName,
                minZ,
                maxZ,
                256,
                info.tileExtension.ifBlank { ".png" },
                emptyArray(),
            )
            val provider = OfflineTileProvider(
                SimpleRegisterReceiver(context.applicationContext),
                arrayOf(archiveFile),
            )
            provider to source
        } catch (_: Throwable) {
            null
        }
    }

    private fun hasSqliteHeader(file: File): Boolean {
        return try {
            val header = ByteArray(16)
            FileInputStream(file).use { input ->
                val read = input.read(header)
                read == 16 && String(header, Charsets.US_ASCII) == SQLITE_MAGIC
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun inspectMbTiles(file: File, displayName: String): OfflineMapInfo {
        if (!hasSqliteHeader(file)) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Invalid .mbtiles archive",
                error = "File is not a valid SQLite MBTiles database.",
            )
        }
        return try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                var hasTilesTable = false
                db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='tiles'",
                    null,
                ).use { cursor ->
                    hasTilesTable = cursor.moveToFirst()
                }
                if (!hasTilesTable) {
                    return OfflineMapInfo(
                        isLoaded = false,
                        statusMessage = "Invalid MBTiles schema",
                        error = "Missing required 'tiles' table in .mbtiles database.",
                    )
                }

                var tileFormat = ".png"
                var minZ = 0
                var maxZ = 19
                var centerLat: Double? = null
                var centerLon: Double? = null

                try {
                    db.rawQuery("SELECT name, value FROM metadata", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val key = cursor.getString(0)?.lowercase() ?: continue
                            val value = cursor.getString(1) ?: continue
                            when (key) {
                                "format" -> tileFormat = if (value.startsWith(".")) value else ".$value"
                                "minzoom" -> minZ = value.toIntOrNull() ?: minZ
                                "maxzoom" -> maxZ = value.toIntOrNull() ?: maxZ
                                "center" -> {
                                    val parts = value.split(',')
                                    if (parts.size >= 2) {
                                        centerLon = parts[0].trim().toDoubleOrNull()
                                        centerLat = parts[1].trim().toDoubleOrNull()
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Metadata table is optional for some exported MBTiles archives
                }

                OfflineMapInfo(
                    isLoaded = true,
                    fileName = displayName,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                    format = "MBTILES",
                    tileSourceName = "Mapnik",
                    tileExtension = tileFormat,
                    minZoom = minZ.coerceIn(0, 20),
                    maxZoom = maxZ.coerceIn(minZ.coerceIn(0, 20), 21),
                    centerLat = centerLat,
                    centerLon = centerLon,
                    statusMessage = "Offline MBTiles ready (${formatFileSize(file.length())})",
                )
            }
        } catch (e: Exception) {
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Could not read MBTiles archive",
                error = e.message ?: "SQLite open failed",
            )
        }
    }

    private fun inspectSqliteArchive(file: File, displayName: String): OfflineMapInfo {
        if (!hasSqliteHeader(file)) {
            return OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Invalid .sqlite map archive",
                error = "File is not a valid SQLite database.",
            )
        }
        return try {
            SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { db ->
                var hasTilesTable = false
                db.rawQuery(
                    "SELECT name FROM sqlite_master WHERE type='table' AND name='tiles'",
                    null,
                ).use { cursor ->
                    hasTilesTable = cursor.moveToFirst()
                }
                if (!hasTilesTable) {
                    return OfflineMapInfo(
                        isLoaded = false,
                        statusMessage = "Invalid OSMDroid SQLite archive",
                        error = "Missing 'tiles' table in .sqlite archive.",
                    )
                }

                var providerName = "Mapnik"
                var sampleKey: Long? = null
                var tileCount = 0
                try {
                    db.rawQuery("SELECT key, provider FROM tiles LIMIT 1", null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            sampleKey = cursor.getLong(0)
                            providerName = cursor.getString(1)?.takeIf { it.isNotBlank() } ?: "Mapnik"
                        }
                    }
                    db.rawQuery("SELECT COUNT(*) FROM tiles", null).use { cursor ->
                        if (cursor.moveToFirst()) {
                            tileCount = cursor.getInt(0)
                        }
                    }
                } catch (_: Exception) {
                }

                if (tileCount == 0) {
                    return OfflineMapInfo(
                        isLoaded = false,
                        statusMessage = "Offline SQLite archive contains no tiles",
                        error = "Tap Auto to download tiles or upload a valid .mbtiles/.sqlite file.",
                    )
                }

                if (sampleKey != null && !isValidOsmdroidSqliteKey(sampleKey)) {
                    return OfflineMapInfo(
                        isLoaded = false,
                        statusMessage = "Incompatible offline SQLite tile index",
                        error = "Archive uses an incompatible key format — refreshing cache is required.",
                    )
                }

                var tileFormat = ".png"
                var minZ = 0
                var maxZ = 19
                var centerLat: Double? = null
                var centerLon: Double? = null
                try {
                    db.rawQuery("SELECT name, value FROM metadata", null).use { cursor ->
                        while (cursor.moveToNext()) {
                            val key = cursor.getString(0)?.lowercase() ?: continue
                            val value = cursor.getString(1) ?: continue
                            when (key) {
                                "format" -> tileFormat = if (value.startsWith(".")) value else ".$value"
                                "minzoom" -> minZ = value.toIntOrNull() ?: minZ
                                "maxzoom" -> maxZ = value.toIntOrNull() ?: maxZ
                                "center" -> {
                                    val parts = value.split(',')
                                    if (parts.size >= 2) {
                                        centerLon = parts[0].trim().toDoubleOrNull()
                                        centerLat = parts[1].trim().toDoubleOrNull()
                                    }
                                }
                            }
                        }
                    }
                } catch (_: Exception) {
                    // Metadata table is optional for external OSMDroid SQLite archives
                }

                OfflineMapInfo(
                    isLoaded = true,
                    fileName = displayName,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                    format = "SQLITE",
                    tileSourceName = providerName,
                    tileExtension = tileFormat,
                    minZoom = minZ.coerceIn(0, 20),
                    maxZoom = maxZ.coerceIn(minZ.coerceIn(0, 20), 21),
                    centerLat = centerLat,
                    centerLon = centerLon,
                    statusMessage = "Offline SQLite ready ($tileCount tiles • $providerName)",
                )
            }
        } catch (e: Exception) {
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Could not read SQLite archive",
                error = e.message ?: "SQLite open failed",
            )
        }
    }

    private fun inspectZipArchive(file: File, displayName: String): OfflineMapInfo {
        return try {
            ZipFile(file).use { zip ->
                val entries = zip.entries()
                var tileCount = 0
                var detectedSource: String? = null
                var detectedExt = ".png"
                var minZ = Int.MAX_VALUE
                var maxZ = Int.MIN_VALUE

                while (entries.hasMoreElements()) {
                    val entry = entries.nextElement()
                    val name = entry.name
                    if (!isValidZipEntryPath(name)) {
                        return OfflineMapInfo(
                            isLoaded = false,
                            statusMessage = "Rejected unsafe ZIP archive",
                            error = "Archive contains an invalid path traversal entry.",
                        )
                    }
                    if (entry.isDirectory) continue
                    val lower = name.lowercase()
                    val ext = when {
                        lower.endsWith(".png.tile") -> ".png"
                        lower.endsWith(".jpg.tile") -> ".jpg"
                        lower.endsWith(".png") -> ".png"
                        lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> ".jpg"
                        lower.endsWith(".webp") -> ".webp"
                        else -> null
                    } ?: continue

                    tileCount++
                    detectedExt = ext
                    val parts = name.replace('\\', '/').split('/')
                    if (detectedSource == null && parts.size >= 4) {
                        detectedSource = parts[0]
                    }
                    val z = if (parts.size >= 4) parts[1].toIntOrNull() else null
                    if (z != null && z in 0..21) {
                        if (z < minZ) minZ = z
                        if (z > maxZ) maxZ = z
                    }
                    // Inspect up to 500 tile entries to keep validation instant for huge archives
                    if (tileCount >= 500) break
                }

                if (tileCount == 0) {
                    return OfflineMapInfo(
                        isLoaded = false,
                        statusMessage = "No map tiles found in ZIP",
                        error = "Expected OSMDroid layout: <TileSource>/<z>/<x>/<y>.png",
                    )
                }

                OfflineMapInfo(
                    isLoaded = true,
                    fileName = displayName,
                    filePath = file.absolutePath,
                    sizeBytes = file.length(),
                    format = "ZIP",
                    tileSourceName = detectedSource ?: "Mapnik",
                    tileExtension = detectedExt,
                    minZoom = if (minZ == Int.MAX_VALUE) 0 else minZ,
                    maxZoom = if (maxZ == Int.MIN_VALUE) 19 else maxZ,
                    statusMessage = "Offline ZIP ready (${detectedSource ?: "Mapnik"}, ${formatFileSize(file.length())})",
                )
            }
        } catch (e: Exception) {
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Could not open ZIP archive",
                error = e.message ?: "Invalid ZIP file",
            )
        }
    }
}
