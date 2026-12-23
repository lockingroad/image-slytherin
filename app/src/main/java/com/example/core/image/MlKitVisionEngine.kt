package com.example.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.PointF
import android.graphics.RectF
import android.media.FaceDetector as AndroidFaceDetector
import android.util.Log
import com.example.data.DetectedFaceBox
import com.example.data.DetectedObjectBox
import com.example.data.DetectedPoseData
import com.example.data.PosePoint
import com.example.data.RecognizedBarcode
import com.example.data.RecognizedTextLine
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceContour
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import com.google.mlkit.vision.face.FaceLandmark
import com.google.mlkit.vision.objects.ObjectDetection
import com.google.mlkit.vision.objects.defaults.ObjectDetectorOptions
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.google.mlkit.vision.segmentation.Segmentation
import com.google.mlkit.vision.segmentation.selfie.SelfieSegmenterOptions
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sqrt

/**
 * 100% local offline bundled ML Kit vision engine — all 6 models (Face, Selfie Segmentation,
 * 33-pt Pose, Multi-Object, Chinese+English OCR, Barcode/QR) are packaged directly in the APK
 * with zero remote downloads and zero network access.
 */
object MlKitVisionEngine {

    private const val TAG = "MlKitVisionEngine"

    private val fastFaceOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .setMinFaceSize(0.08f)
        .enableTracking()
        .build()

    private val contourFaceOptions = FaceDetectorOptions.Builder()
        .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
        .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
        .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
        .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
        .setMinFaceSize(0.08f)
        .build()

    private val selfieOptions = SelfieSegmenterOptions.Builder()
        .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
        .build()

    private val poseOptions = PoseDetectorOptions.Builder()
        .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
        .build()

    private val objectOptions = ObjectDetectorOptions.Builder()
        .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
        .enableMultipleObjects()
        .enableClassification()
        .build()

    private val chineseTextRecognizer by lazy {
        TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
    }

    private val barcodeScanner by lazy {
        BarcodeScanning.getClient()
    }

    private val poseBonePairs = listOf(
        PoseLandmark.LEFT_SHOULDER to PoseLandmark.RIGHT_SHOULDER,
        PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_ELBOW,
        PoseLandmark.LEFT_ELBOW to PoseLandmark.LEFT_WRIST,
        PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_ELBOW,
        PoseLandmark.RIGHT_ELBOW to PoseLandmark.RIGHT_WRIST,
        PoseLandmark.LEFT_SHOULDER to PoseLandmark.LEFT_HIP,
        PoseLandmark.RIGHT_SHOULDER to PoseLandmark.RIGHT_HIP,
        PoseLandmark.LEFT_HIP to PoseLandmark.RIGHT_HIP,
        PoseLandmark.LEFT_HIP to PoseLandmark.LEFT_KNEE,
        PoseLandmark.LEFT_KNEE to PoseLandmark.LEFT_ANKLE,
        PoseLandmark.RIGHT_HIP to PoseLandmark.RIGHT_KNEE,
        PoseLandmark.RIGHT_KNEE to PoseLandmark.RIGHT_ANKLE,
        PoseLandmark.LEFT_EAR to PoseLandmark.LEFT_EYE,
        PoseLandmark.RIGHT_EAR to PoseLandmark.RIGHT_EYE,
        PoseLandmark.LEFT_EYE to PoseLandmark.NOSE,
        PoseLandmark.RIGHT_EYE to PoseLandmark.NOSE,
    )

