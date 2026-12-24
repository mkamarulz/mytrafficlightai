package com.example.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.net.Uri
import android.os.SystemClock
import com.example.domain.model.InferenceMode
import com.example.domain.model.RawDetection
import com.example.domain.model.YoloClassLabels
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.FloatBuffer
import kotlin.math.roundToInt

data class LoadedModelInfo(
    val isLoaded: Boolean = false,
    val modelName: String = "",
    val modelPath: String = "",
    val inputSize: Int = 640,
    val backend: String = "CPU (Optical Fallback)",
    val statusMessage: String = "No custom YOLO26 .onnx model loaded",
    val isCoco80: Boolean = false,
    val isBundledAsset: Boolean = false,
    val isEndToEnd: Boolean = false,
    val sourceLabel: String = "",
    val error: String? = null,
)

/**
 * Manages real ONNX Runtime Mobile inference for bundled `yolo26n.onnx` and user-imported YOLO26 models.
 * Handles letterboxing, NCHW Float32 normalization, ONNX metadata inspection, optional NNAPI/GPU
 * delegate with graceful CPU fallback, automatic extraction of `assets/yolo26n.onnx`, and
 * automatic fallback to [OpticalFallbackAnalyzer] when no `.onnx` model is active.
 */
class YoloOnnxEngine(private val context: Context) {

    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var inputName: String? = null
    private var inputSize: Int = DEFAULT_INPUT_SIZE
    private var activeBackend: String = "Optical CPU"
    private var modelInfo: LoadedModelInfo = LoadedModelInfo()

    private var reusedBuffer: FloatBuffer? = null
    private var reusedPixelArray: IntArray? = null

    fun getModelInfo(): LoadedModelInfo = modelInfo

    fun isOnnxModelLoaded(): Boolean = ortSession != null

    /**
     * Checks if `assets/yolo26n.onnx` is bundled in the APK.
     */
    fun hasBundledYolo26n(): Boolean {
        return try {
            context.assets.open(BUNDLED_MODEL_ASSET).use { true }
        } catch (_: Exception) {
            false
        }
    }

