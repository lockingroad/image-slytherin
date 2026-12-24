package com.example.data

object EdgeModelCatalog {

    val allModels: List<EdgeModel> by lazy {
        partOneModels + EdgeModelCatalogPart2.partTwoModels
    }

    fun findById(id: String): EdgeModel? = allModels.firstOrNull { it.id == id }

    private val partOneModels = listOf(
        EdgeModel(
            id = "blazeface",
            index = 1,
            category = ModelCategory.FACE,
            taskTitle = "人脸检测",
            implementation = "ML Kit 人脸框、关键点和表情概率",
            modelName = "BlazeFace",
            artifactFile = "blaze_face_short_range.tflite",
            summary = "极速近距人脸框与 6 关键点初筛，是美颜与对齐链路的第一步",
            formatTag = ".tflite",
            runtimeEngine = "LiteRT / MediaPipe",
            modelSizeEstimate = "≈ 0.25 MB",
            recommendedAccel = "GPU / XNNPACK CPU",
            inputSpec = "128×128×3 Float32（[-1, 1] 归一化）",
            outputSpec = "896 Anchors → 人脸框 + 6 关键点（双眼/鼻尖/嘴/双耳）+ 置信度",
            pipelineSteps = listOf("等比缩放补边", "BlazeFace 推理", "加权 NMS 过滤", "坐标反投原图"),
            coreUsagePoints = listOf(
                "Short-Range 变体适合前摄 2m 内近距人像，单帧耗时通常在 2~6 ms。",
                "输出 6 个基础关键点（双眼中心、鼻尖、嘴中心、双耳屏），可直接计算人脸偏转角用于裁剪对齐。",
                "建议作为二级重模型（如 Face Landmarker / BiSeNet / ArcFace）的 ROI 前置过滤器。",
            ),
            optimizationTips = listOf(
                "视频流场景开启 trackingId 与跳帧缓存，避免逐帧全图重复检出。",
                "远距合照切换 blaze_face_full_range.tflite（192×192 输入）。",
            ),
            codeSnippet = """
val options = FaceDetectorOptions.Builder()
    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_FAST)
    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
    .setClassificationMode(FaceDetectorOptions.CLASSIFICATION_MODE_ALL)
    .enableTracking()
    .build()

val detector = FaceDetection.getClient(options)
val image = InputImage.fromBitmap(bitmap, rotationDegrees)
detector.process(image).addOnSuccessListener { faces ->
    faces.forEach { face ->
        val box = face.boundingBox
        val leftEye = face.getLandmark(FaceLandmark.LEFT_EYE)?.position
    }
}
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
        ),
        EdgeModel(
            id = "face_landmarker",
            index = 2,
            category = ModelCategory.FACE,
            taskTitle = "人脸关键点",
            implementation = "ML Kit 二维人脸轮廓（非三维网格）",
            modelName = "MediaPipe Face Landmarker",
            artifactFile = "face_landmarker.task",
            summary = "478 个人脸网格点 + 52 维表情系数，驱动瘦脸/大眼/贴纸/美妆对齐",
            formatTag = ".task",
            runtimeEngine = "MediaPipe Tasks Vision",
            modelSizeEstimate = "≈ 3.8 MB",
            recommendedAccel = "GPU Delegate",
            inputSpec = "人脸 ROI 192×192×3（由前置人脸框裁剪并旋转拉正）",
            outputSpec = "478×3 3D 网格坐标 + 52 维 ARKit 兼容 Blendshapes + 4×4 姿态矩阵",
            pipelineSteps = listOf("人脸框粗检", "ROI 仿射拉正", "478 点网格回归", "Blendshape 驱动形变"),
            coreUsagePoints = listOf(
                "478 点包含虹膜关键点（468–477），可精准实现眼神光、美瞳与视线估计。",
                "52 维表情系数（如 jawOpen / eyeBlinkLeft）可直接映射为 3D 虚拟形象或美颜动态阈值。",
                "实机工作台使用 ML Kit Contour Mode 在本地提取面部外轮廓、眉眼与唇部关键点。",
            ),
            optimizationTips = listOf(
                "静态精修模式使用 IMAGE；实时预览使用 LIVE_STREAM 并结合上一帧网格做 ROI 跟踪。",
                "多人场景需限制 numFaces 上限（建议 2~4），防止 GPU 显存峰值飙升。",
            ),
            codeSnippet = """
val options = FaceDetectorOptions.Builder()
    .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
    .setContourMode(FaceDetectorOptions.CONTOUR_MODE_ALL)
    .setLandmarkMode(FaceDetectorOptions.LANDMARK_MODE_ALL)
    .build()

// 或使用 MediaPipe FaceLandmarker.createFromOptions(context, taskOptions)
// 加载 assets/face_landmarker.task 输出 478 点与 52 维表情系数
val detector = FaceDetection.getClient(options)
detector.process(InputImage.fromBitmap(bitmap, 0))
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
        ),
        EdgeModel(
            id = "bisenet_face_parsing",
            index = 3,
            category = ModelCategory.FACE,
            taskTitle = "五官/妆容解析",
            implementation = "ML Kit 轮廓 + 本地着色与平滑",
            modelName = "BiSeNet Face Parsing",
            artifactFile = "bisenet_face_parsing_512.onnx",
            summary = "19 类面部区域语义分割（眉/眼/唇/皮肤/头发），用于美妆/染发/磨皮",
            formatTag = ".onnx / NCNN / MNN",
            runtimeEngine = "ONNX Runtime / NCNN / MNN",
            modelSizeEstimate = "≈ 13~52 MB (ResNet18/34)",
            recommendedAccel = "GPU / NPU (FP16)",
            inputSpec = "对齐后人脸 512×512×3（ImageNet 均值方差归一化）",
            outputSpec = "19×512×512 Logits → Argmax 区域掩膜（皮肤/眉/眼/唇/鼻/耳/发/饰品）",
            pipelineSteps = listOf("人脸检测与对齐", "512×512 语义分割", "边缘羽化与膨胀腐蚀", "唇彩/磨皮/染发混合"),
            coreUsagePoints = listOf(
                "相比关键点多边形，语义掩膜对张嘴露齿、刘海遮挡与发丝边缘的处理更自然。",
                "分离皮肤（class 1）与五官轮廓后，可在磨皮时严格避开眉毛、睫毛与嘴唇细节。",
                "工作台基于实机 ML Kit 面部轮廓演示唇彩叠加、区域着色与肤质平滑。",
            ),
            optimizationTips = listOf(
                "在移动端优先选用 ResNet18 主干并导 FP16，速度比 ResNet34 提升约 1.8×。",
                "将唇部/头发掩膜下采样到 256×256 后经引导滤波上采样到原图，可消除锯齿。",
            ),
            codeSnippet = """
// ONNX Runtime 端侧推理伪代码
val inputTensor = OnnxTensor.createTensor(env, normalizedFloatBuffer, longArrayOf(1, 3, 512, 512))
val logits = session.run(mapOf("input" to inputTensor))[0].value as Array<Array<Array<FloatArray>>>
// 取 Argmax: 1=skin, 2/3=brows, 4/5=eyes, 12=upper_lip, 13=lower_lip, 17=hair
// 将 lipMask / skinMask 作为 Uniform 传入 GLES 片元着色器完成混合上妆
            """.trimIndent(),
            engineType = EngineType.HYBRID,
            defaultSample = SampleAsset.PORTRAIT,
            sliders = listOf(
                SliderControlSpec("lip_tint", "唇彩浓度", 0f, 1f, 0.55f),
                SliderControlSpec("skin_smooth", "磨皮平滑", 0f, 1f, 0.45f),
            ),
            presets = listOf(
                PresetChipSpec("makeup", "自然上妆"),
                PresetChipSpec("regions", "区域解析"),
            ),
            defaultPreset = "makeup",
        ),
        EdgeModel(
            id = "insightface",
            index = 4,
            category = ModelCategory.FACE,
            taskTitle = "人脸区域裁剪",
            implementation = "ML Kit 人脸框裁剪，不做对齐和身份特征提取",
            modelName = "InsightFace（buffalo_sc / buffalo_s）",
            artifactFile = "det_500m.onnx + w600k_mbf.onnx",
            summary = "SCRFD 人脸检测对齐 + ArcFace 512 维特征提取，用于相册认人与聚类",
            formatTag = ".onnx / NCNN / MNN",
            runtimeEngine = "ONNX Runtime / NCNN / MNN",
            modelSizeEstimate = "≈ 14~35 MB（det + rec）",
            recommendedAccel = "CPU INT8 / NPU",
            inputSpec = "SCRFD: 640×640；ArcFace: 5 点仿射对齐后的 112×112×3",
            outputSpec = "512 维 L2 归一化特征向量（余弦相似度阈值通常 0.42~0.55）",
            pipelineSteps = listOf("SCRFD 检出 5 点", "相似变换对齐 112×112", "ArcFace 特征嵌入", "DBSCAN/余弦聚类"),
            coreUsagePoints = listOf(
                "buffalo_sc（MobileFaceNet）体积极小，适合手机相册后台批量建索引。",
                "务必先通过 5 个关键点（双眼/鼻尖/嘴角）对齐至 ArcFace 标准模板，否则特征稳定性大幅下降。",
                "工作台通过实机 ML Kit 检出人脸并自动裁剪对齐 ROI，展示偏航/翻滚姿态与入库预处理结果。",
            ),
            optimizationTips = listOf(
                "建索引任务应在设备充电且空闲时通过 WorkManager 调度，并按人像时间戳增量计算。",
                "向量可量化为 INT8 存储（512 Bytes/脸），10 万张人脸仅需约 50 MB 索引空间。",
            ),
            codeSnippet = """
// 1. 通过 5 点相似变换对齐到 112x112
val alignedFace = FaceAligner.alignToTemplate112(srcBitmap, fiveLandmarks)
// 2. 提取 512 维 L2 归一化嵌入
val embedding: FloatArray = arcFaceSession.extractFeature(alignedFace)
// 3. 计算两张人脸余弦相似度（向量已单位化时等价点积）
val similarity = embeddingA.zip(embeddingB) { a, b -> a * b }.sum()
val isSamePerson = similarity >= 0.45f
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
            licenseNote = "许可提示：InsightFace 官方预训练权重仅限非商业研究使用，商用需自训或选用合规授权权重。",
        ),
        EdgeModel(
            id = "selfie_multiclass",
            index = 5,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "人像前景分割",
            implementation = "ML Kit 单通道人像掩膜 + 本地合成",
            modelName = "MediaPipe Selfie Multiclass",
            artifactFile = "selfie_multiclass_256x256.tflite",
            summary = "6 类分割（背景/头发/身体皮肤/脸部皮肤/衣物/配饰），适合肤色保护",
            formatTag = ".tflite",
            runtimeEngine = "LiteRT / MediaPipe",
            modelSizeEstimate = "≈ 16 MB",
            recommendedAccel = "GPU Delegate",
            inputSpec = "256×256×3 Float32（[0, 1] 归一化）",
            outputSpec = "6×256×256 概率图（0背景/1头发/2身体皮肤/3脸部皮肤/4衣物/5配饰）",
            pipelineSteps = listOf("Resize 256×256", "多类概率推理", "通道合并肤色保护膜", "Guided Filter 边缘精修"),
            coreUsagePoints = listOf(
                "调色与 HDR 提亮时利用类别 2+3（皮肤掩膜）降低对比度与饱和度增益，防止肤色发灰或过红。",
                "头发（class 1）与衣物（class 4）可独立实现发色替换与智能换装遮罩。",
                "工作台调用实机 ML Kit Selfie Segmentation 输出真实前景置信度掩膜并支持多模式合成。",
            ),
            optimizationTips = listOf(
                "多类掩膜与原图分辨率差异较大，建议用联合双边上采样（JBU）贴合发丝与肩颈边缘。",
                "若只需二值人像/背景掩膜，可改用 256×256 的 selfie_segmenter 以提速约 3×。",
            ),
            codeSnippet = """
val options = SelfieSegmenterOptions.Builder()
    .setDetectorMode(SelfieSegmenterOptions.SINGLE_IMAGE_MODE)
    .build()
val segmenter = Segmentation.getClient(options)
segmenter.process(InputImage.fromBitmap(bitmap, 0)).addOnSuccessListener { mask ->
    val buffer = mask.buffer // [0..1] 前景概率
    val mw = mask.width
    val mh = mask.height
}
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
            sliders = listOf(SliderControlSpec("feather", "边缘羽化", 0.05f, 1f, 0.35f)),
            presets = listOf(
                PresetChipSpec("mask", "掩膜高亮"),
                PresetChipSpec("cutout", "透明抠图"),
                PresetChipSpec("bokeh", "人像虚化"),
                PresetChipSpec("studio_bg", "纯色背景"),
            ),
            defaultPreset = "mask",
        ),
        EdgeModel(
            id = "modnet",
            index = 6,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "人像抠图",
            implementation = "ML Kit 单通道人像掩膜 + 本地合成",
            modelName = "MODNet",
            artifactFile = "modnet_photographic_portrait_matting.onnx",
            summary = "无绿幕实时人像 Alpha 抠图，发丝与半透明边缘细腻自然",
            formatTag = ".onnx / .mnn / .tflite",
            runtimeEngine = "MNN / ONNX Runtime / LiteRT",
            modelSizeEstimate = "≈ 25 MB (FP32) / 6.5 MB (INT8)",
            recommendedAccel = "GPU / CoreML / QNN",
            inputSpec = "512×512（或 32 倍数动态尺寸）RGB，归一化至 [-1, 1]",
            outputSpec = "单通道连续 Alpha Matte（[0, 1] 软透明度，非二值）",
            pipelineSteps = listOf("保持长宽比缩放", "MODNet 预测 Alpha", "边缘颜色去溢色", "透明合成/背景替换"),
            coreUsagePoints = listOf(
                "区别于二值语义分割，Matting 直接回归连续 Alpha 值，能保留逆光发丝与薄纱细节。",
                "输出合成前建议执行 Foreground Color Estimation（去背景色污染），避免浅背景留白边。",
                "工作台基于实机 ML Kit Selfie 分割生成软边 Alpha 抠图，可直接对比透明棋盘格与虚化效果。",
            ),
            optimizationTips = listOf(
                "证件照/海报静态抠图可放大输入至 768 长边；视频流用 384×512 可跑满 30fps。",
                "量化 INT8 前需用人像发丝数据集做敏感层保护，否则发梢易出现块状伪影。",
            ),
            codeSnippet = """
// Alpha 合成公式（含软边过渡）
val alpha = rawMask[i].coerceIn(0f, 1f)
val outR = (fgR * alpha + bgR * (1f - alpha)).toInt()
val outG = (fgG * alpha + bgG * (1f - alpha)).toInt()
val outB = (fgB * alpha + bgB * (1f - alpha)).toInt()
// 导出透明 PNG 时保留 ARGB 通道即可
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
            sliders = listOf(SliderControlSpec("feather", "边缘过渡", 0.05f, 1f, 0.55f)),
            presets = listOf(
                PresetChipSpec("cutout", "透明抠图"),
                PresetChipSpec("studio_bg", "深蓝背景"),
                PresetChipSpec("bokeh", "散景虚化"),
            ),
            defaultPreset = "cutout",
        ),
        EdgeModel(
            id = "pp_humanseg",
            index = 7,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "人像分割预览",
            implementation = "ML Kit 单通道人像掩膜 + 本地合成",
            modelName = "PP-HumanSeg",
            artifactFile = "pp_humanseg_lite_192x192.onnx",
            summary = "超轻量实时人像分割，常作为瘦身/美体时锁背景防墙体拉歪的掩膜",
            formatTag = ".onnx / MNN / NCNN / Paddle Lite",
            runtimeEngine = "MNN / NCNN / Paddle Lite",
            modelSizeEstimate = "≈ 1.2~5 MB",
            recommendedAccel = "CPU XNNPACK / Vulkan",
            inputSpec = "192×192×3（或 256×144 横屏），均值 [0.5] 方差 [0.5]",
            outputSpec = "2 通道人像/背景置信度图（可时序平滑防闪烁）",
            pipelineSteps = listOf("低分极速推理", "双边滤波去噪点", "与上帧 EMA 融合", "送入形变 Shader 锁背景"),
            coreUsagePoints = listOf(
                "体积极小、算力开销极低，在低端安卓机上也可作为后台常驻辅助掩膜。",
                "核心工程用法：在瘦身/拉长腿时作为背景权重锁（background lock），防止柱子与门框跟着弯曲。",
                "工作台使用实机 ML Kit 分割掩膜演示轻量化人像提取与纯色替换。",
            ),
            optimizationTips = listOf(
                "作为背景锁掩膜时，建议先适当膨胀（dilate）2~3 像素，避免人体边缘发生拉扯断裂。",
                "开启 FP16 推理几乎零精度损失，且内存带宽减半。",
            ),
            codeSnippet = """
// 在瘦身形变网格中将背景锁权重作为衰减因子
val bodyWeight = maskSampler(uv) // 1=人体, 0=墙面背景
val safeDisplacement = desiredDisplacement * smoothstep(0.15f, 0.75f, bodyWeight)
val warpedUv = uv + safeDisplacement
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.FULLBODY,
            sliders = listOf(SliderControlSpec("feather", "掩膜边界", 0.05f, 1f, 0.25f)),
            presets = listOf(
                PresetChipSpec("mask", "掩膜锁区"),
                PresetChipSpec("studio_bg", "替换背景"),
                PresetChipSpec("cutout", "极速抠图"),
            ),
            defaultPreset = "mask",
        ),
        EdgeModel(
            id = "sam2_tiny",
            index = 8,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "通用/交互抠图",
            implementation = "RGB 色差连通区域生长，不运行 SAM",
            modelName = "SAM 2.1 Tiny",
            artifactFile = "sam2.1_hiera_tiny_encoder/decoder.onnx",
            summary = "点选/框选任意物体交互式抠图（较重，建议按需下载 + 量化）",
            formatTag = ".onnx / ExecuTorch",
            runtimeEngine = "ONNX Runtime / ExecuTorch",
            modelSizeEstimate = "≈ 150 MB (FP32) / 40 MB (INT8)",
            recommendedAccel = "按需下载 + NPU/GPU",
            inputSpec = "Encoder: 1024×1024×3；Decoder: 图像特征 + 点/框 Prompt 坐标",
            outputSpec = "3 张候选多尺度掩膜 + IoU 质量评分（取最高分掩膜）",
            pipelineSteps = listOf("一次性提取 Image Embedding", "接收用户点击/框选", "毫秒级 Decoder 解码", "多轮正负点微调"),
            coreUsagePoints = listOf(
                "关键架构：Encoder 与 Decoder 必须拆分部署！换图时仅跑 1 次 Encoder，后续每次点选仅跑 Decoder（<20ms）。",
                "因权重较大，生产环境建议走动态功能模块（Play Feature Delivery）按需下载，不要内置 APK。",
                "工作台提供真实点击交互模式：轻点画面任意物体即可按颜色连通性实时区域生长抠图。",
            ),
            optimizationTips = listOf(
                "用户未进入「智能抠图」页面前不预加载模型，退出编辑页及时释放 Encoder 显存。",
                "长按/双击支持添加负样本点（label=0），高效剔除误选区域。",
            ),
            codeSnippet = """
// Encoder: 换图时仅执行 1 次
val imageEmbeddings = samEncoder.run(mapOf("image" to imgTensor1024))
// Decoder: 每次用户点击实时执行（< 20 ms）
val decoderOut = samDecoder.run(mapOf(
    "image_embeddings" to imageEmbeddings,
    "point_coords" to floatArrayOf(tapX, tapY),
    "point_labels" to floatArrayOf(1f), // 1=前景点, 0=背景排除点
))
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.SCENE,
            interactionMode = CanvasInteractionMode.TAP_POINT,
            sliders = listOf(SliderControlSpec("tolerance", "选区容差", 0.1f, 1f, 0.38f)),
        ),
        EdgeModel(
            id = "u2net_birefnet",
            index = 9,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "人像背景移除",
            implementation = "ML Kit 单通道人像掩膜 + 本地合成",
            modelName = "U²-Net / BiRefNet-Lite",
            artifactFile = "u2netp.onnx / birefnet_lite.onnx",
            summary = "商品/静物/人像通用去背景，电商白底图与贴纸制作主力",
            formatTag = ".onnx / NCNN",
            runtimeEngine = "ONNX Runtime / NCNN",
            modelSizeEstimate = "U²-Netp 4.7 MB / BiRefNet-Lite 170 MB",
            recommendedAccel = "GPU / NNAPI / QNN",
            inputSpec = "U²-Netp: 320×320×3；BiRefNet-Lite: 512×512 或 1024×1024",
            outputSpec = "显著性前景概率图（0~1），直接作为抠图 Alpha",
            pipelineSteps = listOf("显著性主体预测", "最大连通域过滤", "边缘羽化去毛刺", "透明 PNG / 白底导出"),
            coreUsagePoints = listOf(
                "U²-Netp 仅 4.7 MB，非常适合端侧内置做快速贴纸与粗抠图；BiRefNet-Lite 对镂空/透明瓶边缘更强。",
                "支持人像、宠物、咖啡杯、绿植等任意显著主体，无需提前分类。",
                "工作台基于实机 ML Kit 前景分割演示通用主体抠图与背景替换流程。",
            ),
            optimizationTips = listOf(
                "电商商品去背景时可结合目标检测框先裁剪主体再送入 U²-Net，相当于免费放大有效分辨率。",
                "生成贴纸时可对 Alpha 图做一次外扩描边，打造醒目白色贴纸轮廓。",
            ),
            codeSnippet = """
// 显著性前景去背景标准流程
val resized = Bitmap.createScaledBitmap(src, 320, 320, true)
val saliencyMask = u2netSession.infer(resized) // 输出 0..1 软掩膜
val fullMask = Bitmap.createScaledBitmap(saliencyMask, src.width, src.height, true)
val stickerPng = PorterDuffComposite.applyAlphaMask(src, fullMask)
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.PORTRAIT,
            sliders = listOf(SliderControlSpec("feather", "边缘平滑", 0.05f, 1f, 0.35f)),
            presets = listOf(
                PresetChipSpec("cutout", "透明去背"),
                PresetChipSpec("studio_bg", "纯色棚拍"),
                PresetChipSpec("bokeh", "主体突出"),
            ),
            defaultPreset = "cutout",
        ),
        EdgeModel(
            id = "deeplab_sky",
            index = 10,
            category = ModelCategory.SEGMENTATION,
            taskTitle = "天空估算与替换",
            implementation = "按色相、亮度和位置估算天空",
            modelName = "DeepLabV3-MobileNetV3 / PP-LiteSeg",
            artifactFile = "deeplabv3_mobilenetv3.tflite",
            summary = "天空分割（一键换天空）与建筑/道路/植被区域语义分割",
            formatTag = ".tflite / .onnx / NCNN",
            runtimeEngine = "LiteRT / ONNX Runtime / NCNN",
            modelSizeEstimate = "≈ 4~11 MB",
            recommendedAccel = "GPU Delegate",
            inputSpec = "513×513×3 或 512×512×3 RGB（归一化 [-1, 1]）",
            outputSpec = "类别掩膜（ADE20K / Cityscapes 中提取 Sky 天空通道）",
            pipelineSteps = listOf("语义分割推理", "提取天空通道 + 引导滤波", "前景自动环境光染色", "晚霞/晴空/星空融合"),
            coreUsagePoints = listOf(
                "换天空不仅要替换天空像素，更关键的是把前景建筑/人物也按新天空主色做 10%~20% 环境光同步（Relighting）。",
                "PP-LiteSeg 在同等精度下推理速度优于 DeepLabV3，适合 4K 风景大图实时预览。",
                "工作台内置晴空蔚蓝、暮色晚霞、星夜紫蓝三套实时天空替换预览与掩膜查看。",
            ),
            optimizationTips = listOf(
                "在树枝/电线交错区域易出现空洞，可用原图高频亮度信息引导 Alpha 羽化融合。",
                "对室内照片检测天空像素占比低于 3% 时，主动提示「当前场景未检测到天空」。",
            ),
            codeSnippet = """
// 提取 ADE20K 天空类 (classId == 2) 并平滑融合
val skyProb = softmax(logits)[SKY_CLASS_ID]
val refined = guidedFilter(guide = lumaGray, input = skyProb, radius = 8)
val finalColor = lerp(originalPixel, sunsetSkyPixel, refined * blendStrength)
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.FULLBODY,
            sliders = listOf(SliderControlSpec("blend", "天空融合度", 0.1f, 1f, 0.78f)),
            presets = listOf(
                PresetChipSpec("sunset", "暮色晚霞"),
                PresetChipSpec("blue_sky", "晴空蔚蓝"),
                PresetChipSpec("starry", "星夜紫蓝"),
            ),
            defaultPreset = "sunset",
        ),
        EdgeModel(
            id = "mediapipe_pose_hand",
            index = 11,
            category = ModelCategory.POSE_WARP,
            taskTitle = "人体姿态",
            implementation = "ML Kit 人体姿态，不单独检测手部",
            modelName = "MediaPipe Pose / Hand Landmarker",
            artifactFile = "pose_landmarker.task / hand_landmarker.task",
            summary = "33 点全身姿态骨骼 + 21 点手部关键点检测，支持构图与美体锚点",
            formatTag = ".task",
            runtimeEngine = "MediaPipe Tasks Vision / ML Kit",
            modelSizeEstimate = "Pose 5.8 MB / Hand 7.8 MB",
            recommendedAccel = "GPU Delegate",
            inputSpec = "256×256（Pose）/ 224×224（Hand）ROI",
            outputSpec = "33 个全身关键点（含 x/y/z/visibility）+ 21 个手指关节 3D 坐标",
            pipelineSteps = listOf("人体/手掌粗检", "骨骼点坐标回归", "置信度阈值滤波", "驱动骨骼绘制或形变"),
            coreUsagePoints = listOf(
                "33 点涵盖鼻/眼/耳/肩/肘/腕/髋/膝/踝/脚尖，可自动判断全身比例与站姿倾斜度。",
                "结合手部 21 点可实现空中手势快门、比心贴纸对齐与美甲虚拟试戴。",
                "工作台直接调用内置离线 33 点 Pose 模型在本地完成全身骨骼检测，无需联网或远程下载。",
            ),
            optimizationTips = listOf(
                "实时视频流必须配合 One Euro Filter 平滑关键点抖动，避免瘦身或贴纸频闪。",
                "静态精修模式选用 heavy/accurate 权重，提升侧身与遮挡姿态的稳定性。",
            ),
            codeSnippet = """
val options = PoseDetectorOptions.Builder()
    .setDetectorMode(PoseDetectorOptions.SINGLE_IMAGE_MODE)
    .build()
val detector = PoseDetection.getClient(options)
detector.process(InputImage.fromBitmap(bitmap, 0)).addOnSuccessListener { pose ->
    val leftShoulder = pose.getPoseLandmark(PoseLandmark.LEFT_SHOULDER)?.position
    val leftHip = pose.getPoseLandmark(PoseLandmark.LEFT_HIP)?.position
}
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.FULLBODY,
        ),
        EdgeModel(
            id = "rtmpose",
            index = 12,
            category = ModelCategory.POSE_WARP,
            taskTitle = "人体骨架预览",
            implementation = "ML Kit 人体姿态",
            modelName = "RTMPose（MMPose）",
            artifactFile = "rtmpose_s_256x192.onnx",
            summary = "轻量高精度人体骨骼点（SimCC 架构），瘦身/长腿/美体核心锚点",
            formatTag = ".onnx / MNN / NCNN",
            runtimeEngine = "MNN / NCNN / ONNX Runtime",
            modelSizeEstimate = "≈ 5~14 MB（Tiny/Small）",
            recommendedAccel = "CPU INT8 / GPU",
            inputSpec = "人体框裁剪后 256×192×3（宽高比 3:4）",
            outputSpec = "SimCC 一维 X/Y 分类分布 → 亚像素 17/133 关键点",
            pipelineSteps = listOf("人体框检测裁剪", "SimCC 一维坐标回归", "肩/腰/髋/腿锚点计算", "美体控制网生成"),
            coreUsagePoints = listOf(
                "相比热图回归，SimCC 把 2D 位置预测解耦成两条 1D 向量分类，移动端算力极省且精度更高。",
                "肩宽、腰线与踝关节的亚像素精度直接决定瘦身/拉长腿控制网的对称与自然程度。",
                "工作台直接调用内置离线 33 点骨骼模型并在本地绘制全身锚点连线，全程离线无网络依赖。",
            ),
            optimizationTips = listOf(
                "多人物合照先检出所有人框，再按框面积排序或允许用户点选目标人物进行美体。",
                "导出 ONNX 时合并 SimCC argmax 前处理可减少端侧内存拷贝。",
            ),
            codeSnippet = """
// SimCC 后处理：在 X(192*2) 与 Y(256*2) 向量上取峰值并除以 split_ratio(2.0)
val px = simccX[k].indices.maxByOrNull { simccX[k][it] }!! / 2.0f
val py = simccY[k].indices.maxByOrNull { simccY[k][it] }!! / 2.0f
// 将 (px, py) 经逆仿射矩阵映射回原图坐标作为美体锚点
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.FULLBODY,
        ),
        EdgeModel(
            id = "mesh_body_warp",
            index = 13,
            category = ModelCategory.POSE_WARP,
            taskTitle = "图片形变/瘦身",
            implementation = "局部像素形变，可选 ML Kit 人像掩膜",
            modelName = "Pose + 分割 + GPU 网格形变（MLS/TPS）",
            artifactFile = "pose + humanseg + warp.glsl",
            summary = "端侧 60fps 实时瘦身、长腿、瘦脸，掩膜锁背景防墙体门框拉歪",
            formatTag = "模型 + GLES/Vulkan Shader",
            runtimeEngine = "ML Kit + OpenGL ES / Vulkan",
            modelSizeEstimate = "Shader < 10 KB（复用姿态与分割模型）",
            recommendedAccel = "GPU 顶点/片元着色器",
            inputSpec = "原图纹理 + 人像掩膜 + 姿态锚点控制点位移向量",
            outputSpec = "实时 60fps 无锯齿反向映射形变图像",
            pipelineSteps = listOf("骨骼定位腰/腿区间", "人像掩膜锁定背景", "MLS/TPS 网格计算", "GPU 纹理重采样"),
            coreUsagePoints = listOf(
                "传统液化会拉歪背景墙砖和地平线；叠加人像掩膜做位移衰减即可显著保持建筑线条笔直。",
                "采用「反向映射（Inverse Warping）」采样原图纹理，避免正向推像素造成撕裂与空洞。",
                "工作台融合实机 ML Kit Selfie 背景锁掩膜，切换开关即可直观对比背景建筑线是否被拉歪！",
            ),
            optimizationTips = listOf(
                "将形变计算放在 32×32 或 64×64 低密网格顶点着色器上执行，轻松稳住 60fps。",
                "瘦脸/长腿多个参数应叠加进同一张 Displacement Map，避免多次重采样导致画面发糊。",
            ),
            codeSnippet = """
// 开启背景锁：借助实机人像掩膜阻尼背景位移
val bgFactor = if (lockBackground) personMask[idx] else 1f
val shiftX = (x - centerX) * slimStrength * waistFalloff * bgFactor
val srcX = (x + shiftX).roundToInt().coerceIn(0, width - 1)
// 生产环境改为 GLES 3.0 Shader texture2D(uTex, uv + disp * mask)
            """.trimIndent(),
            engineType = EngineType.HYBRID,
            defaultSample = SampleAsset.FULLBODY,
            supportsBackgroundLock = true,
            sliders = listOf(
                SliderControlSpec("slim", "瘦身强度", 0f, 1f, 0.55f),
                SliderControlSpec("leg", "长腿拉伸", 0f, 1f, 0.35f),
            ),
        ),
    )
}