    suspend fun detectFaces(
        bitmap: Bitmap,
        withContours: Boolean,
        cropAlignedRoi: Boolean = false,
    ): List<DetectedFaceBox> {
        val mlKitFaces = try {
            val detector = FaceDetection.getClient(if (withContours) contourFaceOptions else fastFaceOptions)
            val input = InputImage.fromBitmap(bitmap, 0)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            suspendCancellableCoroutine<List<DetectedFaceBox>?> { cont ->
                detector.process(input)
                    .addOnSuccessListener { faces ->
                        val mapped = faces.map { face ->
                            val rect = RectF(
                                (face.boundingBox.left / w).coerceIn(0f, 1f),
                                (face.boundingBox.top / h).coerceIn(0f, 1f),
                                (face.boundingBox.right / w).coerceIn(0f, 1f),
                                (face.boundingBox.bottom / h).coerceIn(0f, 1f),
                            )
                            val landmarks = listOfNotNull(
                                FaceLandmark.LEFT_EYE to "左眼",
                                FaceLandmark.RIGHT_EYE to "右眼",
                                FaceLandmark.NOSE_BASE to "鼻尖",
                                FaceLandmark.LEFT_CHEEK to "左颊",
                                FaceLandmark.RIGHT_CHEEK to "右颊",
                                FaceLandmark.MOUTH_LEFT to "嘴角L",
                                FaceLandmark.MOUTH_RIGHT to "嘴角R",
                                FaceLandmark.MOUTH_BOTTOM to "下唇",
                            ).mapNotNull { (type, label) ->
                                face.getLandmark(type)?.position?.let { pt ->
                                    label to PointF(pt.x / w, pt.y / h)
                                }
                            }

                            val contours = if (withContours) {
                                listOf(
                                    FaceContour.FACE to "FACE",
                                    FaceContour.LEFT_EYEBROW_TOP to "LEFT_BROW",
                                    FaceContour.RIGHT_EYEBROW_TOP to "RIGHT_BROW",
                                    FaceContour.LEFT_EYE to "LEFT_EYE",
                                    FaceContour.RIGHT_EYE to "RIGHT_EYE",
                                    FaceContour.UPPER_LIP_TOP to "UPPER_LIP",
                                    FaceContour.LOWER_LIP_BOTTOM to "LOWER_LIP",
                                    FaceContour.NOSE_BRIDGE to "NOSE_BRIDGE",
                                    FaceContour.NOSE_BOTTOM to "NOSE_BOTTOM",
                                ).mapNotNull { (type, label) ->
                                    face.getContour(type)?.points?.takeIf { it.isNotEmpty() }?.let { pts ->
                                        label to pts.map { PointF(it.x / w, it.y / h) }
                                    }
                                }
                            } else emptyList()

                            val crop = if (cropAlignedRoi) {
                                ImagePipeline.cropFaceRoi(bitmap, rect.left, rect.top, rect.right, rect.bottom)
                            } else null

                            DetectedFaceBox(
                                box = rect,
                                landmarks = landmarks,
                                contours = contours,
                                smileProb = face.smilingProbability,
                                leftEyeOpenProb = face.leftEyeOpenProbability,
                                rightEyeOpenProb = face.rightEyeOpenProbability,
                                headEulerY = face.headEulerAngleY,
                                headEulerZ = face.headEulerAngleZ,
                                trackingId = face.trackingId,
                                cropBitmap = crop,
                            )
                        }
                        detector.close()
                        cont.resume(mapped)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit face detection failed, falling back to Android FaceDetector", e)
                        detector.close()
                        cont.resume(null)
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit face detection unavailable, falling back to Android FaceDetector", e)
            null
        }

        if (mlKitFaces != null && mlKitFaces.isNotEmpty()) {
            return mlKitFaces
        }
        val sdkFaces = detectFacesWithAndroidSdk(bitmap, withContours, cropAlignedRoi)
        return if (sdkFaces.isNotEmpty()) sdkFaces else (mlKitFaces ?: emptyList())
    }

    private fun detectFacesWithAndroidSdk(
        bitmap: Bitmap,
        withContours: Boolean,
        cropAlignedRoi: Boolean,
    ): List<DetectedFaceBox> {
        return try {
            val evenW = (bitmap.width / 2) * 2
            val evenH = (bitmap.height / 2) * 2
            if (evenW < 32 || evenH < 32) return emptyList()
            val rgb565 = Bitmap.createBitmap(evenW, evenH, Bitmap.Config.RGB_565)
            Canvas(rgb565).drawBitmap(bitmap, 0f, 0f, null)
            val maxFaces = 5
            val results = arrayOfNulls<AndroidFaceDetector.Face>(maxFaces)
            val count = AndroidFaceDetector(evenW, evenH, maxFaces).findFaces(rgb565, results)
            rgb565.recycle()
            if (count <= 0) return emptyList()

            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            (0 until count).mapNotNull { i ->
                val f = results[i] ?: return@mapNotNull null
                val mid = PointF()
                f.getMidPoint(mid)
                val eyeDist = f.eyesDistance().coerceAtLeast(16f)
                val halfW = eyeDist * 1.25f
                val topY = mid.y - eyeDist * 1.15f
                val bottomY = mid.y + eyeDist * 1.65f
                val rect = RectF(
                    ((mid.x - halfW) / w).coerceIn(0f, 1f),
                    (topY / h).coerceIn(0f, 1f),
                    ((mid.x + halfW) / w).coerceIn(0f, 1f),
                    (bottomY / h).coerceIn(0f, 1f),
                )
                val leftEye = PointF(((mid.x - eyeDist * 0.5f) / w).coerceIn(0f, 1f), (mid.y / h).coerceIn(0f, 1f))
                val rightEye = PointF(((mid.x + eyeDist * 0.5f) / w).coerceIn(0f, 1f), (mid.y / h).coerceIn(0f, 1f))
                val nose = PointF((mid.x / w).coerceIn(0f, 1f), ((mid.y + eyeDist * 0.52f) / h).coerceIn(0f, 1f))
                val mouthL = PointF(((mid.x - eyeDist * 0.42f) / w).coerceIn(0f, 1f), ((mid.y + eyeDist * 1.02f) / h).coerceIn(0f, 1f))
                val mouthR = PointF(((mid.x + eyeDist * 0.42f) / w).coerceIn(0f, 1f), ((mid.y + eyeDist * 1.02f) / h).coerceIn(0f, 1f))
                val mouthB = PointF((mid.x / w).coerceIn(0f, 1f), ((mid.y + eyeDist * 1.16f) / h).coerceIn(0f, 1f))

                val landmarks = listOf(
                    "左眼" to leftEye,
                    "右眼" to rightEye,
                    "鼻尖" to nose,
                    "嘴角L" to mouthL,
                    "嘴角R" to mouthR,
                    "下唇" to mouthB,
                )
                val contours = if (withContours) {
                    val oval = (0 until 16).map { idx ->
                        val ang = idx * (2.0 * Math.PI / 16.0)
                        val cx = rect.centerX()
                        val cy = rect.centerY()
                        PointF(
                            (cx + kotlin.math.cos(ang).toFloat() * rect.width() * 0.48f).coerceIn(0f, 1f),
                            (cy + kotlin.math.sin(ang).toFloat() * rect.height() * 0.48f).coerceIn(0f, 1f),
                        )
                    }
                    val lip = listOf(
                        mouthL,
                        PointF((mid.x / w).coerceIn(0f, 1f), ((mid.y + eyeDist * 0.94f) / h).coerceIn(0f, 1f)),
                        mouthR,
                        mouthB,
                    )
                    listOf("FACE" to oval, "UPPER_LIP" to lip)
                } else emptyList()

                val crop = if (cropAlignedRoi) {
                    ImagePipeline.cropFaceRoi(bitmap, rect.left, rect.top, rect.right, rect.bottom)
                } else null

                DetectedFaceBox(
                    box = rect,
                    landmarks = landmarks,
                    contours = contours,
                    smileProb = null,
                    leftEyeOpenProb = null,
                    rightEyeOpenProb = null,
                    headEulerY = f.pose(AndroidFaceDetector.Face.EULER_Y),
                    headEulerZ = f.pose(AndroidFaceDetector.Face.EULER_Z),
                    trackingId = i + 1,
                    cropBitmap = crop,
                )
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Android SDK FaceDetector fallback failed", e)
            emptyList()
        }
    }

    suspend fun segmentSelfie(bitmap: Bitmap): FloatArray {
        val mlKitMask = try {
            val segmenter = Segmentation.getClient(selfieOptions)
            val input = InputImage.fromBitmap(bitmap, 0)
            suspendCancellableCoroutine<FloatArray?> { cont ->
                segmenter.process(input)
                    .addOnSuccessListener { mask ->
                        val buffer = mask.buffer
                        buffer.rewind()
                        val mw = mask.width
                        val mh = mask.height
                        val lowRes = FloatArray(mw * mh)
                        for (i in lowRes.indices) {
                            lowRes[i] = buffer.float.coerceIn(0f, 1f)
                        }
                        val full = if (mw == bitmap.width && mh == bitmap.height) {
                            lowRes
                        } else {
                            val out = FloatArray(bitmap.width * bitmap.height)
                            for (y in 0 until bitmap.height) {
                                val sy = (y * mh / bitmap.height).coerceIn(0, mh - 1)
                                for (x in 0 until bitmap.width) {
                                    val sx = (x * mw / bitmap.width).coerceIn(0, mw - 1)
                                    out[y * bitmap.width + x] = lowRes[sy * mw + sx]
                                }
                            }
                            out
                        }
                        segmenter.close()
                        cont.resume(full)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit selfie segmentation failed, using local fallback", e)
                        segmenter.close()
                        cont.resume(null)
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit selfie segmentation unavailable, using local fallback", e)
            null
        }
        return mlKitMask ?: estimateSubjectMaskHeuristic(bitmap)
    }

    suspend fun detectPose(bitmap: Bitmap): DetectedPoseData? {
        val mlKitPose = try {
            val detector = PoseDetection.getClient(poseOptions)
            val input = InputImage.fromBitmap(bitmap, 0)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            suspendCancellableCoroutine<DetectedPoseData?> { cont ->
                detector.process(input)
                    .addOnSuccessListener { pose ->
                        val landmarks = pose.allPoseLandmarks
                        if (landmarks.isEmpty()) {
                            detector.close()
                            cont.resume(null)
                            return@addOnSuccessListener
                        }
                        val points = landmarks.map { lm ->
                            PosePoint(
                                type = lm.landmarkType,
                                x = (lm.position.x / w).coerceIn(0f, 1f),
                                y = (lm.position.y / h).coerceIn(0f, 1f),
                                likelihood = lm.inFrameLikelihood,
                            )
                        }
                        detector.close()
                        cont.resume(DetectedPoseData(points = points, bones = poseBonePairs))
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit pose detection failed", e)
                        detector.close()
                        cont.resume(null)
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit pose detection unavailable", e)
            null
        }
        return mlKitPose
    }

    suspend fun detectObjects(bitmap: Bitmap): List<DetectedObjectBox> {
        val mlKitObjects = try {
            val detector = ObjectDetection.getClient(objectOptions)
            val input = InputImage.fromBitmap(bitmap, 0)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            suspendCancellableCoroutine<List<DetectedObjectBox>?> { cont ->
                detector.process(input)
                    .addOnSuccessListener { list ->
                        val mapped = list.map { obj ->
                            val topLabel = obj.labels.maxByOrNull { it.confidence }
                            DetectedObjectBox(
                                box = RectF(
                                    (obj.boundingBox.left / w).coerceIn(0f, 1f),
                                    (obj.boundingBox.top / h).coerceIn(0f, 1f),
                                    (obj.boundingBox.right / w).coerceIn(0f, 1f),
                                    (obj.boundingBox.bottom / h).coerceIn(0f, 1f),
                                ),
                                label = topLabel?.text ?: "主体目标",
                                confidence = topLabel?.confidence ?: 0.78f,
                                trackingId = obj.trackingId,
                            )
                        }
                        detector.close()
                        cont.resume(mapped)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit object detection failed, using local saliency fallback", e)
                        detector.close()
                        cont.resume(null)
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit object detection unavailable, using local saliency fallback", e)
            null
        }
        if (mlKitObjects != null && mlKitObjects.isNotEmpty()) {
            return mlKitObjects
        }
        return detectObjectsHeuristic(bitmap)
    }

    private fun estimateSubjectMaskHeuristic(bitmap: Bitmap): FloatArray {
        val w = bitmap.width
        val h = bitmap.height
        val pixels = IntArray(w * h)
        bitmap.getPixels(pixels, 0, w, 0, 0, w, h)
        var br = 0f; var bg = 0f; var bb = 0f; var cnt = 0
        for (x in 0 until w step max(1, w / 40)) {
            val top = pixels[x]
            val bot = pixels[(h - 1) * w + x]
            br += ((top shr 16) and 0xFF) + ((bot shr 16) and 0xFF)
            bg += ((top shr 8) and 0xFF) + ((bot shr 8) and 0xFF)
            bb += (top and 0xFF) + (bot and 0xFF)
            cnt += 2
        }
        br /= cnt; bg /= cnt; bb /= cnt
        val out = FloatArray(w * h)
        for (y in 0 until h) {
            val ny = (y.toFloat() / h - 0.5f) * 2f
            for (x in 0 until w) {
                val nx = (x.toFloat() / w - 0.5f) * 2f
                val distCenter = sqrt(nx * nx * 1.1f + ny * ny * 0.72f)
                val centerPrior = (1f - distCenter).coerceIn(0f, 1f).pow(0.9f)
                val c = pixels[y * w + x]
                val colorDiff = (abs(((c shr 16) and 0xFF) - br) +
                    abs(((c shr 8) and 0xFF) - bg) +
                    abs((c and 0xFF) - bb)) / 420f
                out[y * w + x] = (centerPrior * 0.58f + colorDiff.coerceIn(0f, 1f) * 0.55f).coerceIn(0f, 1f)
            }
        }
        return out
    }

    private fun detectObjectsHeuristic(bitmap: Bitmap): List<DetectedObjectBox> {
        val mask = estimateSubjectMaskHeuristic(bitmap)
        val w = bitmap.width
        val h = bitmap.height
        var minX = w; var minY = h; var maxX = 0; var maxY = 0; var count = 0
        for (y in 0 until h step 2) {
            for (x in 0 until w step 2) {
                if (mask[y * w + x] > 0.62f) {
                    minX = min(minX, x); maxX = max(maxX, x)
                    minY = min(minY, y); maxY = max(maxY, y)
                    count++
                }
            }
        }
        if (count < 20) return emptyList()
        return listOf(
            DetectedObjectBox(
                box = RectF(
                    (minX.toFloat() / w).coerceIn(0f, 1f),
                    (minY.toFloat() / h).coerceIn(0f, 1f),
                    (maxX.toFloat() / w).coerceIn(0f, 1f),
                    (maxY.toFloat() / h).coerceIn(0f, 1f),
                ),
                label = "显著主体区域",
                confidence = 0.84f,
                trackingId = 1,
            )
        )
    }

    suspend fun recognizeText(bitmap: Bitmap): List<RecognizedTextLine> {
        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            suspendCancellableCoroutine { cont ->
                chineseTextRecognizer.process(input)
                    .addOnSuccessListener { result ->
                        val lines = result.textBlocks.flatMap { block ->
                            block.lines.mapNotNull { line ->
                                val box = line.boundingBox ?: return@mapNotNull null
                                RecognizedTextLine(
                                    text = line.text,
                                    box = RectF(
                                        (box.left / w).coerceIn(0f, 1f),
                                        (box.top / h).coerceIn(0f, 1f),
                                        (box.right / w).coerceIn(0f, 1f),
                                        (box.bottom / h).coerceIn(0f, 1f),
                                    ),
                                    confidence = line.confidence,
                                )
                            }
                        }
                        cont.resume(lines)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit OCR failed", e)
                        cont.resume(emptyList())
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit OCR unavailable", e)
            emptyList()
        }
    }

    suspend fun scanBarcodes(bitmap: Bitmap): List<RecognizedBarcode> {
        return try {
            val input = InputImage.fromBitmap(bitmap, 0)
            val w = bitmap.width.toFloat()
            val h = bitmap.height.toFloat()
            suspendCancellableCoroutine { cont ->
                barcodeScanner.process(input)
                    .addOnSuccessListener { codes ->
                        val mapped = codes.mapNotNull { code ->
                            val box = code.boundingBox ?: return@mapNotNull null
                            val value = code.rawValue ?: code.displayValue ?: return@mapNotNull null
                            RecognizedBarcode(
                                rawValue = value,
                                formatLabel = formatBarcodeType(code.format),
                                box = RectF(
                                    (box.left / w).coerceIn(0f, 1f),
                                    (box.top / h).coerceIn(0f, 1f),
                                    (box.right / w).coerceIn(0f, 1f),
                                    (box.bottom / h).coerceIn(0f, 1f),
                                ),
                            )
                        }
                        cont.resume(mapped)
                    }
                    .addOnFailureListener { e ->
                        Log.w(TAG, "Offline ML Kit barcode scan failed", e)
                        cont.resume(emptyList())
                    }
            }
        } catch (e: Throwable) {
            Log.w(TAG, "Offline ML Kit barcode scan unavailable", e)
            emptyList()
        }
    }

    private fun formatBarcodeType(format: Int): String = when (format) {
        Barcode.FORMAT_QR_CODE -> "QR Code"
        Barcode.FORMAT_EAN_13 -> "EAN-13"
        Barcode.FORMAT_EAN_8 -> "EAN-8"
        Barcode.FORMAT_CODE_128 -> "Code 128"
        Barcode.FORMAT_CODE_39 -> "Code 39"
        Barcode.FORMAT_UPC_A -> "UPC-A"
        Barcode.FORMAT_PDF417 -> "PDF417"
        Barcode.FORMAT_DATA_MATRIX -> "Data Matrix"
        else -> "Barcode"
    }
}
