package com.example.ui.viewmodel

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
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
import com.example.core.image.MlKitVisionEngine
import com.example.data.DetectedFaceBox
import com.example.data.EdgeModel
import com.example.data.EdgeModelCatalog
import com.example.data.ModelCategory
import com.example.data.SampleAsset
import com.example.data.WorkbenchOutput
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.update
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
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val darkModeKey = booleanPreferencesKey("dark_theme")
    private val favoritesKey = stringSetPreferencesKey("favorites")

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    val allModels: List<EdgeModel> = EdgeModelCatalog.allModels

    private var loadJob: Job? = null
    private var processJob: Job? = null
    private var cachedBitmapRef: Bitmap? = null
    private var cachedSelfieMask: FloatArray? = null
    private var cachedFacesWithContours: List<DetectedFaceBox>? = null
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
        val defaults = model.sliders.associate { it.key to it.defaultValue }
        val keepExistingCustom = _uiState.value.isCustomPhoto && _uiState.value.originalBitmap != null
        _uiState.update {
            it.copy(
                activeModelId = modelId,
                sliderValues = defaults,
                activePreset = model.defaultPreset,
                brushStrokes = emptyList(),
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
            loadSample(model.defaultSample, model)
        }
    }

    fun loadSample(sample: SampleAsset, targetModel: EdgeModel? = null) {
        val model = targetModel ?: _uiState.value.activeModelId?.let(EdgeModelCatalog::findById)
        loadJob?.cancel()
        processJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null, brushStrokes = emptyList()) }
            try {
                val bmp = ImagePipeline.loadSampleBitmap(getApplication(), sample.drawableRes)
                invalidateBitmapCaches()
                _uiState.update {
                    it.copy(
                        currentSample = sample,
                        isCustomPhoto = false,
                        originalBitmap = bmp,
                        output = WorkbenchOutput(),
                    )
                }
                if (model != null) {
                    runActiveModel(model)
                } else {
                    _uiState.update { it.copy(isProcessing = false) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = "加载示例图片失败：${e.message}")
                }
            }
        }
    }

    fun importPhoto(uri: Uri) {
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById)
        loadJob?.cancel()
        processJob?.cancel()
        loadJob = viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null, brushStrokes = emptyList()) }
            try {
                val maxEdge = if (model?.id == "paddleocr_mlkit") 1280 else ImagePipeline.DEFAULT_MAX_EDGE
                val bmp = ImagePipeline.loadUriBitmap(getApplication(), uri, maxEdge)
                invalidateBitmapCaches()
                _uiState.update {
                    it.copy(
                        currentSample = null,
                        isCustomPhoto = true,
                        originalBitmap = bmp,
                        output = WorkbenchOutput(),
                    )
                }
                if (model != null) {
                    runActiveModel(model)
                } else {
                    _uiState.update { it.copy(isProcessing = false) }
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(isProcessing = false, errorMessage = "导入照片失败：${e.message}")
                }
            }
        }
    }

    fun updateSlider(key: String, value: Float) {
        _uiState.update {
            it.copy(sliderValues = it.sliderValues.toMutableMap().apply { put(key, value) })
        }
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        if (model.id == "migan_lama") return // Wait for user to click Execute Erase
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

    fun startBrushStroke(point: PointF) {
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
        _uiState.update { it.copy(brushStrokes = emptyList(), output = WorkbenchOutput()) }
    }

    fun onCanvasTap(pointNormalized: PointF) {
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        if (model.id != "sam2_tiny") return
        val bmp = _uiState.value.originalBitmap ?: return
        val tolerance = _uiState.value.sliderValues["tolerance"] ?: 0.38f
        processJob?.cancel()
        processJob = viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
            val start = SystemClock.elapsedRealtime()
            val result = withContext(Dispatchers.Default) {
                ImageProcessors.applyPointRegionCutout(bmp, pointNormalized, tolerance)
            }
            val elapsed = SystemClock.elapsedRealtime() - start
            _uiState.update {
                it.copy(
                    isProcessing = false,
                    output = WorkbenchOutput(
                        processedBitmap = result.first,
                        overlayMaskBitmap = result.second,
                        tapPointNormalized = pointNormalized,
                        statusSummary = "已在点击坐标 (${(pointNormalized.x * 100).roundToInt()}%, ${(pointNormalized.y * 100).roundToInt()}%) 生成交互式连通区域抠图",
                        latencyMs = elapsed,
                    ),
                )
            }
        }
    }

    fun triggerManualRun() {
        val model = _uiState.value.activeModelId?.let(EdgeModelCatalog::findById) ?: return
        runActiveModel(model)
    }

    private fun invalidateBitmapCaches() {
        cachedBitmapRef = null
        cachedSelfieMask = null
        cachedFacesWithContours = null
    }

    private suspend fun getOrRunSelfieMask(bmp: Bitmap): FloatArray? {
        if (cachedBitmapRef === bmp && cachedSelfieMask != null) {
            return cachedSelfieMask
        }
        return try {
            val mask = MlKitVisionEngine.segmentSelfie(bmp)
            cachedBitmapRef = bmp
            cachedSelfieMask = mask
            mask
        } catch (_: Exception) {
            null
        }
    }

    private suspend fun getOrRunFaceContours(bmp: Bitmap): List<DetectedFaceBox> {
        if (cachedBitmapRef === bmp && cachedFacesWithContours != null) {
            return cachedFacesWithContours!!
        }
        val faces = MlKitVisionEngine.detectFaces(bmp, withContours = true)
        cachedBitmapRef = bmp
        cachedFacesWithContours = faces
        return faces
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
        val bmp = _uiState.value.originalBitmap ?: return
        val sliders = _uiState.value.sliderValues
        val preset = _uiState.value.activePreset ?: model.defaultPreset
        val bgLock = _uiState.value.backgroundLockEnabled
        val strokes = _uiState.value.brushStrokes

        processJob?.cancel()
        processJob = viewModelScope.launch {
            _uiState.update { it.copy(isProcessing = true, errorMessage = null) }
            val start = SystemClock.elapsedRealtime()
            try {
                val out = withContext(Dispatchers.Default) {
                    executeModel(model, bmp, sliders, preset, bgLock, strokes)
                }
                val elapsed = SystemClock.elapsedRealtime() - start
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        output = out.copy(latencyMs = elapsed),
                    )
                }
            } catch (e: Exception) {
                _uiState.update {
                    it.copy(
                        isProcessing = false,
                        errorMessage = "执行失败：${e.localizedMessage ?: "未知错误"}",
                    )
                }
            }
        }
    }

    private suspend fun executeModel(
        model: EdgeModel,
        bmp: Bitmap,
        sliders: Map<String, Float>,
        preset: String?,
        bgLock: Boolean,
        strokes: List<List<PointF>>,
    ): WorkbenchOutput = when (model.id) {
        "blazeface" -> {
            val faces = MlKitVisionEngine.detectFaces(bmp, withContours = false)
            WorkbenchOutput(
                faces = faces,
                isLiveMlKitUsed = true,
                statusSummary = if (faces.isEmpty()) "未检测到人脸，请切换「人像特写」或导入含正脸照片"
                else "实机 ML Kit 检出 ${faces.size} 张人脸及关键点",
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
            val faces = getOrRunFaceContours(bmp)
            val totalPts = faces.sumOf { f -> f.contours.sumOf { it.second.size } }
            WorkbenchOutput(
                faces = faces,
                isLiveMlKitUsed = true,
                statusSummary = if (faces.isEmpty()) "未检测到人脸，请切换「人像特写」"
                else "实机检出 ${faces.size} 张人脸，共 $totalPts 个高精度轮廓/网格点",
                infoItems = faces.mapIndexed { idx, f ->
                    "轮廓分组 #${idx + 1}" to "${f.contours.size} 组五官轮廓 · 翻滚角 ${f.headEulerZ.roundToInt()}°"
                },
            )
        }
        "bisenet_face_parsing" -> {
            val faces = getOrRunFaceContours(bmp)
            val lipTint = sliders["lip_tint"] ?: 0.55f
            val smooth = sliders["skin_smooth"] ?: 0.45f
            val showRegions = preset == "regions"
            val result = ImageProcessors.applyMakeupOverlay(bmp, faces, lipTint, smooth, showRegions)
            WorkbenchOutput(
                processedBitmap = result,
                faces = if (showRegions) faces else emptyList(),
                isLiveMlKitUsed = true,
                statusSummary = if (faces.isEmpty()) "未检测到人脸轮廓，仅执行轻度肤质平滑"
                else "已基于 ${faces.size} 张人脸五官轮廓应用${if (showRegions) "区域解析着色" else "唇彩与磨皮"}",
            )
        }
        "insightface" -> {
            val faces = MlKitVisionEngine.detectFaces(bmp, withContours = false, cropAlignedRoi = true)
            WorkbenchOutput(
                faces = faces,
                isLiveMlKitUsed = true,
                statusSummary = if (faces.isEmpty()) "未检测到人脸 ROI"
                else "已完成 ${faces.size} 张人脸检测与 112×112 入库对齐裁剪预览",
                infoItems = faces.mapIndexed { idx, f ->
                    "ROI #${idx + 1}" to "Yaw ${f.headEulerY.roundToInt()}° / Roll ${f.headEulerZ.roundToInt()}° · 可用于 ArcFace 嵌入提取"
                },
            )
        }
        "selfie_multiclass", "modnet", "pp_humanseg", "u2net_birefnet" -> {
            val mask = getOrRunSelfieMask(bmp)
            if (mask == null) {
                WorkbenchOutput(statusSummary = "当前图片未生成人像前景掩膜，请切换含人物图片")
            } else {
                val feather = sliders["feather"] ?: 0.35f
                val mode = preset ?: if (model.id == "modnet" || model.id == "u2net_birefnet") "cutout" else "mask"
                val (composite, overlay) = ImageProcessors.applySegmentationComposite(bmp, mask, mode, feather)
                val fgRatio = (mask.count { it > 0.5f } * 100f / mask.size).roundToInt()
                WorkbenchOutput(
                    processedBitmap = composite,
                    overlayMaskBitmap = overlay,
                    isLiveMlKitUsed = true,
                    statusSummary = "离线 ML Kit 人像掩膜生成完成 · 前景主体占比约 $fgRatio%",
                )
            }
        }
        "sam2_tiny" -> {
            val existingPt = _uiState.value.output.tapPointNormalized ?: PointF(0.28f, 0.52f)
            val tol = sliders["tolerance"] ?: 0.38f
            val (cut, ov) = ImageProcessors.applyPointRegionCutout(bmp, existingPt, tol)
            WorkbenchOutput(
                processedBitmap = cut,
                overlayMaskBitmap = ov,
                tapPointNormalized = existingPt,
                statusSummary = "轻点画面任意物体可重新抠图 · 当前容差 ${(tol * 100).roundToInt()}%",
            )
        }
        "deeplab_sky" -> {
            val blend = sliders["blend"] ?: 0.78f
            val (skyImg, overlay) = ImageProcessors.applySkyReplacement(bmp, preset ?: "sunset", blend)
            WorkbenchOutput(
                processedBitmap = skyImg,
                overlayMaskBitmap = overlay,
                statusSummary = "天空语义启发式分割完成 · 已应用环境色融合",
            )
        }
        "mediapipe_pose_hand", "rtmpose" -> {
            val pose = MlKitVisionEngine.detectPose(bmp)
            val visibleCount = pose?.points?.count { it.likelihood > 0.4f } ?: 0
            WorkbenchOutput(
                poses = listOfNotNull(pose),
                isLiveMlKitUsed = true,
                statusSummary = if (pose == null) "未检测到完整人体姿态，请切换「全身建筑」或导入站立人物照"
                else "离线 33 点姿态模型检出 $visibleCount / 33 个高置信骨骼关节点",
            )
        }
        "mesh_body_warp", "fbbr" -> {
            val mask = if (bgLock) getOrRunSelfieMask(bmp) else null
            val slim = sliders["slim"] ?: 0.5f
            val leg = sliders["leg"] ?: 0.3f
            val warped = ImageProcessors.applyBodyWarp(bmp, slim, leg, mask, bgLock)
            WorkbenchOutput(
                processedBitmap = warped,
                isLiveMlKitUsed = mask != null,
                statusSummary = if (bgLock && mask != null) "已启用实机人像掩膜锁背景，背景墙体建筑线条得到保护"
                else "未启用背景锁，对比可见背景边缘随形变发生偏移",
            )
        }
        "hdrnet" -> {
            val shadow = sliders["shadow"] ?: 0.72f
            val highlight = sliders["highlight"] ?: 0.45f
            val contrast = sliders["contrast"] ?: 0.38f
            val out = ImageProcessors.applyHdrNetToneMap(bmp, shadow, highlight, contrast)
            WorkbenchOutput(
                processedBitmap = out,
                statusSummary = "双边基底分层 HDR 色调映射完成",
            )
        }
        "zero_dce" -> {
            val strength = sliders["strength"] ?: 0.65f
            val iters = (sliders["iterations"] ?: 5f).roundToInt()
            val out = ImageProcessors.applyZeroDceEnhance(bmp, strength, iters)
            WorkbenchOutput(
                processedBitmap = out,
                statusSummary = "已执行 Zero-DCE 二次曲线提亮（α=${String.format("%.2f", strength)}，迭代 $iters 轮）",
            )
        }
        "depth_anything_v2" -> {
            val mask = getOrRunSelfieMask(bmp)
            val bokeh = sliders["bokeh"] ?: 0.58f
            val angle = sliders["light_angle"] ?: 45f
            val light = sliders["light_strength"] ?: 0.45f
            val showDepth = preset == "depth"
            val (out, depthMap) = ImageProcessors.applyDepthAndRelight(bmp, mask, bokeh, angle, light, showDepth)
            WorkbenchOutput(
                processedBitmap = out,
                overlayMaskBitmap = depthMap,
                isLiveMlKitUsed = mask != null,
                statusSummary = if (showDepth) "相对深度热力图（暖色=近景，冷色=远景）"
                else "已结合${if (mask != null) "实机主体掩膜" else "空间先验"}生成景深虚化与 ${angle.roundToInt()}° 虚拟补光",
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
                val out = ImageProcessors.applyInpainting(bmp, maskBmp, iters)
                maskBmp.recycle()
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
                statusSummary = "2× 超分预览完成：${bmp.width}×${bmp.height} → ${out.width}×${out.height}",
                infoItems = listOf("输出分辨率" to "${out.width} × ${out.height} px"),
            )
        }
        "yolo_detect" -> {
            val objs = MlKitVisionEngine.detectObjects(bmp)
            WorkbenchOutput(
                objects = objs,
                isLiveMlKitUsed = true,
                statusSummary = if (objs.isEmpty()) "未检出显著独立主体，请切换「静物文字」或导入含主体照片"
                else "离线目标检测模型检出 ${objs.size} 个目标对象",
                infoItems = objs.mapIndexed { idx, o ->
                    "目标 #${idx + 1}" to "${o.label} · 置信度 ${(o.confidence * 100).roundToInt()}%"
                },
            )
        }
        "aesthetic_quality" -> {
            val report = ImageProcessors.analyzeImageQuality(bmp)
            WorkbenchOutput(
                qualityReport = report,
                statusSummary = "美学与画质综合评分：${report.overallScore} / 100",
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
            val lines = MlKitVisionEngine.recognizeText(bmp)
            val codes = MlKitVisionEngine.scanBarcodes(bmp)
            WorkbenchOutput(
                textLines = lines,
                barcodes = codes,
                isLiveMlKitUsed = true,
                statusSummary = "实机识别出 ${lines.size} 行文字 · ${codes.size} 个二维码/条码",
            )
        }
        else -> WorkbenchOutput(statusSummary = "已就绪")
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