    /**
     * Automatically extracts `assets/yolo26n.onnx` into internal storage if missing or updated,
     * and loads it immediately into ONNX Runtime Mobile with zero network dependency.
     */
    fun loadBundledYolo26n(useGpu: Boolean): LoadedModelInfo? {
        return try {
            val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
            val targetFile = File(modelsDir, BUNDLED_MODEL_NAME)
            val assetSize = try {
                context.assets.openFd(BUNDLED_MODEL_ASSET).use { it.length }
            } catch (_: Exception) {
                -1L
            }

            if (!targetFile.exists() || targetFile.length() == 0L || (assetSize > 0L && targetFile.length() != assetSize)) {
                val tempFile = File(modelsDir, "extracting_$BUNDLED_MODEL_NAME")
                context.assets.open(BUNDLED_MODEL_ASSET).use { input ->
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

            loadModel(
                path = targetFile.absolutePath,
                displayName = BUNDLED_MODEL_NAME,
                useGpu = useGpu,
                sourceLabel = "Bundled asset (auto-loaded)",
                isBundled = true,
            )
        } catch (_: Exception) {
            null
        }
    }

    /**
     * Downloads the verified pretrained `yolo26n.onnx` model over HTTPS into internal storage,
     * validates it with ONNX Runtime Mobile, and activates it automatically.
     */
    fun downloadYolo26n(
        useGpu: Boolean,
        urlString: String = DEFAULT_YOLO26N_URL,
        onProgress: (Float) -> Unit = {},
    ): LoadedModelInfo {
        if (!urlString.startsWith("https://", ignoreCase = true)) {
            return LoadedModelInfo(
                isLoaded = false,
                statusMessage = "Rejected non-HTTPS model URL",
                error = "Only HTTPS URLs are allowed for model downloads.",
            )
        }

        val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
        val tempFile = File(modelsDir, "downloading_$BUNDLED_MODEL_NAME")
        val targetFile = File(modelsDir, BUNDLED_MODEL_NAME)

        return try {
            var currentUrl = URL(urlString)
            var conn: HttpURLConnection? = null
            var redirects = 0
            while (redirects < 5) {
                val candidate = (currentUrl.openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15_000
                    readTimeout = 30_000
                    instanceFollowRedirects = true
                }
                val code = candidate.responseCode
                if (code in 301..308) {
                    val loc = candidate.getHeaderField("Location")
                        ?: throw IllegalStateException("Redirect missing Location header")
                    candidate.disconnect()
                    if (!loc.startsWith("https://", ignoreCase = true)) {
                        throw IllegalStateException("Redirect target must use HTTPS")
                    }
                    currentUrl = URL(loc)
                    redirects++
                    continue
                }
                conn = candidate
                break
            }
            val activeConn = conn ?: throw IllegalStateException("Too many redirects")
            if (activeConn.responseCode !in 200..299) {
                val code = activeConn.responseCode
                activeConn.disconnect()
                throw IllegalStateException("HTTP $code downloading yolo26n.onnx")
            }

            val totalBytes = activeConn.contentLengthLong
            if (totalBytes > MAX_DOWNLOAD_BYTES) {
                activeConn.disconnect()
                throw IllegalStateException("Model exceeds maximum allowed size")
            }

            activeConn.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    val buf = ByteArray(32 * 1024)
                    var copied = 0L
                    while (true) {
                        val read = input.read(buf)
                        if (read < 0) break
                        copied += read
                        if (copied > MAX_DOWNLOAD_BYTES) {
                            throw IllegalStateException("Downloaded file exceeded 60 MB limit")
                        }
                        output.write(buf, 0, read)
                        if (totalBytes > 0L) {
                            onProgress((copied.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            activeConn.disconnect()

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }

            loadModel(
                path = targetFile.absolutePath,
                displayName = BUNDLED_MODEL_NAME,
                useGpu = useGpu,
                sourceLabel = "Auto-downloaded (Hugging Face)",
                isBundled = false,
            )
        } catch (e: Exception) {
            tempFile.delete()
            modelInfo = modelInfo.copy(
                error = e.message ?: "Download failed",
                statusMessage = "Could not download yolo26n.onnx — check connection",
            )
            modelInfo
        }
    }

    /**
     * Copies a user-selected `.onnx` model from a SAF Uri into internal app storage
     * (zero storage permissions required!) and validates it immediately with ONNX Runtime.
     */
    fun importModelFromUri(uri: Uri, displayName: String, useGpu: Boolean): LoadedModelInfo {
        return try {
            val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                .ifBlank { "yolo26_traffic.onnx" }
                .let { if (it.endsWith(".onnx", ignoreCase = true)) it else "$it.onnx" }
            val targetFile = File(modelsDir, safeName)

            context.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            } ?: return LoadedModelInfo(
                isLoaded = false,
                statusMessage = "Failed to open selected file",
                error = "InputStream returned null",
            )

            loadModel(
                path = targetFile.absolutePath,
                displayName = safeName,
                useGpu = useGpu,
                sourceLabel = "Custom imported",
                isBundled = false,
            )
        } catch (e: Exception) {
            modelInfo = LoadedModelInfo(
                isLoaded = false,
                statusMessage = "Model import failed",
                error = e.message ?: "Unknown error",
            )
            modelInfo
        }
    }

    /**
     * Loads a local `.onnx` file into an ONNX Runtime session.
     * Attempts hardware acceleration (NNAPI) when enabled and falls back cleanly to CPU.
     */
    fun loadModel(
        path: String,
        displayName: String,
        useGpu: Boolean,
        sourceLabel: String = "Local model",
        isBundled: Boolean = false,
    ): LoadedModelInfo {
        closeSession()
        if (path.isBlank() || !File(path).exists()) {
            activeBackend = "Optical CPU"
            modelInfo = LoadedModelInfo(
                isLoaded = false,
                backend = activeBackend,
                statusMessage = "No YOLO26 .onnx model loaded — Optical fallback active",
            )
            return modelInfo
        }

        return try {
            val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
            var backendUsed = "CPU (XNNPACK/Default)"
            val session = if (useGpu) {
                try {
                    val opts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                        addNnapi()
                    }
                    backendUsed = "NNAPI Hardware Accel"
                    env.createSession(path, opts)
                } catch (_: Throwable) {
                    val cpuOpts = OrtSession.SessionOptions().apply {
                        setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                    }
                    backendUsed = "CPU Fallback (NNAPI unavailable)"
                    env.createSession(path, cpuOpts)
                }
            } else {
                val cpuOpts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
                }
                env.createSession(path, cpuOpts)
            }

            val firstInput = session.inputNames.firstOrNull()
                ?: throw IllegalStateException("ONNX model exposes no inputs")

            val shape = try {
                val nodeInfo = session.inputInfo[firstInput]?.info as? ai.onnxruntime.TensorInfo
                val dims = nodeInfo?.shape
                if (dims != null && dims.size == 4 && dims[2] > 0) dims[2].toInt() else DEFAULT_INPUT_SIZE
            } catch (_: Exception) {
                DEFAULT_INPUT_SIZE
            }

            val meta = try {
                session.metadata.customMetadata
            } catch (_: Exception) {
                emptyMap()
            }
            val isCoco80 = YoloPostProcessor.isCoco80Metadata(meta["names"]) ||
                displayName.contains("yolo26n", ignoreCase = true) && !displayName.contains("malaysia", ignoreCase = true)
            val isEnd2End = meta["end2end"]?.equals("true", ignoreCase = true) == true

            val resolvedName = displayName.ifBlank { File(path).name }
            val modeTag = if (isCoco80) "COCO-80" else "Custom Malaysian"

            ortSession = session
            inputName = firstInput
            inputSize = shape.coerceIn(160, 1280)
            activeBackend = backendUsed
            modelInfo = LoadedModelInfo(
                isLoaded = true,
                modelName = resolvedName,
                modelPath = path,
                inputSize = inputSize,
                backend = backendUsed,
                isCoco80 = isCoco80,
                isBundledAsset = isBundled,
                isEndToEnd = isEnd2End,
                sourceLabel = sourceLabel,
                statusMessage = "$resolvedName ready ($modeTag • ${inputSize}x${inputSize})",
            )
            modelInfo
        } catch (t: Throwable) {
            closeSession()
            activeBackend = "Optical CPU"
            modelInfo = LoadedModelInfo(
                isLoaded = false,
                backend = activeBackend,
                statusMessage = "Could not load ONNX model — using Optical fallback",
                error = t.message ?: t.javaClass.simpleName,
            )
            modelInfo
        }
    }

    fun clearModel() {
        closeSession()
        activeBackend = "Optical CPU"
        modelInfo = LoadedModelInfo(
            isLoaded = false,
            backend = activeBackend,
            statusMessage = "No YOLO26 .onnx model loaded — Optical fallback active",
        )
    }

    data class DetectionBatch(
        val detections: List<RawDetection>,
        val latencyMs: Long,
        val mode: InferenceMode,
        val backend: String,
    )

    /**
     * Runs either the loaded YOLO26 ONNX session or the HSV optical fallback analyzer.
     */
    fun detect(
        bitmap: Bitmap,
        confidenceThreshold: Float,
        nmsIouThreshold: Float,
        includeVehicles: Boolean = true,
        includePedestrians: Boolean = true,
        includeRoadSigns: Boolean = true,
    ): DetectionBatch {
        val start = SystemClock.elapsedRealtime()
        val session = ortSession
        val inName = inputName
        val env = ortEnv

        if (session == null || inName == null || env == null) {
            val opticalSignals = OpticalFallbackAnalyzer.analyze(
                bitmap = bitmap,
                confidenceThreshold = confidenceThreshold,
            )
            val opticalVehicles = if (includeVehicles) {
                VehicleFallbackAnalyzer.analyze(
                    bitmap = bitmap,
                    confidenceThreshold = confidenceThreshold,
                )
            } else {
                emptyList()
            }
            val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            return DetectionBatch(
                detections = opticalSignals + opticalVehicles,
                latencyMs = latency,
                mode = InferenceMode.OPTICAL_HEURISTIC,
                backend = "Optical CPU",
            )
        }

        return try {
            val letterbox = YoloPostProcessor.computeLetterbox(bitmap.width, bitmap.height, inputSize)
            val tensorBuffer = preprocessLetterbox(bitmap, letterbox)
            val shape = longArrayOf(1, 3, inputSize.toLong(), inputSize.toLong())

            val detections = OnnxTensor.createTensor(env, tensorBuffer, shape).use { inputTensor ->
                session.run(mapOf(inName to inputTensor)).use { result ->
                    val outputValue = result.get(0)
                    if (outputValue is OnnxTensor) {
                        val outShape = outputValue.info.shape
                        val floatBuf = outputValue.floatBuffer
                        val flat = FloatArray(floatBuf.remaining())
                        floatBuf.get(flat)
                        YoloPostProcessor.decodeOutput(
                            flatOutput = flat,
                            shape = outShape,
                            labels = YoloClassLabels.LABELS,
                            letterbox = letterbox,
                            confidenceThreshold = confidenceThreshold,
                            nmsIouThreshold = nmsIouThreshold,
                            includeVehicles = includeVehicles,
                            includePedestrians = includePedestrians,
                            includeRoadSigns = includeRoadSigns,
                            preferCoco80Labels = modelInfo.isCoco80,
                        )
                    } else {
                        emptyList()
                    }
                }
            }
            val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            DetectionBatch(
                detections = detections,
                latencyMs = latency,
                mode = InferenceMode.YOLO26_ONNX,
                backend = activeBackend,
            )
        } catch (_: Throwable) {
            // Fall back cleanly if runtime encounters an incompatible tensor layout
            val opticalSignals = OpticalFallbackAnalyzer.analyze(bitmap, confidenceThreshold)
            val opticalVehicles = if (includeVehicles) {
                VehicleFallbackAnalyzer.analyze(bitmap, confidenceThreshold)
            } else {
                emptyList()
            }
            val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            DetectionBatch(
                detections = opticalSignals + opticalVehicles,
                latencyMs = latency,
                mode = InferenceMode.OPTICAL_HEURISTIC,
                backend = "Optical Fallback (ONNX err)",
            )
        }
    }

    private fun preprocessLetterbox(
        src: Bitmap,
        info: YoloPostProcessor.LetterboxInfo,
    ): FloatBuffer {
        val size = info.inputSize
        val target = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(target)
        canvas.drawColor(Color.rgb(114, 114, 114)) // Standard YOLO grey letterbox padding

        val scaledW = (src.width * info.scale).roundToInt().coerceAtLeast(1)
        val scaledH = (src.height * info.scale).roundToInt().coerceAtLeast(1)
        val resized = Bitmap.createScaledBitmap(src, scaledW, scaledH, true)
        canvas.drawBitmap(resized, info.padX, info.padY, null)
        if (resized !== src) resized.recycle()

        val pixelCount = size * size
        val pixels = reusedPixelArray?.takeIf { it.size == pixelCount }
            ?: IntArray(pixelCount).also { reusedPixelArray = it }
        target.getPixels(pixels, 0, size, 0, 0, size, size)
        target.recycle()

        val bufferSize = pixelCount * 3
        val buffer = reusedBuffer?.takeIf { it.capacity() == bufferSize }
            ?: FloatBuffer.allocate(bufferSize).also { reusedBuffer = it }
        buffer.clear()

        // NCHW RGB normalized to [0..1]
        val inv255 = 1f / 255f
        for (i in 0 until pixelCount) {
            buffer.put(((pixels[i] shr 16) and 0xFF) * inv255)
        }
        for (i in 0 until pixelCount) {
            buffer.put(((pixels[i] shr 8) and 0xFF) * inv255)
        }
        for (i in 0 until pixelCount) {
            buffer.put((pixels[i] and 0xFF) * inv255)
        }
        buffer.rewind()
        return buffer
    }

    fun closeSession() {
        try {
            ortSession?.close()
        } catch (_: Exception) {
        }
        ortSession = null
        inputName = null
    }

    companion object {
        const val DEFAULT_INPUT_SIZE = 640
        const val BUNDLED_MODEL_ASSET = "yolo26n.onnx"
        const val BUNDLED_MODEL_NAME = "yolo26n.onnx"
        const val DEFAULT_YOLO26N_URL =
            "https://huggingface.co/prithivMLmods/YOLO26-ONNX/resolve/main/yolo26n/yolo26n.onnx"
        const val MAX_DOWNLOAD_BYTES = 60L * 1024L * 1024L
    }
}
