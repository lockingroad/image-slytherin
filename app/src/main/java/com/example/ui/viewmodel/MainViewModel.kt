package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.RectF
import android.net.Uri
import android.os.SystemClock
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.core.image.ImagePipeline
import com.example.core.image.ImageProcessors
import com.example.core.image.TextEditProcessor
import com.example.core.image.MlKitVisionEngine
import com.example.core.image.orFallback
import com.example.data.DetectedFaceBox
import com.example.data.EdgeModel
import com.example.data.EdgeModelCatalog
import com.example.data.ModelCategory
import com.example.data.SampleAsset
import com.example.data.TextEditRegion
import com.example.data.TextAlignment
import com.example.data.TextInk
import com.example.data.VisionOutcome
import com.example.data.VisionResult
import com.example.data.WorkbenchOutput
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

private val Context.edgeVisionStore by preferencesDataStore(name = "edge_vision_prefs")

data class MainUiState(
    val searchQuery: String = "",
    val selectedCategory: ModelCategory = ModelCategory.ALL,
    val darkTheme: Boolean = false,
    val favoriteIds: Set<String> = emptySet(),
    val activeModelId: String? = null,
    val currentSample: SampleAsset? = SampleAsset.PORTRAIT,
    val isCustomPhoto: Boolean = false,
    val originalBitmap: Bitmap? = null,
    val output: WorkbenchOutput = WorkbenchOutput(),
    val isProcessing: Boolean = false,
    val errorMessage: String? = null,
    val sliderValues: Map<String, Float> = emptyMap(),
    val activePreset: String? = null,
    val backgroundLockEnabled: Boolean = true,
    val showOverlays: Boolean = true,
    val compareEnabled: Boolean = true,
    val brushStrokes: List<List<PointF>> = emptyList(),
    val textEdits: List<TextEditRegion> = emptyList(),
    val selectedTextIndex: Int? = null,
)

// All requests and state commits run on the ViewModel main scope.
internal class LatestRequest(private val scope: CoroutineScope) {
    private var job: Job? = null

    fun cancel() = job?.cancel()

    fun <T> start(
        work: suspend () -> T,
        onError: (Exception) -> Unit,
        onCancelled: () -> Unit,
        onSuccess: (T) -> Unit,
    ) {
        cancel()
        job = scope.launch {
            val result = try {
                work()
            } catch (e: CancellationException) {
                if (isActive) onCancelled()
                throw e
            } catch (e: Exception) {
                ensureActive()
                onError(e)
                return@launch
            }
            ensureActive()
            onSuccess(result)
        }
    }
}

