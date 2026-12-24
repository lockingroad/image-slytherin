# EdgeVision · 端侧影像

用 Kotlin 和 Jetpack Compose 构建的 Android 图像实验工作台。选择内置样图或导入照片，可以查看检测结果、调整处理参数、对比原图，并查阅候选模型的接入参考。

**26 个入口不是 26 个独立模型。** 其中 11 个主要使用 ML Kit，4 个结合检测或分割与本地算法，11 个使用本地像素或统计处理。多个入口共享同一个检测器或掩膜。

## 先看一次真实输出

1. 打开「目标检测」，选择场景样图。画布下方显示本次运行的引擎和结果；只有 ML Kit 返回了分类标签，才会显示对应的分类置信度。
2. 打开「图片形变/瘦身」，选择全身样图，调整长腿拉伸并切换背景锁。锁定时，掩膜为零的像素不移动；分割失败或未找到前景时保留原图。
3. 打开「OCR / 改字 / 条码」，导入有字的图片，选择识别出的文字框或点击空白位置添加手动选区，输入替换文字（清空则擦除），设置对齐/颜色/字号后执行改字。画布可切换原图与处理图，保存结果会保存处理图。
4. 搜索 `SAM`，进入「通用/交互抠图」，点选一个区域并调整容差。当前是按颜色选取连通区域，不能理解物体语义。指南中的 SAM 权重、张量规格和示例代码仅供参考。

## 本地构建

使用 JDK 21、Android SDK Platform 37.0 和项目自带的 Gradle Wrapper 9.3.1。将 `JAVA_HOME` 和 `ANDROID_HOME` 指向本机安装目录，或在 `local.properties` 中设置 `sdk.dir`。在 SDK Manager 中安装平台及 Build Tools 并接受许可。首次构建需要联网下载依赖和 Robolectric 的 Android 运行库。

支持 Android 7.0（API 24）及以上，目标 API 37，打包 `arm64-v8a` 和 `x86_64`。在仓库根目录执行以下命令（Bash）：

```bash
# 仅用于本地 Debug；不要用该签名发布应用，也不要提交密钥文件。
if [ ! -s debug.keystore ]; then
  keytool -genkeypair -keystore debug.keystore -alias androiddebugkey \
    -storepass android -keypass android -keyalg RSA -keysize 2048 \
    -validity 10000 -dname "CN=Android Debug,O=Android,C=US"
fi

./gradlew :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug
```

- 安装包：`app/build/outputs/apk/debug/app-debug.apk`。
- 测试报告：`app/build/reports/tests/testDebugUnitTest/index.html`。
- 缺少 `google-services.json` 时，当前配置只发出警告；本地 Debug 验证不需要该文件。
- [GitHub Actions](.github/workflows/android-apk.yml) 在上传 Debug APK 前运行单元测试。

## 能力对照表

下表按首页编号排列。**当前实现**是应用执行的路径；**参考名称**用于查找指南，不说明已集成同名权重、运行时或加速后端。工作台显示的执行步骤优先于目录分类。

| # | 工具 | 当前实现 | 参考名称 |
|---:|---|---|---|
| 1 | 人脸检测 | ML Kit 人脸框、关键点及可用的表情概率 | BlazeFace |
| 2 | 人脸关键点 | ML Kit 二维轮廓，不输出三维网格 | MediaPipe Face Landmarker |
| 3 | 五官/妆容解析 | ML Kit 轮廓着色和全图平滑，不做逐像素五官分类 | BiSeNet |
| 4 | 人脸区域裁剪 | 根据人脸框裁剪，不做对齐、身份特征提取或比对 | InsightFace |
| 5 | 人像前景分割 | ML Kit 单通道人像掩膜，不区分头发与衣物 | Selfie Multiclass |
| 6 | 人像抠图 | 同一人像掩膜，调整边缘过渡并合成 | MODNet |
| 7 | 人像分割预览 | 同一人像掩膜，高亮或替换背景 | PP-HumanSeg |
| 8 | 通用/交互抠图 | 从点击位置按 RGB 色差扩展连通区域 | SAM 2.1 Tiny |
| 9 | 人像背景移除 | 同一人像掩膜，不支持任意商品主体分割 | U²-Net / BiRefNet-Lite |
| 10 | 天空估算与替换 | 按色相、亮度和画面位置估算，再融合背景 | DeepLabV3 / PP-LiteSeg |
| 11 | 人体姿态 | ML Kit 人体关节点和骨架，无独立手部检测 | MediaPipe Pose / Hand |
| 12 | 人体骨架预览 | 同一 ML Kit 姿态检测器 | RTMPose |
| 13 | 图片形变/瘦身 | 局部像素采样，可用人像掩膜约束位移 | GPU 网格形变 |
| 14 | 局部瘦身 | 同一形变算法，参数预设不同，不估计光流 | FBBR |
| 15 | 局部光影/HDR | 平滑亮度基底，调整阴影、高光和局部对比度 | HDRNet |
| 16 | 暗光增强 | 逐像素迭代曲线提亮 | Zero-DCE / SCI |
| 17 | 虚拟补光/景深 | 用前景掩膜和位置模拟远近，无掩膜时仅用位置 | Depth Anything V2 Small |
| 18 | 调色/色彩迁移 | 曲线和颜色矩阵预设，不生成学习式 3D LUT | SepLUT |
| 19 | 自动白平衡 | 灰世界估计，叠加色温与色调调整 | DeepWB |
| 20 | 涂抹消除/修复 | 用未涂抹区域填充后迭代平滑，不生成新纹理 | MI-GAN / LaMa |
| 21 | 去噪与锐化 | 双边滤波与锐化 | NAFNet |
| 22 | 图像放大 | 2× 插值和锐化，不恢复真实高频细节 | Real-ESRGAN |
| 23 | 目标检测 | ML Kit 目标定位与粗粒度分类 | YOLOX-Nano / YOLO11n |
| 24 | 画质打分 | 清晰度、曝光、对比度、饱和度和构图规则 | NIMA / MUSIQ / GAIC |
| 25 | 相册检索/相似图 | 64 维 HSV 和分区亮度特征，与四张内置样图计算余弦相似度 | SigLIP / DINOv2 |
| 26 | OCR / 改字 / 条码 | ML Kit 中文文字识别、条码扫描；本地扩散修补文字框并用系统字体重绘 | PP-OCRv4/v5 Mobile |

