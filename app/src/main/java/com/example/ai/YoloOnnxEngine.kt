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
import java.nio.FloatBuffer
import kotlin.math.roundToInt

data class LoadedModelInfo(
    val isLoaded: Boolean = false,
    val modelName: String = "",
    val modelPath: String = "",
    val inputSize: Int = 640,
    val backend: String = "CPU (Optical Fallback)",
    val statusMessage: String = "No custom YOLO26 .onnx model loaded",
    val error: String? = null,
)

/**
 * Manages real ONNX Runtime Mobile inference for imported YOLO26 models.
 * Handles letterboxing, NCHW Float32 normalization, optional NNAPI/GPU delegate with
 * graceful CPU fallback, and automatic fallback to [OpticalFallbackAnalyzer] when
 * no `.onnx` model has been imported yet.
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

            loadModel(targetFile.absolutePath, safeName, useGpu)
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
    fun loadModel(path: String, displayName: String, useGpu: Boolean): LoadedModelInfo {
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

            ortSession = session
            inputName = firstInput
            inputSize = shape.coerceIn(160, 1280)
            activeBackend = backendUsed
            modelInfo = LoadedModelInfo(
                isLoaded = true,
                modelName = displayName.ifBlank { File(path).name },
                modelPath = path,
                inputSize = inputSize,
                backend = backendUsed,
                statusMessage = "YOLO26 ONNX model ready (${inputSize}x${inputSize})",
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
    ): DetectionBatch {
        val start = SystemClock.elapsedRealtime()
        val session = ortSession
        val inName = inputName
        val env = ortEnv

        if (session == null || inName == null || env == null) {
            val optical = OpticalFallbackAnalyzer.analyze(
                bitmap = bitmap,
                confidenceThreshold = confidenceThreshold,
            )
            val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            return DetectionBatch(
                detections = optical,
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
            val optical = OpticalFallbackAnalyzer.analyze(bitmap, confidenceThreshold)
            val latency = (SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)
            DetectionBatch(
                detections = optical,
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
    }
}
