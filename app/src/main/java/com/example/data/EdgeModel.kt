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
        "ML Kit",
        "优先使用 ML Kit。本次结果与备用算法以工作台标注为准。"
    ),
    HYBRID(
        "混合处理",
        "本地像素处理，可结合 ML Kit 检测或分割。本次来源见工作台。"
    ),
    DSP(
        "本地算法",
        "使用本地像素或统计算法，不加载参考模型权重。"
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
    val implementation: String,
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
    val confidence: Float?,
    val trackingId: Int?,
)

data class RecognizedTextLine(
    val text: String,
    val box: RectF,
    val confidence: Float?,
)

enum class TextInk { AUTO, BLACK, WHITE }
enum class TextAlignment { LEFT, CENTER, RIGHT }

data class TextEditRegion(
    val box: RectF,
    val recognizedText: String,
    val replacementText: String = recognizedText,
    val modified: Boolean = false,
    val alignment: TextAlignment = TextAlignment.CENTER,
    val ink: TextInk = TextInk.AUTO,
    val fontScale: Float = 1f,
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

enum class VisionOutcome(val label: String) {
    SUCCESS("成功"), EMPTY("无结果"), FAILED("失败")
}

data class VisionStep(val engine: String, val outcome: VisionOutcome) {
    val description: String get() = "$engine：${outcome.label}"
}

data class VisionResult<T>(val value: T, val steps: List<VisionStep>)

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
    val visionSteps: List<VisionStep> = emptyList(),
)