internal class ImageAnalysis(
    val bitmap: Bitmap,
    private val segment: suspend (Bitmap) -> VisionResult<FloatArray?> = MlKitVisionEngine::segmentSelfie,
) {
    private var mask: VisionResult<FloatArray?>? = null
    private var contours: VisionResult<List<DetectedFaceBox>>? = null

    suspend fun selfieMask(allowEstimate: Boolean = true): VisionResult<FloatArray?> {
        val primary = mask ?: segment(bitmap).also {
            if (it.steps.single().outcome != VisionOutcome.FAILED) mask = it
        }
        if (!allowEstimate) return primary
        return primary.orFallback(onlyOnFailure = true) { MlKitVisionEngine.estimateMask(bitmap) }
    }

    suspend fun faceContours() = contours ?: MlKitVisionEngine.detectFaces(bitmap, withContours = true).also {
        if (it.steps.none { step -> step.outcome == VisionOutcome.FAILED }) contours = it
    }
}

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val darkModeKey = booleanPreferencesKey("dark_theme")
    private val favoritesKey = stringSetPreferencesKey("favorites")

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val allModels: List<EdgeModel> = EdgeModelCatalog.allModels

    private val loadRequest = LatestRequest(viewModelScope)
    private val processRequest = LatestRequest(viewModelScope)
    private val processingDispatcher = Dispatchers.Default.limitedParallelism(1)
    private var analysis: ImageAnalysis? = null
    private var cachedSampleGallery: List<Pair<SampleAsset, Bitmap>>? = null

    init {
        viewModelScope.launch {
            getApplication<Application>().edgeVisionStore.data
                .map { prefs ->
                    (prefs[darkModeKey] ?: false) to (prefs[favoritesKey] ?: emptySet())
                }
                .collect { (dark, favs) ->
                    _uiState.update { it.copy(darkTheme = dark, favoriteIds = favs) }
                }
        }
    }

    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
    }

    fun selectCategory(category: ModelCategory) {
        _uiState.update { it.copy(selectedCategory = category) }
    }

    fun toggleDarkTheme() {
        val next = !_uiState.value.darkTheme
        _uiState.update { it.copy(darkTheme = next) }
        viewModelScope.launch {
            getApplication<Application>().edgeVisionStore.edit { it[darkModeKey] = next }
        }
    }

    fun toggleFavorite(modelId: String) {
        val updated = _uiState.value.favoriteIds.toMutableSet().apply {
            if (!add(modelId)) remove(modelId)
        }
        _uiState.update { it.copy(favoriteIds = updated) }
        viewModelScope.launch {
            getApplication<Application>().edgeVisionStore.edit { it[favoritesKey] = updated }
        }
    }

    fun openModel(modelId: String) {
        val model = EdgeModelCatalog.findById(modelId) ?: return
        loadRequest.cancel()
        processRequest.cancel()
        val defaults = model.sliders.associate { it.key to it.defaultValue }
        val keepExistingCustom = _uiState.value.isCustomPhoto && _uiState.value.originalBitmap != null
        _uiState.update {
            it.copy(
                activeModelId = modelId,
                sliderValues = defaults,
                activePreset = model.defaultPreset,
                brushStrokes = emptyList(),
                textEdits = emptyList(), selectedTextIndex = null,
                output = WorkbenchOutput(),
                errorMessage = null,
                compareEnabled = model.id !in setOf(
                    "blazeface", "face_landmarker", "insightface",
                    "mediapipe_pose_hand", "rtmpose", "yolo_detect",
                    "aesthetic_quality", "siglip_dinov2", "paddleocr_mlkit",
                ),
                showOverlays = true,
            )
        }
        if (keepExistingCustom) {
            runActiveModel(model)
        } else {
            loadSample(model.defaultSample)
        }
    }

    fun loadSample(sample: SampleAsset) = loadImage(sample) {
        ImagePipeline.loadSampleBitmap(getApplication(), sample.drawableRes)
    }

    fun importPhoto(uri: Uri) = loadImage(null) {
        val maxEdge = if (_uiState.value.activeModelId == "paddleocr_mlkit") 1280 else ImagePipeline.DEFAULT_MAX_EDGE
        ImagePipeline.loadUriBitmap(getApplication(), uri, maxEdge)
    }

    private fun loadImage(sample: SampleAsset?, decode: suspend () -> Bitmap) {
        processRequest.cancel()
        analysis = null
        _uiState.update {
            it.copy(
                currentSample = sample, isCustomPhoto = sample == null, originalBitmap = null,
                isProcessing = true, errorMessage = null, brushStrokes = emptyList(),
                textEdits = emptyList(), selectedTextIndex = null, output = WorkbenchOutput(),
            )
        }
        loadRequest.start(decode, { reportError("加载图片失败", it) }, ::stopProcessing) { bmp ->
            analysis = ImageAnalysis(bmp)
            _uiState.update { it.copy(originalBitmap = bmp, isProcessing = false) }
            triggerManualRun()
        }
    }

    private fun reportError(action: String, error: Exception) {
        _uiState.update {
            it.copy(isProcessing = false, errorMessage = "$action：${error.localizedMessage ?: "未知错误"}", output = WorkbenchOutput())
        }
    }

    private fun stopProcessing() {
        _uiState.update { it.copy(isProcessing = false) }
    }

    fun updateSlider(key: String, value: Float) {
        _uiState.update {
            it.copy(sliderValues = it.sliderValues.toMutableMap().apply { put(key, value) })
        }
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        if (model.id == "migan_lama") {
            invalidateRepair()
            return
        }
        runActiveModel(model)
    }

    fun selectPreset(key: String) {
        _uiState.update { it.copy(activePreset = key) }
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        runActiveModel(model)
    }

    fun toggleBackgroundLock(enabled: Boolean) {
        _uiState.update { it.copy(backgroundLockEnabled = enabled) }
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        runActiveModel(model)
    }

    fun toggleOverlay() {
        _uiState.update { it.copy(showOverlays = !it.showOverlays) }
    }

    fun toggleCompare() {
        _uiState.update { it.copy(compareEnabled = !it.compareEnabled) }
    }

    private fun invalidateRepair() {
        if (analysis == null) return
        processRequest.cancel()
        _uiState.update { it.copy(output = WorkbenchOutput(), isProcessing = false, errorMessage = null) }
    }

    fun startBrushStroke(point: PointF) {
        if (analysis == null) return
        invalidateRepair()
        _uiState.update {
            it.copy(brushStrokes = it.brushStrokes + listOf(listOf(point)))
        }
    }

    fun appendBrushPoint(point: PointF) {
        _uiState.update { state ->
            if (state.brushStrokes.isEmpty()) return@update state
            val updated = state.brushStrokes.toMutableList()
            updated[updated.lastIndex] = updated.last() + point
            state.copy(brushStrokes = updated)
        }
    }

    fun clearBrushMask() {
        invalidateRepair()
        _uiState.update { it.copy(brushStrokes = emptyList()) }
    }

    fun onCanvasTap(pointNormalized: PointF) {
        if (analysis == null) return
        if (_uiState.value.activeModelId == "paddleocr_mlkit") {
            selectTextAt(pointNormalized)
            return
        }
        if (_uiState.value.activeModelId != "sam2_tiny") return
        _uiState.update { it.copy(output = WorkbenchOutput(tapPointNormalized = pointNormalized)) }
        triggerManualRun()
    }

    private fun selectTextAt(point: PointF) {
        val regions = _uiState.value.textEdits
        val index = regions.indexOfFirst { it.box.contains(point.x, point.y) }
        if (index >= 0) {
            selectTextRegion(index)
            return
        }
        if (_uiState.value.originalBitmap == null || _uiState.value.isProcessing) return
        val box = RectF(
            (point.x - 0.18f).coerceIn(0f, 1f), (point.y - 0.04f).coerceIn(0f, 1f),
            (point.x + 0.18f).coerceIn(0f, 1f), (point.y + 0.04f).coerceIn(0f, 1f),
        )
        _uiState.update {
            it.copy(textEdits = it.textEdits + TextEditRegion(box, ""), selectedTextIndex = it.textEdits.size)
        }
    }

    fun selectTextRegion(index: Int) {
        _uiState.update { if (index in it.textEdits.indices) it.copy(selectedTextIndex = index) else it }
    }

    private fun updateSelectedText(transform: (TextEditRegion) -> TextEditRegion) {
        if (_uiState.value.activeModelId != "paddleocr_mlkit") return
        processRequest.cancel()
        _uiState.update { state ->
            val index = state.selectedTextIndex ?: return@update state
            if (index !in state.textEdits.indices) return@update state
            state.copy(
                isProcessing = false, errorMessage = null,
                output = state.output.copy(processedBitmap = null, statusSummary = "改字设置已变更，请重新执行"),
                textEdits = state.textEdits.mapIndexed { i, region ->
                    if (i == index) transform(region).copy(modified = true) else region
                },
            )
        }
    }

    fun changeReplacementText(text: String) = updateSelectedText { it.copy(replacementText = text) }
    fun changeTextAlignment(alignment: TextAlignment) = updateSelectedText { it.copy(alignment = alignment) }
    fun changeTextInk(ink: TextInk) = updateSelectedText { it.copy(ink = ink) }
    fun changeTextScale(scale: Float) = updateSelectedText { it.copy(fontScale = scale) }

    fun resetTextEdits() {
        if (_uiState.value.activeModelId != "paddleocr_mlkit") return
        processRequest.cancel()
        _uiState.update { state ->
            state.copy(
                textEdits = state.output.textLines.map { TextEditRegion(it.box, it.text) },
                selectedTextIndex = state.output.textLines.indices.firstOrNull(),
                output = state.output.copy(processedBitmap = null, statusSummary = "已还原原图及文字选区"),
                isProcessing = false, errorMessage = null,
            )
        }
    }

    fun applyTextEdits() {
        val state = _uiState.value
        val source = state.originalBitmap ?: return
        if (state.activeModelId != "paddleocr_mlkit" || state.isProcessing) return
        val edits = state.textEdits.filter { it.modified }
        if (edits.isEmpty()) {
            _uiState.update { it.copy(errorMessage = "请先选中文字区域并修改文字，或清空以擦除") }
            return
        }
        _uiState.update { it.copy(
            isProcessing = true, errorMessage = null,
            output = it.output.copy(processedBitmap = null),
        ) }
        processRequest.start(
            work = { withContext(processingDispatcher) { TextEditProcessor.render(source, edits) } },
            onError = { error ->
                _uiState.update { it.copy(isProcessing = false, errorMessage = "改字失败：${error.localizedMessage}") }
            },
            onCancelled = ::stopProcessing,
        ) { edited ->
            _uiState.update { it.copy(
                isProcessing = false,
                output = it.output.copy(
                    processedBitmap = edited,
                    statusSummary = "已用本地扩散修补并重绘 ${edits.size} 处文字（复杂背景可能留痕）",
                ),
            ) }
        }
    }

    fun triggerManualRun() {
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        runActiveModel(model)
    }

    private suspend fun getSampleGallery(): List<Pair<SampleAsset, Bitmap>> {
        cachedSampleGallery?.let { return it }
        val loaded = SampleAsset.entries.map { asset ->
            asset to ImagePipeline.loadSampleBitmap(getApplication(), asset.drawableRes, 320)
        }
        cachedSampleGallery = loaded
        return loaded
    }

    private fun runActiveModel(model: EdgeModel) {
        val image = analysis ?: return
        val state = _uiState.value
        _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
        processRequest.start(
            work = {
                val start = SystemClock.elapsedRealtime()
                val result = withContext(processingDispatcher) { executeModel(model, image, state) }
                result.copy(latencyMs = SystemClock.elapsedRealtime() - start)
            },
            onError = { reportError("执行失败", it) },
            onCancelled = ::stopProcessing,
        ) { result ->
            _uiState.update { state ->
                state.copy(
                    isProcessing = false, output = result,
                    textEdits = if (model.id == "paddleocr_mlkit") result.textLines.map { TextEditRegion(it.box, it.text) } else emptyList(),
                    selectedTextIndex = if (model.id == "paddleocr_mlkit") result.textLines.indices.firstOrNull() else null,
                )
            }
        }
    }

    private suspend fun executeModel(
        model: EdgeModel,
        image: ImageAnalysis,
        state: MainUiState,
    ): WorkbenchOutput {
        val bmp = image.bitmap
        val sliders = state.sliderValues
        val preset = state.activePreset ?: model.defaultPreset
        val bgLock = state.backgroundLockEnabled
        val strokes = state.brushStrokes
        return when (model.id) {
            "blazeface" -> {
                val (faces, steps) = MlKitVisionEngine.detectFaces(bmp, withContours = false)
                WorkbenchOutput(
                    faces = faces,
                    visionSteps = steps,
                    statusSummary = when {
                        steps.last().outcome == VisionOutcome.FAILED -> "人脸检测失败"
                        faces.isEmpty() -> "未检测到人脸，请切换「人像特写」或导入含正脸照片"
                        else -> "检出 ${faces.size} 张人脸"
                    },
                    infoItems = faces.mapIndexed { idx, f ->
                        val expr = if (f.smileProb != null && f.leftEyeOpenProb != null) {
                            "微笑 ${(f.smileProb * 100).roundToInt()}% · 左眼 ${(f.leftEyeOpenProb * 100).roundToInt()}%"
                        } else {
                            "关键点 ${f.landmarks.size} 个"
                        }
                        "人脸 #${idx + 1}" to "偏航 ${f.headEulerY.roundToInt()}° · $expr"
                    },
                )
            }
            "face_landmarker" -> {
                val (faces, steps) = image.faceContours()
                val totalPts = faces.sumOf { f -> f.contours.sumOf { it.second.size } }
                WorkbenchOutput(
                    faces = faces,
                    visionSteps = steps,
                    statusSummary = when {
                        steps.last().outcome == VisionOutcome.FAILED -> "人脸轮廓检测失败"
                        faces.isEmpty() -> "未检测到人脸，请切换「人像特写」"
                        else -> "检出 ${faces.size} 张人脸，共 $totalPts 个二维轮廓点"
                    },
                    infoItems = faces.mapIndexed { idx, f ->
                        "轮廓分组 #${idx + 1}" to "${f.contours.size} 组五官轮廓 · 翻滚角 ${f.headEulerZ.roundToInt()}°"
                    },
                )
            }
            "bisenet_face_parsing" -> {
                val (faces, steps) = image.faceContours()
                val lipTint = sliders["lip_tint"] ?: 0.55f
                val smooth = sliders["skin_smooth"] ?: 0.45f
                val showRegions = preset == "regions"
                val outlined = faces.filter { it.contours.isNotEmpty() }
                val result = ImageProcessors.applyMakeupOverlay(bmp, outlined, lipTint, smooth, showRegions)
                WorkbenchOutput(
                    processedBitmap = result,
                    faces = if (showRegions) outlined else emptyList(),
                    visionSteps = steps,
                    statusSummary = when {
                        outlined.isNotEmpty() -> "已按 ${outlined.size} 张人脸的轮廓着色"
                        smooth > 0.08f -> "无可用轮廓，仅执行全图平滑"
                        else -> "无可用轮廓，已保留原图"
                    },
                )
            }
            "insightface" -> {
                val (faces, steps) = MlKitVisionEngine.detectFaces(bmp, withContours = false, cropRoi = true)
                WorkbenchOutput(
                    faces = faces,
                    visionSteps = steps,
                    statusSummary = when {
                        steps.last().outcome == VisionOutcome.FAILED -> "人脸检测失败，无法裁剪"
                        faces.isEmpty() -> "未检测到人脸 ROI"
                        else -> "已裁剪 ${faces.count { it.cropBitmap != null }} 张人脸（未对齐、未提取特征）"
                    },
                    infoItems = faces.mapIndexed { idx, f ->
                        "ROI #${idx + 1}" to "Yaw ${f.headEulerY.roundToInt()}° / Roll ${f.headEulerZ.roundToInt()}°"
                    },
                )
            }
            "selfie_multiclass", "modnet", "pp_humanseg", "u2net_birefnet" -> {
                val (mask, steps) = image.selfieMask()
                if (mask == null) {
                    WorkbenchOutput(visionSteps = steps, statusSummary = "无可用前景掩膜")
                } else {
                    val feather = sliders["feather"] ?: 0.35f
                    val mode = preset ?: if (model.id == "modnet" || model.id == "u2net_birefnet") "cutout" else "mask"
                    val (composite, overlay) = ImageProcessors.applySegmentationComposite(bmp, mask, mode, feather)
                    val fgRatio = (mask.count { it > 0.5f } * 100f / mask.size).roundToInt()
                    WorkbenchOutput(
                        processedBitmap = composite,
                        overlayMaskBitmap = overlay,
                        visionSteps = steps,
                        statusSummary = "掩膜预览 · 前景主体占比约 $fgRatio%",
                    )
                }
            }
            "sam2_tiny" -> {
                val existingPt = state.output.tapPointNormalized ?: PointF(0.28f, 0.52f)
                val tol = sliders["tolerance"] ?: 0.38f
                val (cut, ov) = ImageProcessors.applyPointRegionCutout(bmp, existingPt, tol)
                WorkbenchOutput(
                    processedBitmap = cut,
                    overlayMaskBitmap = ov,
                    tapPointNormalized = existingPt,
                    statusSummary = "点击按 RGB 色差选取连通区域 · 当前容差 ${(tol * 100).roundToInt()}%",
                )
            }
            "deeplab_sky" -> {
                val blend = sliders["blend"] ?: 0.78f
                val (skyImg, overlay) = ImageProcessors.applySkyReplacement(bmp, preset ?: "sunset", blend)
                WorkbenchOutput(
                    processedBitmap = skyImg,
                    overlayMaskBitmap = overlay,
                    statusSummary = "已按颜色和位置估算天空 · 已应用环境色融合",
                )
            }
            "mediapipe_pose_hand", "rtmpose" -> {
                val (pose, steps) = MlKitVisionEngine.detectPose(bmp)
                val visibleCount = pose?.points?.count { it.likelihood > 0.4f } ?: 0
                WorkbenchOutput(
                    poses = listOfNotNull(pose),
                    visionSteps = steps,
                    statusSummary = when {
                        steps.last().outcome == VisionOutcome.FAILED -> "人体姿态检测失败"
                        pose == null -> "未检测到人体姿态，请导入站立人物照"
                        else -> "可见关节点 $visibleCount / ${pose.points.size}（阈值 0.4）"
                    },
                )
            }
            "mesh_body_warp", "fbbr" -> {
                val segmentation = if (bgLock) image.selfieMask(allowEstimate = false) else null
                val slim = sliders["slim"] ?: 0.5f
                val leg = sliders["leg"] ?: 0.3f
                val mask = segmentation?.value
                val warped = ImageProcessors.applyBodyWarp(bmp, slim, leg, mask, bgLock)
                WorkbenchOutput(
                    processedBitmap = warped,
                    visionSteps = segmentation?.steps.orEmpty(),
                    statusSummary = when {
                        !bgLock -> "局部形变 · 未启用背景锁"
                        segmentation?.steps?.first()?.outcome == VisionOutcome.FAILED -> "分割失败，背景锁不使用估算掩膜，已保留原图"
                        mask == null -> "无可用前景掩膜，已保留原图"
                        else -> "局部形变 · 横向和纵向位移均受掩膜限制"
                    },
                )
            }
            "hdrnet" -> {
                val shadow = sliders["shadow"] ?: 0.72f
                val highlight = sliders["highlight"] ?: 0.45f
                val contrast = sliders["contrast"] ?: 0.38f
                val out = ImageProcessors.applyHdrNetToneMap(bmp, shadow, highlight, contrast)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "局部亮度分层与色调映射完成",
                )
            }
            "zero_dce" -> {
                val strength = sliders["strength"] ?: 0.65f
                val iters = (sliders["iterations"] ?: 5f).roundToInt()
                val out = ImageProcessors.applyZeroDceEnhance(bmp, strength, iters)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "已执行本地二次曲线提亮（α=${String.format("%.2f", strength)}，迭代 $iters 轮）",
                )
            }
            "depth_anything_v2" -> {
                val (mask, steps) = image.selfieMask()
                val bokeh = sliders["bokeh"] ?: 0.58f
                val angle = sliders["light_angle"] ?: 45f
                val light = sliders["light_strength"] ?: 0.45f
                val showDepth = preset == "depth"
                val (out, depthMap) = ImageProcessors.applyDepthAndRelight(bmp, mask, bokeh, angle, light, showDepth)
                WorkbenchOutput(
                    processedBitmap = out,
                    overlayMaskBitmap = depthMap,
                    visionSteps = steps,
                    statusSummary = if (showDepth) "模拟景深热力图（暖色=近景，冷色=远景）"
                    else "已结合${if (mask != null) "前景掩膜与空间先验" else "空间先验"}生成景深虚化与 ${angle.roundToInt()}° 虚拟补光",
                )
            }
            "seplut_3dlut" -> {
                val intensity = sliders["intensity"] ?: 0.85f
                val out = ImageProcessors.applyLutPreset(bmp, preset ?: "teal_orange", intensity)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "已应用 1D 曲线 + 3×3 色彩矩阵预设（强度 ${(intensity * 100).roundToInt()}%）",
                )
            }
            "deep_wb" -> {
                val auto = sliders["auto"] ?: 0.65f
                val temp = sliders["temp"] ?: 0f
                val tint = sliders["tint"] ?: 0f
                val out = ImageProcessors.applyWhiteBalance(bmp, auto, temp, tint)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "灰世界白平衡纠偏完成（纠偏 ${(auto * 100).roundToInt()}%）",
                )
            }
            "migan_lama" -> {
                if (strokes.isEmpty()) {
                    WorkbenchOutput(
                        statusSummary = "请在画布上用手指涂抹要擦除的区域，再点击「执行消除」",
                    )
                } else {
                    val radiusNorm = sliders["brush"] ?: 0.055f
                    val iters = (sliders["iters"] ?: 28f).roundToInt()
                    val maskBmp = rasterizeBrushMask(bmp.width, bmp.height, strokes, radiusNorm)
                    val out = try {
                        ImageProcessors.applyInpainting(bmp, maskBmp, iters)
                    } finally {
                        maskBmp.recycle()
                    }
                    WorkbenchOutput(
                        processedBitmap = out,
                        statusSummary = "已完成涂抹区域扩散修补（迭代 $iters 轮），可拖拽对比或清除重画",
                    )
                }
            }
            "nafnet" -> {
                val denoise = sliders["denoise"] ?: 0.58f
                val sharpen = sliders["sharpen"] ?: 0.35f
                val out = ImageProcessors.applyDenoiseAndDeblur(bmp, denoise, sharpen)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "保边双边滤波降噪 + 边缘清晰增强完成（建议双指放大观察细节）",
                )
            }
            "real_esrgan" -> {
                val clarity = sliders["clarity"] ?: 0.55f
                val out = ImageProcessors.applySuperResolutionPreview(bmp, 2, clarity)
                WorkbenchOutput(
                    processedBitmap = out,
                    statusSummary = "2× 插值放大与锐化完成：${bmp.width}×${bmp.height} → ${out.width}×${out.height}",
                    infoItems = listOf("输出分辨率" to "${out.width} × ${out.height} px"),
                )
            }
            "yolo_detect" -> {
                val (objs, steps) = MlKitVisionEngine.detectObjects(bmp)
                WorkbenchOutput(
                    objects = objs,
                    visionSteps = steps,
                    statusSummary = when {
                        steps.last().outcome == VisionOutcome.FAILED -> "未能完成检测"
                        objs.isEmpty() -> "未检出目标或显著区域"
                        steps.size > 1 -> "按颜色和位置估算显著区域，非模型检测框"
                        else -> "检出 ${objs.size} 个目标"
                    },
                    infoItems = objs.mapIndexed { idx, o ->
                        val score = o.confidence?.let { " · 分类置信度 ${(it * 100).roundToInt()}%" }
                        "区域 #${idx + 1}" to (o.label + score.orEmpty())
                    },
                )
            }
            "aesthetic_quality" -> {
                val report = ImageProcessors.analyzeImageQuality(bmp)
                WorkbenchOutput(
                    qualityReport = report,
                    statusSummary = "画质规则评分：${report.overallScore} / 100",
                )
            }
            "siglip_dinov2" -> {
                val gallery = getSampleGallery()
                val matches = ImageProcessors.rankSimilarSamples(bmp, gallery)
                WorkbenchOutput(
                    similarityMatches = matches,
                    statusSummary = "已计算 64 维 HSV+空间特征向量余弦相似度（Top ${matches.size}）",
                )
            }
            "paddleocr_mlkit" -> {
                val (lines, textSteps) = MlKitVisionEngine.recognizeText(bmp)
                val (codes, barcodeSteps) = MlKitVisionEngine.scanBarcodes(bmp)
                val text = if (textSteps.last().outcome == VisionOutcome.FAILED) "文字识别失败" else "文字 ${lines.size} 行"
                val barcode = if (barcodeSteps.last().outcome == VisionOutcome.FAILED) "条码扫描失败" else "二维码/条码 ${codes.size} 个"
                WorkbenchOutput(
                    textLines = lines,
                    barcodes = codes,
                    visionSteps = textSteps + barcodeSteps,
                    statusSummary = "$text · $barcode",
                )
            }
            else -> WorkbenchOutput(statusSummary = "已就绪")
        }
    }

    private fun rasterizeBrushMask(
        width: Int,
        height: Int,
        strokes: List<List<PointF>>,
        radiusNorm: Float,
    ): Bitmap {
        val mask = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(mask)
        val strokePx = (radiusNorm * min(width, height) * 2f).coerceAtLeast(12f)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.STROKE
            strokeWidth = strokePx
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        strokes.forEach { stroke ->
            if (stroke.size == 1) {
                val p = stroke.first()
                canvas.drawCircle(p.x * width, p.y * height, strokePx / 2f, dotPaint)
            } else if (stroke.size > 1) {
                val path = Path().apply {
                    moveTo(stroke.first().x * width, stroke.first().y * height)
                    stroke.drop(1).forEach { lineTo(it.x * width, it.y * height) }
                }
                canvas.drawPath(path, paint)
            }
        }
        return mask
    }

    suspend fun saveCurrentResult(): Boolean {
        val state = _uiState.value
        if (state.isProcessing || (state.activeModelId == "paddleocr_mlkit" &&
                state.textEdits.any { it.modified } && state.output.processedBitmap == null)) return false
        val target = _uiState.value.output.processedBitmap ?: _uiState.value.originalBitmap ?: return false
        val prefix = _uiState.value.activeModelId ?: "edgevision"
        return ImagePipeline.saveToGallery(getApplication(), target, prefix)
    }

    suspend fun shareCurrentResult(chooserTitle: String) {
        val target = _uiState.value.output.processedBitmap ?: _uiState.value.originalBitmap ?: return
        val prefix = _uiState.value.activeModelId ?: "edgevision"
        ImagePipeline.shareBitmap(getApplication(), target, chooserTitle, prefix)
    }
}