## 改字说明与限制

改字使用现有的 ML Kit 中文 OCR 行框，不打包或运行旧仓库的 PP-OCR ONNX 权重；文字为空、识别失败时可点画布手动创建小选区。清空替换文字即仅擦除；重新执行总是从原图开始，不会重复修补已修补的结果。选择或参数变化后先失效旧预览，避免保存过期结果；选择「还原编辑」清除修改及预览。模拟器保存重导的替换字肉眼可见，但当前 ML Kit Chinese OCR 未能重识别小字号替换字；识别质量尚未验收。复杂纹理、旋转文字和匹配原字体仍可能出现瑕疵，自动字色只按框外背景亮度选择黑或白。局部修补是像素扩散而非 LaMa/MI-GAN 生成式模型。手动选区为点击处的固定大小框，不支持拖动调整；使用前应检查框没有覆盖其他内容。

## 结果、回退与离线行为

工作台区分「成功」「无结果」和「失败」。例如，`ML Kit 目标检测：无结果` 后出现 `备用启发式显著区域：成功`，只表示找到了一个估算区域，不表示模型识别出了物体。

| 主路径 | 何时回退 | 输出边界 |
|---|---|---|
| ML Kit 人脸检测 | 无结果或失败 | Android `FaceDetector` 定位，关键点和轮廓由几何规则估算，无表情概率 |
| ML Kit 目标检测 | 无结果或失败 | 按颜色与中心位置估算显著区域，可能仍为空，不提供分类置信度 |
| ML Kit 人像分割 | 仅执行失败时，供抠图及景深预览使用 | 根据背景色差与位置估算；所有分数均不超过 0.5 时视为无前景，不触发二次估算 |
| 背景锁 | 不使用估算掩膜 | 横纵位移都受人像掩膜限制，边界效果取决于分割质量 |
| ML Kit 姿态、文字、条码 | 无备用检测器 | 无结果不等于执行失败；文字和条码可独立成功 |

**随包资源**：已在 Debug APK 中核对人脸、人像分割、姿态、目标检测、中文 OCR 和条码六类 ML Kit 资源。对应依赖见 [版本目录](gradle/libs.versions.toml) 和 [应用构建配置](app/build.gradle.kts)。本地像素处理不需要下载研究模型。

**可选权重**：目前没有下载或切换指南中参考权重的功能。指南中的文件名、体积、引擎、张量和示例不是 APK 清单。包内存在资源不代表所有设备断网首启均可用；合并后的清单包含 `INTERNET` 权限，不能据此承诺零网络访问。

**效果限制**：默认处理图长边不超过 960 像素，在 OCR 入口新导入照片时上限为 1280 像素。颜色相近的不同内容可能获得很高的相似度，不能据此自动去重。涂抹必须保留部分参考区域，大面积复杂纹理修补可能出现色块。

## 下一步模型评估（未集成）

