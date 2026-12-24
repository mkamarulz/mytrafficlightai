package com.example.ai

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Rect
import com.example.domain.model.AgeGroup
import com.example.domain.model.FaceDetectionResult
import com.example.domain.model.NormalizedRect
import com.example.domain.model.classifyAgeGroup
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetector
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.concurrent.TimeUnit
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Strictly on-device face detection + Child/Adult estimated age-group classification engine.
 *
 * - Face detector: Google ML Kit Face Detection (bundled offline, zero network calls).
 * - Age estimator: Bundled `assets/face_age_small.onnx` (FastFace MobileNetV3-Small INT8, Apache 2.0,
 *   112x112 ImageNet-normalized NCHW RGB input `'image'`, numeric expected age output `'age'`).
 * - Privacy: All face crops are processed strictly in memory and immediately recycled — no images
 *   are ever written to disk or uploaded.
 */
class FaceAgeEngine(private val context: Context) {

    private var ortEnv: OrtEnvironment? = null
    private var ortSession: OrtSession? = null
    private var detector: FaceDetector? = null
    private var isModelReady = false
    private var lastResults: List<FaceDetectionResult> = emptyList()
    private var nextFallbackId = 1

    private val reusedPixels = IntArray(INPUT_SIZE * INPUT_SIZE)
    private val reusedBuffer = FloatBuffer.allocate(3 * INPUT_SIZE * INPUT_SIZE)

    fun isReady(): Boolean = isModelReady

