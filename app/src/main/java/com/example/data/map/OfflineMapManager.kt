package com.example.data.map

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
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
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.pow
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
    const val AUTO_MAP_FILE_NAME = "malaysia_local_auto_v2.sqlite"
    const val DEFAULT_KL_LAT = 3.1390
    const val DEFAULT_KL_LON = 101.6869
    const val MAX_AUTO_TILES = 64
    private const val TILE_BASE_URL = "https://tile.openstreetmap.org"
    val SUPPORTED_EXTENSIONS: Set<String> = setOf("mbtiles", "sqlite", "zip", "gemf")

    data class OsmTileCoord(val zoom: Int, val x: Int, val y: Int)

    /**
     * Exact SQLite primary key formula expected by OSMDroid's `DatabaseFileArchive`:
     * `key = ((z << z) + x << z) + y` using 64-bit Long math to prevent overflow at zoom >= 12.
     */
    fun sqliteTileKey(zoom: Int, x: Int, y: Int): Long {
        val z = zoom.toLong()
        return ((z shl zoom) + x.toLong() shl zoom) + y.toLong()
    }

    /**
     * Detects corrupt SQLite tile archives that accidentally stored `MapTileIndex.getTileIndex()`
     * (which sets zoom bits >= 58) instead of `DatabaseFileArchive`'s `((z << z) + x << z) + y` key.
     */
    fun isValidOsmdroidSqliteKey(key: Long): Boolean {
        return key >= 0L && key < (1L shl 52)
    }

    /**
     * Verifies downloaded tile bytes are an actual PNG, JPEG, or WebP image (never an HTML error page).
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

    /**
     * Builds a compact, polite download plan around [centerLat], [centerLon] capped at [maxTiles].
     * Uses zooms 12..15 (city overview through junction street level).
     */
    fun buildTileDownloadPlan(
        centerLat: Double,
        centerLon: Double,
        maxTiles: Int = MAX_AUTO_TILES,
    ): List<OsmTileCoord> {
        val plan = ArrayList<OsmTileCoord>(maxTiles)
        val zoomRadii = listOf(
            12 to 1, // 3x3 = 9 tiles
            13 to 1, // 3x3 = 9 tiles
            14 to 1, // 3x3 = 9 tiles
            15 to 2, // 5x5 = 25 tiles -> total 52 tiles <= 64
        )
        for ((zoom, radius) in zoomRadii) {
            val center = latLonToTile(centerLat, centerLon, zoom)
            val maxIndex = (1 shl zoom) - 1
            for (dx in -radius..radius) {
                for (dy in -radius..radius) {
                    if (plan.size >= maxTiles) return plan
                    val tx = (center.x + dx).coerceIn(0, maxIndex)
                    val ty = (center.y + dy).coerceIn(0, maxIndex)
                    val coord = OsmTileCoord(zoom, tx, ty)
                    if (coord !in plan) {
                        plan.add(coord)
                    }
                }
            }
        }
        return plan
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
     * Automatically caches a compact regional OpenStreetMap archive into OSMDroid-native SQLite format
     * (`tiles(key INTEGER PRIMARY KEY, provider TEXT, tile BLOB)` using `DatabaseFileArchive`'s
     * `((z << z) + x << z) + y` key formula).
     * Respects OSM tile usage policy with a proper User-Agent, small tile cap (<= 64 tiles), and gentle delay.
     */
    fun autoDownloadLocalOsmArchive(
        context: Context,
        centerLat: Double = DEFAULT_KL_LAT,
        centerLon: Double = DEFAULT_KL_LON,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): OfflineMapInfo {
        val mapsDir = File(context.filesDir, MAPS_DIR_NAME).apply { mkdirs() }
        val targetFile = File(mapsDir, AUTO_MAP_FILE_NAME)
        val tempFile = File(mapsDir, "downloading_$AUTO_MAP_FILE_NAME")
        if (tempFile.exists()) tempFile.delete()
        // Remove legacy v1 cache file that used the incompatible MapTileIndex key encoding
        val legacyFile = File(mapsDir, "malaysia_local_auto.sqlite")
        if (legacyFile.exists()) legacyFile.delete()

        val plan = buildTileDownloadPlan(centerLat, centerLon, MAX_AUTO_TILES)
        val userAgent = "MyTrafficLightAI/1.0 (${context.packageName}; offline-tile-cache)"
        var savedTiles = 0
        var lastHttpCode = 0
        var lastError: String? = null
        var db: SQLiteDatabase? = null

        return try {
            db = SQLiteDatabase.openOrCreateDatabase(tempFile, null)
            db.execSQL("CREATE TABLE IF NOT EXISTS tiles (key INTEGER PRIMARY KEY, provider TEXT, tile BLOB)")
            db.execSQL("CREATE INDEX IF NOT EXISTS tiles_provider_idx ON tiles(provider)")
            db.execSQL("CREATE TABLE IF NOT EXISTS metadata (name TEXT PRIMARY KEY, value TEXT)")
            val stmt = db.compileStatement(
                "INSERT OR REPLACE INTO tiles (key, provider, tile) VALUES (?, ?, ?)"
            )

            db.beginTransaction()
            try {
                for ((index, tile) in plan.withIndex()) {
                    val urlStr = "$TILE_BASE_URL/${tile.zoom}/${tile.x}/${tile.y}.png"
                    var conn: HttpURLConnection? = null
                    try {
                        conn = openTileConnection(urlStr, userAgent)
                        val code = conn.responseCode
                        lastHttpCode = code
                        if (code == 200) {
                            val bytes = conn.inputStream.use { it.readBytes() }
                            if (bytes.size < 512 * 1024 && isValidImageTile(bytes)) {
                                val key = sqliteTileKey(tile.zoom, tile.x, tile.y)
                                stmt.clearBindings()
                                stmt.bindLong(1, key)
                                stmt.bindString(2, "Mapnik")
                                stmt.bindBlob(3, bytes)
                                stmt.executeInsert()
                                savedTiles++
                            } else {
                                lastError = "Tile server returned invalid image data"
                            }
                        } else if (code == 403 || code == 429) {
                            lastError = "Tile server rate-limited or blocked (HTTP $code)"
                            // Stop hammering the server if blocked/throttled
                            break
                        } else {
                            lastError = "Tile server returned HTTP $code"
                        }
                    } catch (e: Exception) {
                        lastError = e.message ?: "Network error"
                    } finally {
                        conn?.disconnect()
                    }

                    val progress = (index + 1).toFloat() / plan.size.toFloat()
                    onProgress(progress, "Caching OSM tiles ${index + 1}/${plan.size}...")

                    // Polite rate limit to comply with OpenStreetMap tile usage policy
                    if (index < plan.lastIndex) {
                        try {
                            Thread.sleep(90L)
                        } catch (_: InterruptedException) {
                            break
                        }
                    }
                }

                if (savedTiles > 0) {
                    val metaStmt = db.compileStatement(
                        "INSERT OR REPLACE INTO metadata (name, value) VALUES (?, ?)"
                    )
                    val metadataEntries = listOf(
                        "format" to "png",
                        "minzoom" to "12",
                        "maxzoom" to "15",
                        "center" to "$centerLon,$centerLat,14",
                        "key_schema" to "osmdroid_database_v1",
                    )
                    for ((k, v) in metadataEntries) {
                        metaStmt.clearBindings()
                        metaStmt.bindString(1, k)
                        metaStmt.bindString(2, v)
                        metaStmt.executeInsert()
                    }
                    metaStmt.close()
                    db.setTransactionSuccessful()
                }
            } finally {
                db.endTransaction()
            }

            stmt.close()
            db.close()
            db = null

            if (savedTiles == 0) {
                tempFile.delete()
                val statusMsg = when {
                    lastHttpCode == 403 || lastHttpCode == 429 ->
                        "OpenStreetMap temporarily unavailable (HTTP $lastHttpCode)"
                    lastHttpCode > 0 ->
                        "Could not download map tiles (HTTP $lastHttpCode)"
                    else ->
                        "Could not download offline OSM tiles (no network)"
                }
                return OfflineMapInfo(
                    isLoaded = false,
                    statusMessage = statusMsg,
                    error = lastError ?: "Check internet connection or upload a .mbtiles/.sqlite/.zip/.gemf map manually.",
                )
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            OfflineMapInfo(
                isLoaded = true,
                fileName = AUTO_MAP_FILE_NAME,
                filePath = targetFile.absolutePath,
                sizeBytes = targetFile.length(),
                format = "SQLITE",
                tileSourceName = "Mapnik",
                tileExtension = ".png",
                minZoom = 12,
                maxZoom = 15,
                centerLat = centerLat,
                centerLon = centerLon,
                statusMessage = "Auto-cached $savedTiles local OSM tiles (${formatFileSize(targetFile.length())})",
            )
        } catch (e: Exception) {
            try {
                db?.close()
            } catch (_: Exception) {
            }
            tempFile.delete()
            OfflineMapInfo(
                isLoaded = false,
                statusMessage = "Auto offline map download failed",
                error = e.message ?: "Unable to cache OpenStreetMap tiles",
            )
        }
    }

    private fun openTileConnection(urlStr: String, userAgent: String): HttpURLConnection {
        var currentUrl = URL(urlStr)
        var redirects = 0
        while (redirects < 4) {
            val conn = (currentUrl.openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 8_000
                readTimeout = 8_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", userAgent)
                setRequestProperty("Accept", "image/png,image/*;q=0.8")
            }
            val code = conn.responseCode
            if (code in 301..308) {
                val loc = conn.getHeaderField("Location") ?: return conn
                conn.disconnect()
                if (!loc.startsWith("https://", ignoreCase = true)) {
                    throw IllegalStateException("Blocked non-HTTPS tile redirect")
                }
                currentUrl = URL(loc)
                redirects++
                continue
            }
            return conn
        }
        throw IllegalStateException("Too many redirects while fetching map tile")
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