| 候选 | 公开来源与大小 | Android 接入前的验证门槛 |
|---|---|---|
| PP-OCRv5 Mobile 检测 + 识别 | [PaddleOCR 模型目录](https://github.com/PaddlePaddle/PaddleOCR/blob/main/docs/version3.x/model_list.md)列出推理模型约 4.7 MB + 16 MB；v4 同类约 4.7 MB + 10.5 MB | 与当前 ML Kit 同图比文字框、中文/英文错误率；核对转换后 ONNX 权重许可、字典与解码，实测 arm64 内存、首启和耗时。官方 v5 与 v4 的精度表基于自建数据集，不能当作本工程或手机的结果。 |
| RapidOCR 的 PP-OCR ONNX/MNN | [模型许可公告](https://github.com/RapidAI/RapidOCR/blob/main/python/MODEL_LICENSES.md)将登记的模型标记为 Apache-2.0；只覆盖其注册表列出的具体文件 | 逐文件记录来源、SHA、归属和通知；验证 Android 算子/ABI、方向文字、模型冷启动以及实际权重可分发性。 |
| LaMa big-lama ONNX | [第三方 Android ONNX 变体](https://huggingface.co/AUXOUT-TEAM/agit-lama-inpainting)声称 CPU 可用，文件约 103 MB、opset 18、Apache-2.0 | 只在局部文字掩膜、复杂纹理与原图边界评估；确认上游权重许可、峰值内存、延迟与画质再决定是否按需下载，不直接随 APK 打包。 |

本版本没有引入新的 ONNX/MNN runtime 或权重；候选许可、质量和大小尚未在本项目 Android 真机核验。[ML Kit 官方文档](https://developers.google.com/ml-kit/vision/text-recognition/v2/android)区分随包模型与动态下载，本工程依赖的是随包中文识别库，但仍须做离线首启检查。

## 验证范围

本次使用 JDK 21 完成 Kotlin 编译、21 项主机测试和 Debug APK 构建，APK 签名校验通过。因 Maven Central 限流，实测命令额外使用了本机初始化脚本，将 Gradle 和 Robolectric 的 Maven Central 请求指向 Google 镜像；该脚本不属于项目，通常直接运行上面的命令即可。

```bash
./gradlew --max-workers=2 -I /tmp/edge-review.init.gradle \
  :app:compileDebugKotlin :app:testDebugUnitTest :app:assembleDebug
```

| 验证层级 | 覆盖内容 |
|---|---|
| [目录与界面](app/src/test/java/com/example/EdgeVisionLaunchTest.kt) | 入口 ID、编号、首页搜索、详情和指南导航 |
| [图像处理](app/src/test/java/com/example/ImageProcessorsSelfTest.kt) | 样图解码、像素处理、双轴背景锁、同尺寸输入所有权、宽笔刷与全图掩膜 |
| [运行状态](app/src/test/java/com/example/VisionRuntimeTest.kt) | 模拟成功、空结果和失败，检查回退来源、空置信度、缓存隔离、取消与过期请求 |

以上是 JVM / Robolectric（API 36）验证，**不是 Android 真机推理验收**。发布前建议在目标设备上完成：

1. 全新安装后断网首启，逐类测试正样本、空白图和无目标图，记录实际执行步骤，不能把备用输出计作模型通过。
2. 连续换图、切换入口和滑动参数，检查最终结果是否对应最后一次操作，观察背景直线、边缘和遮挡区域。
3. 分别记录冷启动、预热后延迟、峰值内存和崩溃情况，重点检查 2× 放大及大面积修补。

## 继续接入哪些模型

以下是候选方向，尚未接入 Android 工作台。每项先用同一批图片对比现有实现，再决定是否值得增加包体和推理成本。

| 顺序 | 候选 | 验收重点 |
|---|---|---|
| 优先 | Magic Touch、MobileNetV3 Small Image Embedder | 点击分割的完整性和边缘；相似图召回率及不同内容的误匹配 |
| 其次 | Selfie Multiclass、ESPCN ×2 | 头发与衣物的分类边界；同分辨率下的细节、伪影和耗时 |
| 按需 | EfficientDet-Lite、Face / Hand Landmarker、Gesture Recognizer | 独立类别、面部网格和手部关键点；手势需正负样本验证 |
| 先做设备预算 | Depth Anything V2 Small、MI-GAN | 深度边缘、修补残影、算子兼容性及峰值内存 |

新增模型时同步更新[入口目录](app/src/main/java/com/example/data/EdgeModelCatalog.kt)及[后半部分](app/src/main/java/com/example/data/EdgeModelCatalogPart2.kt)、[工作台调度](app/src/main/java/com/example/ui/viewmodel/MainViewModel.kt)和测试。记录实际运行时、预处理、权重版本和校验值。若采用按需下载，要明确首次联网要求、缓存和不可用时的行为。

**许可**：仓库目前未声明统一的开源许可证。公开可读不等于可任意分发。接入前分别核对代码、SDK、样图和具体权重的许可，尤其是商用、修改及随 APK 再分发的限制；不要把上游代码的许可证直接套用于模型权重。
