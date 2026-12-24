package com.example.data

object EdgeModelCatalogPart2 {

    val partTwoModels = listOf(
        EdgeModel(
            id = "fbbr",
            index = 14,
            category = ModelCategory.POSE_WARP,
            taskTitle = "局部瘦身",
            implementation = "局部像素形变，可选 ML Kit 人像掩膜",
            modelName = "FBBR（Flow-Based Body Reshaping）",
            artifactFile = "fbbr_flow_estimator.onnx",
            summary = "直接预测 2D 密集光流场实现全身自然瘦身形变（学术开源参考）",
            formatTag = ".onnx（需自研转换/蒸馏）",
            runtimeEngine = "ONNX Runtime / NCNN",
            modelSizeEstimate = "≈ 18~45 MB（蒸馏后可压至 8 MB）",
            recommendedAccel = "GPU / NPU FP16",
            inputSpec = "256×256 或 512×512 人像图 + 目标瘦身程度标量 s ∈ [-1, 1]",
            outputSpec = "2×H×W 密集 2D 光流场（dx, dy）+ 上采样 grid_sample 渲染",
            pipelineSteps = listOf("低分预测光流场", "双线性上采样至原图", "与背景锁掩膜融合", "Warping 重建高清成片"),
            coreUsagePoints = listOf(
                "传统规则算法难以兼顾肩颈、手臂与衣褶比例；FBBR 由网络直接学习全局协调的形变场。",
                "高分辨率图像无需全图过网络：仅在 256×256 预测光流场，再平滑上采样 Warp 4K 原图。",
                "工作台提供实时全身光流形变预览（支持与实机人像掩膜结合锁背景）。",
            ),
            optimizationTips = listOf(
                "原始论文模型偏重，落地端侧时建议以 U-Net + Depthwise Conv 进行知识蒸馏。",
                "对光流场做幅度截断（clamp）与高斯平滑，可彻底避免极端参数下的畸变伪影。",
            ),
            codeSnippet = """
// 端到端光流场形变核心采样公式（低分流场 -> 高清原图）
val flow = fbbrSession.predictFlow(lowResImage, degree = 0.6f)
val flowFull = bilinearUpsample(flow, origWidth, origHeight)
val warped = gridSample(originalBitmap, baseGrid + flowFull * strength)
            """.trimIndent(),
            engineType = EngineType.HYBRID,
            defaultSample = SampleAsset.FULLBODY,
            supportsBackgroundLock = true,
            sliders = listOf(
                SliderControlSpec("slim", "瘦身强度", 0f, 1f, 0.50f),
                SliderControlSpec("leg", "比例拉伸", 0f, 1f, 0.25f),
            ),
        ),
        EdgeModel(
            id = "hdrnet",
            index = 15,
            category = ModelCategory.LIGHT_COLOR,
            taskTitle = "局部光影/HDR",
            implementation = "局部色调映射",
            modelName = "HDRNet",
            artifactFile = "hdrnet_bilateral_grid.tflite",
            summary = "低分预测双边网格 + GPU 实时插值，实现局部曝光/光影通透与 HDR 增强",
            formatTag = ".tflite + GLES Shader",
            runtimeEngine = "LiteRT + OpenGL ES 3.0",
            modelSizeEstimate = "≈ 1.9 MB",
            recommendedAccel = "GPU 3D 纹理插值",
            inputSpec = "256×256×3 低分缩略图 + 全分辨率引导图（Guide Map）",
            outputSpec = "16×16×8×12 仿射变换双边网格（Bilateral Grid）",
            pipelineSteps = listOf("256×256 预测双边网格", "全图计算单通道 Guide", "GPU 3D 三线性切片", "仿射色彩矩阵渲染"),
            coreUsagePoints = listOf(
                "HDRNet 是移动端计算摄影经典架构：推理成本与原图分辨率几乎无关，可实时处理 12MP/48MP 大图。",
                "利用边缘保持的 Bilateral Grid 切片，提亮暗部同时不会把天空高光冲爆或产生光晕 Halo。",
                "工作台提供实时双边基底分层算法：自由调节阴影提亮、高光压制与局部对比度。",
            ),
            optimizationTips = listOf(
                "双边网格作为 GL_TEXTURE_3D 上传 GPU，在片元着色器内仅需 1 次 3D 采样即可完成全图 HDR。",
                "建议配合肤色保护掩膜，适当减弱人脸区域的局部微对比度增益。",
            ),
            codeSnippet = """
// GLES 3.0 双边网格切片伪代码（Slicing）
// 1. 低分 TFLite 输出 grid[16, 16, 8, 12]
// 2. 片元着色器按 (uv.x, uv.y, guideLuma) 采样仿射系数 (3x4 矩阵)
vec3 hdrColor = vec3(
    dot(coeffR.rgb, src.rgb) + coeffR.a,
    dot(coeffG.rgb, src.rgb) + coeffG.a,
    dot(coeffB.rgb, src.rgb) + coeffB.a
);
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(
                SliderControlSpec("shadow", "阴影提亮", 0f, 1f, 0.72f),
                SliderControlSpec("highlight", "高光压制", 0f, 1f, 0.45f),
                SliderControlSpec("contrast", "局部通透", 0f, 1f, 0.38f),
            ),
        ),
        EdgeModel(
            id = "zero_dce",
            index = 16,
            category = ModelCategory.LIGHT_COLOR,
            taskTitle = "暗光增强",
            implementation = "迭代曲线提亮",
            modelName = "Zero-DCE / SCI",
            artifactFile = "zero_dce_plus.onnx",
            summary = "KB 级极速低照度提亮与曝光增强，无需成对暗光训练数据",
            formatTag = ".onnx / NCNN",
            runtimeEngine = "ONNX Runtime / NCNN / LiteRT",
            modelSizeEstimate = "Zero-DCE++ ≈ 42 KB / SCI ≈ 18 KB",
            recommendedAccel = "CPU / GPU 极速直推",
            inputSpec = "任意缩放低照度 RGB（[0, 1] 归一化）",
            outputSpec = "逐像素高阶曲线参数 α（LE(x) = x + α·x·(1-x)）",
            pipelineSteps = listOf("轻量网络预测 α 图", "迭代执行二次提亮曲线", "保留高光不溢出", "可叠加 NAFNet 降噪"),
            coreUsagePoints = listOf(
                "仅数十 KB 体积极致轻巧，非常适合随 APK 打包内置，无需按需下载。",
                "核心公式 LE(x; α) = x + α·x·(1-x) 天生满足单调且有界（0~1），自然避免死白过曝。",
                "工作台直接运行真实的迭代二次曲线提亮公式，拖拽强度与迭代次数即可观察暗巷细节浮现。",
            ),
            optimizationTips = listOf(
                "纯暗光提亮会同时放大传感器暗电流噪点，工程上建议串联轻度去噪或双边滤波。",
                "在极端黑夜场景可限制迭代上限，防止夜空变成灰白。",
            ),
            codeSnippet = """
// Zero-DCE 核心迭代曲线（与实机工作台实现一致）
repeat(iterations) { // 通常 4~8 次
    r += alpha * r * (1f - r)
    g += alpha * g * (1f - g)
    b += alpha * b * (1f - b)
}
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(
                SliderControlSpec("strength", "曲线增益 α", 0.05f, 1f, 0.65f),
                SliderControlSpec("iterations", "迭代轮数", 1f, 8f, 5f),
            ),
        ),
        EdgeModel(
            id = "depth_anything_v2",
            index = 17,
            category = ModelCategory.LIGHT_COLOR,
            taskTitle = "虚拟补光/景深",
            implementation = "人像掩膜与空间先验模拟景深，非深度推理",
            modelName = "Depth Anything V2 Small",
            artifactFile = "depth_anything_v2_vits.tflite",
            summary = "单目深度估计；配合 Shader 实现散景虚化与推导法线做 3D 虚拟补光",
            formatTag = ".tflite / .onnx",
            runtimeEngine = "LiteRT / ONNX Runtime",
            modelSizeEstimate = "≈ 95 MB (FP32) / 25 MB (INT8)",
            recommendedAccel = "GPU / NPU FP16",
            inputSpec = "518×518×3 RGB（ImageNet 标准化）",
            outputSpec = "单通道相对深度图（近大远小，归一化至 [0, 1]）",
            pipelineSteps = listOf("单目深度推理", "深度图边缘对齐", "算子推导 3D 法线图", "景深虚化 / 虚拟打光"),
            coreUsagePoints = listOf(
                "拿到相对深度图后即可同时解锁两大高级修图功能：真实远近散景（Bokeh）与 3D 方向虚拟补光。",
                "通过深度梯度 ∂Z/∂x、∂Z/∂y 构造表面法线 Normal = normalize(-dx, -dy, 1)，再与虚拟光源向量点积即可打出立体轮廓光。",
                "工作台融合实机 ML Kit 主体分割掩膜估算深度图，支持实时查看热力深度图、散景与旋转光源补光。",
            ),
            optimizationTips = listOf(
                "静态修图时仅在导图阶段推理 1 次深度图，后续用户拖动光圈和光源方向完全由 Shader 实时驱动。",
                "散景虚化避免用简单高斯模糊，改为圆盘/六边形核可呈现专业单反光斑。",
            ),
            codeSnippet = """
// 从深度图推导法线并计算 3D 方向虚拟补光
val dx = depth(x + 1, y) - depth(x - 1, y)
val dy = depth(x, y + 1) - depth(x, y - 1)
val normal = normalize(Vec3(-dx * scale, -dy * scale, 1f))
val lightBoost = max(0f, dot(normal, normalize(lightDir))) * strength
            """.trimIndent(),
            engineType = EngineType.HYBRID,
            defaultSample = SampleAsset.PORTRAIT,
            sliders = listOf(
                SliderControlSpec("bokeh", "散景虚化", 0f, 1f, 0.58f),
                SliderControlSpec("light_angle", "光源角度", 0f, 360f, 45f, "°"),
                SliderControlSpec("light_strength", "补光强度", 0f, 1f, 0.45f),
            ),
            presets = listOf(
                PresetChipSpec("effect", "景深补光"),
                PresetChipSpec("depth", "深度热力图"),
            ),
            defaultPreset = "effect",
        ),
        EdgeModel(
            id = "seplut_3dlut",
            index = 18,
            category = ModelCategory.LIGHT_COLOR,
            taskTitle = "调色/色彩迁移",
            implementation = "曲线与颜色矩阵预设",
            modelName = "SepLUT / Image-Adaptive 3D LUT",
            artifactFile = "seplut_1d_3d.onnx",
            summary = "低分预测 1D+3D LUT 权重或调色参数 + 全图 GPU 查表实时渲染",
            formatTag = ".onnx / .tflite + GLES Shader",
            runtimeEngine = "ONNX Runtime / LiteRT + GLES",
            modelSizeEstimate = "≈ 0.5~3 MB",
            recommendedAccel = "GPU 3D 查表纹理",
            inputSpec = "256×256×3 低分图（预测 N 组基 LUT 融合系数）",
            outputSpec = "1D 影调曲线（256×3）+ 3D 色彩查找表（33×33×33）",
            pipelineSteps = listOf("低分预测融合权重", "线性合成专属 3D LUT", "上传 GL_TEXTURE_3D", "全图毫秒级查表调色"),
            coreUsagePoints = listOf(
                "SepLUT 把调色拆解为「成分独立的 1D 影调曲线」+「色彩交互 3D LUT」，参数更少且更不易偏色。",
                "一套 LUT 生成后可无缝复用到滤镜预览缩略图、全图导出甚至 4K 视频逐帧调色。",
                "工作台内置 5 套经典电影/胶片 1D+3×3 色彩预设，支持无极调节混合强度与原图左右拉帘对比。",
            ),
            optimizationTips = listOf(
                "Android 端使用 17³ 或 33³ 3D LUT 即可覆盖肉眼平滑度，纹理内存仅数百 KB。",
                "若叠加在原图色彩之上，建议留出 0%~100% 强度滑杆提升用户可控性。",
            ),
            codeSnippet = """
// 线性融合多组基 3D LUT 后进行三线性查表
vec3 lutColor = texture(uLut3D, clamp(srcColor, 0.0, 1.0)).rgb;
vec3 finalColor = mix(srcColor, lutColor, uIntensity);
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(SliderControlSpec("intensity", "滤镜强度", 0f, 1f, 0.85f)),
            presets = listOf(
                PresetChipSpec("teal_orange", "电影青橙"),
                PresetChipSpec("film_warm", "胶片暖调"),
                PresetChipSpec("japanese_cool", "日系清冷"),
                PresetChipSpec("cyber_neon", "赛博霓虹"),
                PresetChipSpec("mono_dramatic", "高反差黑白"),
            ),
            defaultPreset = "teal_orange",
        ),
        EdgeModel(
            id = "deep_wb",
            index = 19,
            category = ModelCategory.LIGHT_COLOR,
            taskTitle = "自动白平衡",
            implementation = "灰世界白平衡",
            modelName = "Deep White Balance（DeepWB）",
            artifactFile = "deep_wb_srgb.onnx",
            summary = "自动白平衡纠偏、混合光源色温修正与风格色温一键切换",
            formatTag = ".onnx / .tflite",
            runtimeEngine = "ONNX Runtime / LiteRT",
            modelSizeEstimate = "≈ 16 MB（剪枝后 ≈ 4 MB）",
            recommendedAccel = "GPU / CPU",
            inputSpec = "256×256 sRGB 图像（无需 RAW，直出 JPG/PNG 可修）",
            outputSpec = "3 张多风格映射参数（AWB / Tungsten 暖光 / Shade 冷阴）",
            pipelineSteps = listOf("估计当前光源色偏", "计算通道增益/映射矩阵", "混合风格色温", "应用至原图"),
            coreUsagePoints = listOf(
                "传统灰世界假设在大面积草地、夕阳或蓝天照片上易翻车；DeepWB 可语义识别真实中性色。",
                "支持「一键纠偏（AWB）」与「风格切换（冷调/暖调）」双能力，非常适合修室内暖黄混光。",
                "工作台内置灰世界自动纠偏强度 + 色温/色调微调滑杆，直观感受白平衡对画面的影响。",
            ),
            optimizationTips = listOf(
                "低分推理白平衡增益后，直接用 3×3 色彩矩阵作用于全尺寸原图即可保留全部锐度。",
                "对原本意境强烈的落日或霓虹夜景，建议默认 autoStrength 设在 0.45~0.65，保留氛围感。",
            ),
            codeSnippet = """
// 灰世界白平衡增益估计（轻量兜底）
val gray = (avgR + avgG + avgB) / 3.0
val gainR = 1.0 + (gray / avgR - 1.0) * autoStrength
val gainG = 1.0 + (gray / avgG - 1.0) * autoStrength
val gainB = 1.0 + (gray / avgB - 1.0) * autoStrength
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(
                SliderControlSpec("auto", "自动纠偏", 0f, 1f, 0.65f),
                SliderControlSpec("temp", "色温冷暖", -1f, 1f, 0f),
                SliderControlSpec("tint", "色调绿品", -1f, 1f, 0f),
            ),
        ),
        EdgeModel(
            id = "migan_lama",
            index = 20,
            category = ModelCategory.RESTORE,
            taskTitle = "涂抹消除/修复",
            implementation = "邻域扩散修补，不生成新纹理",
            modelName = "MI-GAN / LaMa-Dilated",
            artifactFile = "migan_pipeline_v2.tflite / lama_fp16.onnx",
            summary = "端侧离线涂抹擦除小物体/路人/杂物（MI-GAN ≈ 6 MB；LaMa 纹理更稳）",
            formatTag = ".tflite / .onnx / QNN",
            runtimeEngine = "LiteRT / ONNX Runtime / QNN",
            modelSizeEstimate = "MI-GAN ≈ 6 MB / LaMa ≈ 50~100 MB",
            recommendedAccel = "GPU / NPU FP16",
            inputSpec = "512×512×4（RGB + 二值涂抹 Mask 通道）",
            outputSpec = "512×512 修复图（仅把 Mask 区域羽化贴回原图）",
            pipelineSteps = listOf("用户涂抹生成 Mask", "外扩裁剪 512×512 ROI", "模型推理补全纹理", "泊松/羽化贴回原图"),
            coreUsagePoints = listOf(
                "工程黄金法则：不要把整张 4K 大图压进修复模型！只围绕涂抹包围盒外扩 1.5~2× 裁剪 ROI 推理，再贴回原图。",
                "MI-GAN 仅约 6 MB 且速度极快，适合擦电线/污点/小杂物；LaMa 对周期性砖墙/草地结构延展更稳。",
                "工作台提供真实手指涂抹蒙版画布：直接涂抹画面物体后点击「执行消除」即可实时修补。",
            ),
            optimizationTips = listOf(
                "将用户画笔 Mask 先做一次轻度膨胀（4~8 px），彻底包住物体阴影与边缘残影。",
                "贴回原图时只混合 Mask 内部像素，保证非涂抹区域画质零损失。",
            ),
            codeSnippet = """
// 仅裁剪涂抹包围盒上下文区域，避免全局缩放丢失分辨率
val cropRect = expandBoundingBox(maskBounds, contextRatio = 1.6f)
val roiImg = cropAndResize(original, cropRect, 512, 512)
val roiMask = cropAndResize(maskBitmap, cropRect, 512, 512)
val inpaintedRoi = miganSession.run(roiImg, roiMask)
val finalBitmap = blendBackWithFeather(original, inpaintedRoi, cropRect, maskBitmap)
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.SCENE,
            interactionMode = CanvasInteractionMode.BRUSH_MASK,
            sliders = listOf(
                SliderControlSpec("brush", "画笔粗细", 0.02f, 0.12f, 0.055f),
                SliderControlSpec("iters", "修补迭代", 12f, 48f, 28f),
            ),
        ),
        EdgeModel(
            id = "nafnet",
            index = 21,
            category = ModelCategory.RESTORE,
            taskTitle = "去噪与锐化",
            implementation = "双边滤波与锐化",
            modelName = "NAFNet",
            artifactFile = "nafnet_sidd_width32.onnx",
            summary = "图像降噪、去运动模糊与摩尔纹修复（无激活函数，NPU/GPU 极友好）",
            formatTag = ".onnx / .tflite / QNN",
            runtimeEngine = "ONNX Runtime / LiteRT / QNN",
            modelSizeEstimate = "≈ 12~65 MB（Width-32/64）",
            recommendedAccel = "QNN NPU / GPU",
            inputSpec = "Tile 分块输入 512×512×3（块间保留 32px 重叠）",
            outputSpec = "同尺寸残差降噪图（Output = Input + Residual）",
            pipelineSteps = listOf("大图 Overlap 分块", "NAFNet 残差预测", "重叠区余弦加权融合", "可选微锐化"),
            coreUsagePoints = listOf(
                "NAFNet 创新地去除了 ReLU/GELU/Sigmoid 等复杂非线性激活，替换为极简乘法门控（SimpleGate），移动端算子兼容性极佳。",
                "预测残差噪声图而非直接重构像素，保留细节能力明显优于普通自编码器。",
                "工作台内置保边双边滤波降噪 + 反锐化掩膜（USM）增强，适合在暗光街景上放大查看噪点抑制效果。",
            ),
            optimizationTips = listOf(
                "大图必须采用 Tiled 推理 + Overlap 线性融合，避免分块边界出现明显接缝。",
                "中度降噪常配合 15%~25% 原图回混，防止皮肤或墙面产生「塑料感」。",
            ),
            codeSnippet = """
// Overlap 分块推理伪代码
val tiles = ImageTiler.split(src, tileSize = 512, overlap = 32)
val restoredTiles = tiles.map { tile ->
    val residual = nafnetSession.infer(tile.bitmap)
    tile.copy(bitmap = addResidual(tile.bitmap, residual))
}
val output = ImageTiler.mergeWithLinearFeather(restoredTiles, src.width, src.height)
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(
                SliderControlSpec("denoise", "降噪强度", 0f, 1f, 0.58f),
                SliderControlSpec("sharpen", "边缘清晰", 0f, 1f, 0.35f),
            ),
        ),
        EdgeModel(
            id = "real_esrgan",
            index = 22,
            category = ModelCategory.RESTORE,
            taskTitle = "图像放大",
            implementation = "2× 插值放大与锐化",
            modelName = "Real-ESRGAN",
            artifactFile = "realesrgan-x4plus / animevideov3 (ncnn)",
            summary = "2×/4× 画质超分与老照片、二次元插画无损放大",
            formatTag = "NCNN + Vulkan",
            runtimeEngine = "NCNN + Vulkan Compute",
            modelSizeEstimate = "x4plus ≈ 33 MB / animevideov3 ≈ 2.4 MB",
            recommendedAccel = "Vulkan GPU",
            inputSpec = "Tile 128×128 或 256×256 RGB（Padding 防边界黑边）",
            outputSpec = "2× 或 4× 超高分辨率纹理重建图",
            pipelineSteps = listOf("Tile 切块 + Padding", "Vulkan Compute 推理", "去除冗余边缘", "拼接输出大图"),
            coreUsagePoints = listOf(
                "realesrgan-ncnn-vulkan 是移动端最成熟的开源方案，零 Python 依赖即可走 Android Vulkan GPU 加速。",
                "真实摄影人像推荐轻量 realesr-general-x4v3（带降噪强度混合参数），二次元图用 animevideov3（速度极快）。",
                "工作台提供 2× 双三次放大 + 自适应边缘清晰度重建预览，支持双指放大 4× 对比像素锐利度。",
            ),
            optimizationTips = listOf(
                "超分非常吃显存，Tile 大小应根据设备可用内存自适应（低端机 128，旗舰机 256~400）。",
                "任务耗时较长（数秒级），务必在前台展示分块进度条并支持随时取消。",
            ),
            codeSnippet = """
// JNI 调用 realesrgan-ncnn-vulkan 原生封装示例
val ok = RealEsrganNative.upscale(
    inputBitmap = srcBitmap,
    outputBitmap = outBitmap, // width*2, height*2
    modelName = "realesr-animevideov3",
    tileSize = 200,
    scale = 2,
    useVulkan = true
)
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.NIGHT,
            sliders = listOf(SliderControlSpec("clarity", "清晰重建", 0f, 1f, 0.55f)),
        ),
        EdgeModel(
            id = "yolo_detect",
            index = 23,
            category = ModelCategory.DETECT_SEARCH,
            taskTitle = "目标检测",
            implementation = "ML Kit 目标检测与分类",
            modelName = "YOLOX-Nano / YOLO11n",
            artifactFile = "yolox_nano.tflite / yolo11n_int8.onnx",
            summary = "通用物体检测（宠物、主体识别、商品定位与智能构图裁剪）",
            formatTag = ".onnx / .tflite / NCNN / MNN",
            runtimeEngine = "LiteRT / NCNN / MNN / ML Kit",
            modelSizeEstimate = "YOLOX-Nano ≈ 3.7 MB / YOLO11n ≈ 5.5 MB",
            recommendedAccel = "INT8 NPU / GPU",
            inputSpec = "Letterbox 缩放补灰边至 640×640×3（或 416×416）",
            outputSpec = "边界框 (cx, cy, w, h) + 类别概率 → NMS 去重输出",
            pipelineSteps = listOf("Letterbox 等比补边", "Nano 主干检测推理", "阈值过滤 + NMS", "框选反投原图坐标"),
            coreUsagePoints = listOf(
                "YOLOX-Nano（Apache-2.0）商用友好且无锚框设计，端侧极速；YOLO11n 精度更高但需关注许可证。",
                "检测出的主体框可直接驱动智能裁剪、电商商品自动抠图 ROI 定位、人宠美颜分支路由。",
                "工作台直接调用内置离线多目标检测模型，在本地绘制边界框与类别置信度，全程离线运行。",
            ),
            optimizationTips = listOf(
                "坐标反投回原图时务必扣除 Letterbox 补灰边的偏移量与缩放比例。",
                "INT8 量化可使 NPU 速度提升 2.5×~4×，建议用代表性场景图做校准集。",
            ),
            codeSnippet = """
val options = ObjectDetectorOptions.Builder()
    .setDetectorMode(ObjectDetectorOptions.SINGLE_IMAGE_MODE)
    .enableMultipleObjects()
    .enableClassification()
    .build()
ObjectDetection.getClient(options)
    .process(InputImage.fromBitmap(bitmap, 0))
    .addOnSuccessListener { objs ->
        objs.forEach { obj ->
            val label = obj.labels.maxByOrNull { it.confidence }?.text
        }
    }
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.SCENE,
            licenseNote = "许可提示：YOLO11 / Ultralytics 为 AGPL-3.0 协议，闭源商用需购买商业授权；YOLOX 为 Apache-2.0 协议。",
        ),
        EdgeModel(
            id = "aesthetic_quality",
            index = 24,
            category = ModelCategory.DETECT_SEARCH,
            taskTitle = "画质打分",
            implementation = "画质统计与规则评分",
            modelName = "NIMA-MobileNet / MUSIQ / GAIC",
            artifactFile = "nima_mobilenetv2.tflite",
            summary = "照片美学打分、画质初筛（废片筛选）与智能裁剪候选框评分",
            formatTag = ".tflite / .onnx",
            runtimeEngine = "LiteRT / ONNX Runtime",
            modelSizeEstimate = "NIMA ≈ 9 MB / MUSIQ ≈ 27 MB",
            recommendedAccel = "CPU INT8 / GPU",
            inputSpec = "224×224×3 RGB（NIMA）或多尺度金字塔（MUSIQ）",
            outputSpec = "1~10 分概率分布（加权均值 + 标准差作为美学分）",
            pipelineSteps = listOf("锐度/曝光快速初筛", "美学分布推理", "构图三分线权重评估", "输出综合建议"),
            coreUsagePoints = listOf(
                "连拍选片与废片清理的经典流水线：先用拉普拉斯方差秒筛模糊图，再用 NIMA/MUSIQ 给清晰候选打美学分。",
                "GAIC 专为智能裁剪设计，一次推理给多个候选比例框同时打分，挑出最佳构图。",
                "工作台实时计算图像的拉普拉斯清晰度、曝光均衡度、动态范围、色彩饱和度与三分线构图权重，并可叠加九宫格参照线。",
            ),
            optimizationTips = listOf(
                "在批量相册扫描时先做 160px 缩略图硬指标筛选，仅对 Top 30% 调用深度美学模型。",
                "结合人脸闭眼概率（ML Kit Face）可进一步提升合影选片准确度。",
            ),
            codeSnippet = """
// 计算拉普拉斯响应均值作为无参考清晰度初筛指标
val lap = abs(4f * luma(x, y) - luma(x - 1, y) - luma(x + 1, y) - luma(x, y - 1) - luma(x, y + 1))
val sharpnessScore = (lapSum / count * 4.5f).coerceIn(20f, 98f)
// NIMA 模型则对 10 维得分分布求期望: score = sum(prob[i] * (i + 1))
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.FULLBODY,
        ),
        EdgeModel(
            id = "siglip_dinov2",
            index = 25,
            category = ModelCategory.DETECT_SEARCH,
            taskTitle = "相册检索/相似图",
            implementation = "64 维颜色与空间统计特征，非语义检索",
            modelName = "SigLIP / DINOv2-Small",
            artifactFile = "siglip_vision_int8.onnx / dinov2_vits14.onnx",
            summary = "图像向量特征提取（以文搜图、相似图去重、滤镜场景智能召回）",
            formatTag = ".onnx / .tflite",
            runtimeEngine = "ONNX Runtime / LiteRT",
            modelSizeEstimate = "DINOv2-S ≈ 22 MB (INT8) / SigLIP ≈ 85 MB",
            recommendedAccel = "INT8 NPU / GPU",
            inputSpec = "224×224×3 或 384×384×3（RGB 归一化）",
            outputSpec = "384/768 维 L2 归一化特征向量（支持余弦检索）",
            pipelineSteps = listOf("视觉特征编码", "L2 单位向量归一化", "本地向量索引匹配", "相似度排序召回"),
            coreUsagePoints = listOf(
                "SigLIP 支持「图文跨模态对齐」，用户输入「海边日落」「猫咪」即可离线搜索本地相册。",
                "DINOv2-Small 无监督语义极强，极适合相似连拍图去重与「同风格滤镜场景推荐」。",
                "工作台使用实机 64 维 HSV+空间亮度特征向量，对当前导入图片与内置图库实时计算余弦相似度排名。",
            ),
            optimizationTips = listOf(
                "将特征向量通过 Float16/INT8 量化存入本地数据库（如 SQLite + HNSW 轻量索引），实现毫秒级万图检索。",
                "相册语义索引应在设备后台空闲充电时分批运行，避免前台耗电。",
            ),
            codeSnippet = """
// L2 归一化特征向量余弦相似度计算
fun cosineSimilarity(a: FloatArray, b: FloatArray): Float {
    var dot = 0f
    for (i in a.indices) dot += a[i] * b[i]
    return dot // 向量已完成 L2 归一化
}
// 阈值参考: > 0.92 相似连拍/重复图, > 0.72 语义近似场景
            """.trimIndent(),
            engineType = EngineType.DSP,
            defaultSample = SampleAsset.SCENE,
        ),
        EdgeModel(
            id = "paddleocr_mlkit",
            index = 26,
            category = ModelCategory.DETECT_SEARCH,
            taskTitle = "OCR / 改字 / 条码",
            implementation = "ML Kit 中文文字识别与条码扫描；本地扩散修补和文字重绘",
            modelName = "ML Kit 中文 OCR（PP-OCR 为候选）",
            artifactFile = "ML Kit 随包资源（无 PP-OCR ONNX 权重）",
            summary = "识别文字与条码，点击文字区域进行本地擦除、替换与预览",
            formatTag = "ML Kit + Android Bitmap",
            runtimeEngine = "ML Kit Chinese OCR + Barcode；本地像素扩散改字",
            modelSizeEstimate = "当前仅使用 ML Kit 随包资源；PP-OCR 为研究候选",
            recommendedAccel = "CPU XNNPACK / GPU",
            inputSpec = "原图全分辨率（建议长边 960~1280px 保持小字清晰）",
            outputSpec = "文字行多边形框 + 识别文本；条码类型 + 解码内容字符串",
            pipelineSteps = listOf("ML Kit 中文文字识别与定位", "条码扫描", "可选文字框扩散修补和系统字体重绘"),
            coreUsagePoints = listOf(
                "中英文混排文档与街景看板优选 PP-OCRv4/v5 Mobile 或 ML Kit Chinese Text Recognizer。",
                "工程上可并行跑 OCR + Barcode Scanner，一次导入即可同时提取卡片文字和二维码内容。",
                "工作台直接调用实机 Google ML Kit 中文 OCR + Barcode Scanning，在示例「静物文字」图上可直接识别 COFFEE LAB 2026 与二维码！",
            ),
            optimizationTips = listOf(
                "不要把拍照大图缩得太小（<640px 会严重损失小字号识别率），建议长边保持 1080~1440px。",
                "倾斜拍摄的票据或屏幕可先执行透视矫正再送入识别，准确率提升明显。",
            ),
            codeSnippet = """
val recognizer = TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
val scanner = BarcodeScanning.getClient()
val input = InputImage.fromBitmap(bitmap, 0)

recognizer.process(input).addOnSuccessListener { result ->
    val lines = result.textBlocks.flatMap { it.lines }
}
scanner.process(input).addOnSuccessListener { codes ->
    codes.forEach { Log.d("QR", it.rawValue.orEmpty()) }
}
            """.trimIndent(),
            engineType = EngineType.ML_KIT,
            defaultSample = SampleAsset.SCENE,
            interactionMode = CanvasInteractionMode.TAP_POINT,
        ),
    )
}