    @Synchronized
    fun ensureInitialized(): Boolean {
        if (isModelReady && detector != null && ortSession != null) return true
        return try {
            if (detector == null) {
                val options = FaceDetectorOptions.Builder()
                    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
                    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_NONE)
                    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_NONE)
                    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_NONE)
                    .setMinFaceSize(0.08f)
                    .enableTracking()
                    .build()
                detector = FaceDetection.getClient(options)
            }

            if (ortSession == null) {
                val modelsDir = File(context.filesDir, "models").apply { mkdirs() }
                val targetFile = File(modelsDir, MODEL_NAME)
                val assetSize = try {
                    context.assets.openFd(MODEL_ASSET).use { it.length }
                } catch (_: Exception) {
                    -1L
                }
                if (!targetFile.exists() || targetFile.length() == 0L || (assetSize > 0L && targetFile.length() != assetSize)) {
                    val tempFile = File(modelsDir, "extracting_$MODEL_NAME")
                    context.assets.open(MODEL_ASSET).use { input ->
                        FileOutputStream(tempFile).use { output ->
                            input.copyTo(output, bufferSize = 32 * 1024)
                        }
                    }
                    if (targetFile.exists()) targetFile.delete()
                    if (!tempFile.renameTo(targetFile)) {
                        tempFile.copyTo(targetFile, overwrite = true)
                        tempFile.delete()
                    }
                }
                val env = ortEnv ?: OrtEnvironment.getEnvironment().also { ortEnv = it }
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(2)
                }
                ortSession = env.createSession(targetFile.absolutePath, opts)
            }
            isModelReady = detector != null && ortSession != null
            isModelReady
        } catch (_: Throwable) {
            isModelReady = false
            false
        }
    }

    /**
     * Detects faces in [bitmap] and estimates Child (< 18) vs Adult (>= 18) age group in memory.
     * Callers may safely invoke this on a background analyzer thread.
     */
    fun detectFaces(bitmap: Bitmap): List<FaceDetectionResult> {
        if (!ensureInitialized()) return emptyList()
        val activeDetector = detector ?: return emptyList()
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return emptyList()

        return try {
            val image = InputImage.fromBitmap(bitmap, 0)
            val faces = Tasks.await(activeDetector.process(image), 600L, TimeUnit.MILLISECONDS)
            val results = ArrayList<FaceDetectionResult>(min(faces.size, MAX_FACES_PER_FRAME))

            for (face in faces.take(MAX_FACES_PER_FRAME)) {
                val bounds = face.boundingBox
                val normBox = NormalizedRect(
                    left = (bounds.left.toFloat() / width).coerceIn(0f, 1f),
                    top = (bounds.top.toFloat() / height).coerceIn(0f, 1f),
                    right = (bounds.right.toFloat() / width).coerceIn(0f, 1f),
                    bottom = (bounds.bottom.toFloat() / height).coerceIn(0f, 1f),
                )
                if (normBox.width < 0.03f || normBox.height < 0.03f) continue

                val estimatedAge = estimateAgeFromCrop(bitmap, bounds)
                val ageGroup = if (estimatedAge != null) classifyAgeGroup(estimatedAge) else AgeGroup.UNKNOWN
                val trackingId = face.trackingId ?: (nextFallbackId++ % 999)
                results.add(
                    FaceDetectionResult(
                        trackingId = trackingId,
                        box = normBox,
                        estimatedAge = estimatedAge ?: -1f,
                        ageGroup = ageGroup,
                        confidence = if (ageGroup == AgeGroup.UNKNOWN) 0.5f else 0.85f,
                    )
                )
            }
            lastResults = results
            results
        } catch (_: Throwable) {
            lastResults
        }
    }

    @Synchronized
    private fun estimateAgeFromCrop(source: Bitmap, rawBounds: Rect): Float? {
        val session = ortSession ?: return null
        val env = ortEnv ?: return null

        val marginX = (rawBounds.width() * FACE_CROP_MARGIN).roundToInt()
        val marginY = (rawBounds.height() * FACE_CROP_MARGIN).roundToInt()
        val cropLeft = max(0, rawBounds.left - marginX)
        val cropTop = max(0, rawBounds.top - marginY)
        val cropRight = min(source.width, rawBounds.right + marginX)
        val cropBottom = min(source.height, rawBounds.bottom + marginY)
        val cropW = cropRight - cropLeft
        val cropH = cropBottom - cropTop
        if (cropW < 16 || cropH < 16) return null

        var cropped: Bitmap? = null
        var resized: Bitmap? = null
        return try {
            cropped = Bitmap.createBitmap(source, cropLeft, cropTop, cropW, cropH)
            resized = Bitmap.createScaledBitmap(cropped, INPUT_SIZE, INPUT_SIZE, true)
            resized.getPixels(reusedPixels, 0, INPUT_SIZE, 0, 0, INPUT_SIZE, INPUT_SIZE)

            val pixelCount = INPUT_SIZE * INPUT_SIZE
            reusedBuffer.clear()
            val inv255 = 1f / 255f
            // NCHW RGB with exact PyTorch ImageNet normalization matching FastFace quant params
            for (i in 0 until pixelCount) {
                val r = ((reusedPixels[i] shr 16) and 0xFF) * inv255
                reusedBuffer.put((r - MEAN_R) / STD_R)
            }
            for (i in 0 until pixelCount) {
                val g = ((reusedPixels[i] shr 8) and 0xFF) * inv255
                reusedBuffer.put((g - MEAN_G) / STD_G)
            }
            for (i in 0 until pixelCount) {
                val b = (reusedPixels[i] and 0xFF) * inv255
                reusedBuffer.put((b - MEAN_B) / STD_B)
            }
            reusedBuffer.rewind()

            val shape = longArrayOf(1, 3, INPUT_SIZE.toLong(), INPUT_SIZE.toLong())
            OnnxTensor.createTensor(env, reusedBuffer, shape).use { inputTensor ->
                session.run(mapOf(INPUT_NAME to inputTensor), setOf(OUTPUT_AGE)).use { result ->
                    val ageTensor = result.get(OUTPUT_AGE).orElse(null) as? OnnxTensor ?: return null
                    val buf = ageTensor.floatBuffer
                    if (!buf.hasRemaining()) return null
                    val age = buf.get()
                    if (age.isNaN() || age.isInfinite()) null else age.coerceIn(0f, 100f)
                }
            }
        } catch (_: Throwable) {
            null
        } finally {
            if (resized != null && resized !== cropped && resized !== source) resized.recycle()
            if (cropped != null && cropped !== source) cropped.recycle()
        }
    }

    @Synchronized
    fun close() {
        try {
            detector?.close()
        } catch (_: Exception) {
        }
        detector = null
        try {
            ortSession?.close()
        } catch (_: Exception) {
        }
        ortSession = null
        isModelReady = false
        lastResults = emptyList()
    }

    companion object {
        const val MODEL_ASSET = "face_age_small.onnx"
        const val MODEL_NAME = "face_age_small.onnx"
        private const val INPUT_NAME = "image"
        private const val OUTPUT_AGE = "age"
        private const val INPUT_SIZE = 112
        private const val FACE_CROP_MARGIN = 0.2f
        private const val MAX_FACES_PER_FRAME = 6

        // ImageNet normalization confirmed against ONNX image_QuantizeLinear (scale=0.01865845, zp=114)
        private const val MEAN_R = 0.485f
        private const val MEAN_G = 0.456f
        private const val MEAN_B = 0.406f
        private const val STD_R = 0.229f
        private const val STD_G = 0.224f
        private const val STD_B = 0.225f
    }
}
