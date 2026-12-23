package com.example.data

import android.graphics.Bitmap
import android.graphics.PointF
import android.graphics.RectF
import androidx.annotation.DrawableRes
import com.example.R

enum class ModelCategory(val label: String) {
    ALL("全部"),
    FACE("人脸与妆容"),
    SEGMENTATION("抠图与分割"),
    POSE_WARP("姿态与形变"),
    LIGHT_COLOR("光影与调色"),
    RESTORE("修复与增强"),
    DETECT_SEARCH("检测与检索"),
}

enum class EngineType(val label: String, val detailNote: String) {
    ML_KIT(
        "本地离线模型",
        "已内置离线推理模型（无需联网或远程下载），当前工作台直接在本地完成实机推理。"
    ),
    HYBRID(
        "离线模型 + 算法",
        "当前工作台结合内置离线检测/分割模型与本地实时图像处理算法协同执行，全程离线运行。"
    ),
    DSP(
        "本地离线算法",
        "全程本地离线实时像素/数学算法执行（零远程依赖）；详情页同步提供对应端侧模型的完整离线接入规范。"
    ),
}

enum class CanvasInteractionMode {
    VIEW_AND_COMPARE,
    BRUSH_MASK,
    TAP_POINT,
}

enum class SampleAsset(
    val id: String,
    val labelRes: Int,
    @DrawableRes val drawableRes: Int,
) {
    PORTRAIT("portrait", R.string.sample_portrait, R.drawable.img_sample_portrait),
    FULLBODY("fullbody", R.string.sample_fullbody, R.drawable.img_sample_fullbody),
    NIGHT("night", R.string.sample_night, R.drawable.img_sample_night),
    SCENE("scene", R.string.sample_scene, R.drawable.img_sample_scene),
}

data class SliderControlSpec(
    val key: String,
    val label: String,
    val min: Float,
    val max: Float,
    val defaultValue: Float,
    val unit: String = "",
)

data class PresetChipSpec(
    val key: String,
    val label: String,
)

data class EdgeModel(
    val id: String,
    val index: Int,
    val category: ModelCategory,
    val taskTitle: String,
    val modelName: String,
    val artifactFile: String,
    val summary: String,
    val formatTag: String,
    val runtimeEngine: String,
    val modelSizeEstimate: String,
    val recommendedAccel: String,
    val inputSpec: String,
    val outputSpec: String,
    val pipelineSteps: List<String>,
    val coreUsagePoints: List<String>,
    val optimizationTips: List<String>,
    val codeSnippet: String,
    val engineType: EngineType,
    val defaultSample: SampleAsset,
    val licenseNote: String? = null,
    val interactionMode: CanvasInteractionMode = CanvasInteractionMode.VIEW_AND_COMPARE,
    val sliders: List<SliderControlSpec> = emptyList(),
    val presets: List<PresetChipSpec> = emptyList(),
    val defaultPreset: String? = null,
    val supportsBackgroundLock: Boolean = false,
)

// Structured overlays returned by on-device engines (all coords normalized 0..1 relative to image)
data class DetectedFaceBox(
    val box: RectF,
    val landmarks: List<Pair<String, PointF>>,
    val contours: List<Pair<String, List<PointF>>>,
    val smileProb: Float?,
    val leftEyeOpenProb: Float?,
    val rightEyeOpenProb: Float?,
    val headEulerY: Float,
    val headEulerZ: Float,
    val trackingId: Int?,
    val cropBitmap: Bitmap? = null,
)

data class DetectedPoseData(
    val points: List<PosePoint>,
    val bones: List<Pair<Int, Int>>,
)

data class PosePoint(
    val type: Int,
    val x: Float,
    val y: Float,
    val likelihood: Float,
)

data class DetectedObjectBox(
    val box: RectF,
    val label: String,
    val confidence: Float,
    val trackingId: Int?,
)

data class RecognizedTextLine(
    val text: String,
    val box: RectF,
    val confidence: Float?,
)

data class RecognizedBarcode(
    val rawValue: String,
    val formatLabel: String,
    val box: RectF,
)

data class QualityReport(
    val overallScore: Int,
    val sharpnessScore: Int,
    val exposureScore: Int,
    val contrastScore: Int,
    val saturationScore: Int,
    val compositionScore: Int,
    val brightnessMean: Int,
    val dynamicRange: Int,
    val verdict: String,
)

data class SimilarityMatch(
    val sample: SampleAsset,
    val similarity: Float,
    val note: String,
)

data class WorkbenchOutput(
    val processedBitmap: Bitmap? = null,
    val overlayMaskBitmap: Bitmap? = null,
    val faces: List<DetectedFaceBox> = emptyList(),
    val poses: List<DetectedPoseData> = emptyList(),
    val objects: List<DetectedObjectBox> = emptyList(),
    val textLines: List<RecognizedTextLine> = emptyList(),
    val barcodes: List<RecognizedBarcode> = emptyList(),
    val qualityReport: QualityReport? = null,
    val similarityMatches: List<SimilarityMatch> = emptyList(),
    val tapPointNormalized: PointF? = null,
    val statusSummary: String = "",
    val latencyMs: Long = 0L,
    val infoItems: List<Pair<String, String>> = emptyList(),
    val isLiveMlKitUsed: Boolean = false,
)
