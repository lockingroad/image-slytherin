package com.example.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.PointF
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.core.ui.AppIcons
import com.example.core.ui.ImageLabCanvas
import com.example.data.CanvasInteractionMode
import com.example.data.EdgeModel
import com.example.data.QualityReport
import com.example.data.SampleAsset
import com.example.data.TextAlignment
import com.example.data.TextInk
import com.example.data.SimilarityMatch
import com.example.ui.theme.MonoFontFamily
import com.example.ui.viewmodel.MainUiState
import kotlin.math.roundToInt

@Composable
fun WorkbenchTab(
    model: EdgeModel,
    uiState: MainUiState,
    onImportPhotoClick: () -> Unit,
    onSelectSample: (SampleAsset) -> Unit,
    onSliderChange: (String, Float) -> Unit,
    onSelectPreset: (String) -> Unit,
    onToggleBackgroundLock: (Boolean) -> Unit,
    onToggleOverlay: () -> Unit,
    onToggleCompare: () -> Unit,
    onBrushStrokeStart: (PointF) -> Unit,
    onBrushStrokePoint: (PointF) -> Unit,
    onClearBrush: () -> Unit,
    onTapPoint: (PointF) -> Unit,
    onManualRun: () -> Unit,
    onSelectTextRegion: (Int) -> Unit,
    onChangeReplacementText: (String) -> Unit,
    onChangeTextAlignment: (TextAlignment) -> Unit,
    onChangeTextInk: (TextInk) -> Unit,
    onChangeTextScale: (Float) -> Unit,
    onApplyTextEdits: () -> Unit,
    onResetTextEdits: () -> Unit,
    onSaveResult: () -> Unit,
    onShareResult: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val output = uiState.output

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
    ) {
        // Reusable Interactive Image Canvas
        ImageLabCanvas(
            originalBitmap = uiState.originalBitmap,
            output = output,
            interactionMode = model.interactionMode,
            brushStrokes = uiState.brushStrokes,
            brushRadiusNorm = uiState.sliderValues["brush"] ?: 0.055f,
            showOverlays = uiState.showOverlays,
            showCompositionGrid = model.id == "aesthetic_quality",
            compareEnabled = uiState.compareEnabled,
            isProcessing = uiState.isProcessing,
            onToggleOverlay = onToggleOverlay,
            onToggleCompare = onToggleCompare,
            onBrushStrokeStart = onBrushStrokeStart,
            onBrushStrokePoint = onBrushStrokePoint,
            onTapPoint = onTapPoint,
            textEditRegions = if (model.id == "paddleocr_mlkit") uiState.textEdits else emptyList(),
            selectedTextIndex = uiState.selectedTextIndex,
            modifier = Modifier
                .fillMaxWidth()
                .height(340.dp)
                .testTag("workbench_canvas"),
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = when {
                    uiState.errorMessage != null -> uiState.errorMessage
                    uiState.isProcessing -> "处理中…"
                    else -> output.statusSummary.ifEmpty { "就绪" }
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (uiState.errorMessage != null) MaterialTheme.colorScheme.error
                else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!uiState.isProcessing && uiState.errorMessage == null) {
                output.visionSteps.forEach { step ->
                    Text(step.description, style = MaterialTheme.typography.labelMedium)
                }
                if (output.visionSteps.isEmpty() && output.statusSummary.isNotEmpty()) {
                    Text("本地算法", style = MaterialTheme.typography.labelMedium)
                }
            }
        }

        // Reusable photo source strip (Photo Picker + 4 bundled sample photos)
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
        ) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .height(54.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(onClick = onImportPhotoClick)
                    .testTag("import_photo_button"),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.padding(horizontal = 12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = stringResource(R.string.action_import_photo),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        text = stringResource(R.string.action_import_photo),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }
            SampleAsset.entries.forEach { sample ->
                val selected = !uiState.isCustomPhoto && uiState.currentSample == sample
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier
                        .height(54.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (selected) MaterialTheme.colorScheme.surfaceVariant
                            else MaterialTheme.colorScheme.surface
                        )
                        .border(
                            width = if (selected) 2.dp else 1.dp,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.outlineVariant,
                            shape = RoundedCornerShape(12.dp),
                        )
                        .clickable { onSelectSample(sample) }
                        .padding(horizontal = 6.dp)
                        .testTag("sample_${sample.id}"),
                ) {
                    Image(
                        painter = painterResource(id = sample.drawableRes),
                        contentDescription = stringResource(sample.labelRes),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(RoundedCornerShape(8.dp)),
                    )
                    Text(
                        text = stringResource(sample.labelRes),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(end = 6.dp),
                    )
                }
            }
        }

        // Dynamic Model Controls Card (Presets, Sliders, Background Lock, Brush Inpaint buttons)
        val hasControls = model.presets.isNotEmpty() || model.sliders.isNotEmpty() ||
            model.supportsBackgroundLock || model.interactionMode == CanvasInteractionMode.BRUSH_MASK
        if (hasControls) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    if (model.presets.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                        ) {
                            model.presets.forEach { preset ->
                                val selected = uiState.activePreset == preset.key
                                FilterChip(
                                    selected = selected,
                                    onClick = { onSelectPreset(preset.key) },
                                    label = {
                                        Text(
                                            text = preset.label,
                                            style = MaterialTheme.typography.labelLarge,
                                        )
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary,
                                        selectedLabelColor = MaterialTheme.colorScheme.onPrimary,
                                    ),
                                    modifier = Modifier.testTag("preset_${preset.key}"),
                                )
                            }
                        }
                    }

                    if (model.supportsBackgroundLock) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "人像掩膜锁背景",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = "按掩膜限制横向和纵向形变，边界取决于掩膜质量",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Switch(
                                checked = uiState.backgroundLockEnabled,
                                onCheckedChange = onToggleBackgroundLock,
                                modifier = Modifier.testTag("bg_lock_switch"),
                            )
                        }
                    }

                    model.sliders.forEach { spec ->
                        val value = uiState.sliderValues[spec.key] ?: spec.defaultValue
                        val displayVal = when {
                            spec.unit == "°" -> "${value.roundToInt()}°"
                            spec.max > 5f -> value.roundToInt().toString()
                            else -> String.format("%.2f", value)
                        }
                        Column {
                            Row(
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Text(
                                    text = spec.label,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = displayVal,
                                    fontFamily = MonoFontFamily,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                            Slider(
                                value = value,
                                onValueChange = { onSliderChange(spec.key, it) },
                                valueRange = spec.min..spec.max,
                                modifier = Modifier.testTag("slider_${spec.key}"),
                            )
                        }
                    }

                    if (model.interactionMode == CanvasInteractionMode.BRUSH_MASK) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            OutlinedButton(
                                onClick = onClearBrush,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("clear_brush_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Delete,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.action_clear_mask))
                            }
                            Button(
                                onClick = onManualRun,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("execute_inpaint_button"),
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Edit,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("执行消除")
                            }
                        }
                    }
                }
            }
        }

        // Structured face aligned ROI crops (InsightFace)
        val crops = output.faces.mapNotNull { it.cropBitmap }
        if (crops.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    Text(
                        text = "人脸区域裁剪预览（未对齐）",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        crops.forEachIndexed { idx, cropBmp ->
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Image(
                                    bitmap = cropBmp.asImageBitmap(),
                                    contentDescription = "人脸裁剪 ROI #${idx + 1}",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(84.dp)
                                        .clip(RoundedCornerShape(12.dp)),
                                )
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    text = "Face #${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
        }

        // Generic structured info list (faces / objects / resolution)
        if (output.infoItems.isNotEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(14.dp),
                ) {
                    output.infoItems.forEach { (k, v) ->
                        Row(
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(
                                text = k,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                            Text(
                                text = v,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(start = 12.dp),
                            )
                        }
                    }
                }
            }
        }

        // Aesthetic / Quality Report Card
        output.qualityReport?.let { report ->
            QualityReportCard(report = report)
        }

        // Similarity ranking cards (SigLIP / DINOv2)
        if (output.similarityMatches.isNotEmpty()) {
            SimilarityMatchesCard(matches = output.similarityMatches)
        }

        // OCR & Barcode results
        if (output.barcodes.isNotEmpty() || output.textLines.isNotEmpty()) {
            OcrAndBarcodeCard(
                context = context,
                textLines = output.textLines.map { it.text },
                barcodes = output.barcodes.map { it.formatLabel to it.rawValue },
            )
        }

        if (model.id == "paddleocr_mlkit" && uiState.originalBitmap != null) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().testTag("text_editor_card"),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(14.dp)) {
                    Text("图片改字", style = MaterialTheme.typography.titleSmall)
                    Text(
                        "点击画面上的文字框，或点空白处添加手动选区；修改后点执行改字。清空输入可只擦除文字。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    if (uiState.textEdits.isEmpty()) {
                        Text("未识别到文字时，可在画布上点选要修改的位置。", style = MaterialTheme.typography.bodySmall)
                    } else {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            uiState.textEdits.forEachIndexed { index, region ->
                                FilterChip(
                                    selected = uiState.selectedTextIndex == index,
                                    onClick = { onSelectTextRegion(index) },
                                    label = { Text(region.recognizedText.ifBlank { "手动区域 ${index + 1}" }.take(18)) },
                                    modifier = Modifier.testTag("text_region_$index"),
                                )
                            }
                        }
                    }
                    val selected = uiState.selectedTextIndex?.let(uiState.textEdits::getOrNull)
                    if (selected != null) {
                        OutlinedTextField(
                            value = selected.replacementText,
                            onValueChange = onChangeReplacementText,
                            label = { Text("替换文字（留空仅擦除）") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth().testTag("replacement_text_input"),
                        )
                    }
                    if (selected != null) {
                        Text("对齐", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextAlignment.entries.forEach { alignment ->
                                FilterChip(
                                    selected = selected.alignment == alignment,
                                    onClick = { onChangeTextAlignment(alignment) },
                                    label = { Text(when (alignment) {
                                        TextAlignment.LEFT -> "左"
                                        TextAlignment.CENTER -> "中"
                                        TextAlignment.RIGHT -> "右"
                                    }) },
                                )
                            }
                        }
                        Text("文字颜色", style = MaterialTheme.typography.labelMedium)
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TextInk.entries.forEach { ink ->
                                FilterChip(
                                    selected = selected.ink == ink,
                                    onClick = { onChangeTextInk(ink) },
                                    label = { Text(when (ink) {
                                        TextInk.AUTO -> "自动"
                                        TextInk.BLACK -> "黑"
                                        TextInk.WHITE -> "白"
                                    }) },
                                )
                            }
                        }
                        Text("字号 ${(selected.fontScale * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
                        Slider(value = selected.fontScale, onValueChange = onChangeTextScale, valueRange = 0.5f..1.5f)
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onResetTextEdits, modifier = Modifier.weight(1f)) {
                            Text("还原编辑")
                        }
                        Button(
                            onClick = onApplyTextEdits,
                            enabled = !uiState.isProcessing && uiState.textEdits.any { it.modified },
                            modifier = Modifier.weight(1f).testTag("apply_text_edits"),
                        ) {
                            Text("执行改字")
                        }
                    }
                    Text(
                        "本地扩散修补 + 系统字体重绘；复杂纹理、透视或原字体不能保证还原。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }

        // Reusable Save / Share Bottom Action Bar
        Row(
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 2.dp, bottom = 18.dp),
        ) {
            OutlinedButton(
                onClick = onSaveResult,
                enabled = !uiState.isProcessing && (model.id != "paddleocr_mlkit" ||
                    uiState.textEdits.none { it.modified } || output.processedBitmap != null),
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("save_photo_button"),
            ) {
                Icon(
                    imageVector = AppIcons.Download,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_save_photo))
            }
            Button(
                onClick = onShareResult,
                modifier = Modifier
                    .weight(1f)
                    .height(48.dp)
                    .testTag("share_photo_button"),
            ) {
                Icon(
                    imageVector = Icons.Filled.Share,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_share_photo))
            }
        }
    }
}

@Composable
private fun QualityReportCard(report: QualityReport) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column {
                    Text("美学 / 画质综合评价", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = report.verdict,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Text(
                    text = "${report.overallScore}",
                    style = MaterialTheme.typography.headlineLarge,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            ScoreBarRow("清晰度 (Laplacian)", report.sharpnessScore)
            ScoreBarRow("曝光均衡 (均值 ${report.brightnessMean})", report.exposureScore)
            ScoreBarRow("动态对比 (DR ${report.dynamicRange})", report.contrastScore)
            ScoreBarRow("色彩饱和协调", report.saturationScore)
            ScoreBarRow("三分线构图权重", report.compositionScore)
        }
    }
}

@Composable
private fun ScoreBarRow(label: String, score: Int) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(
                "$score / 100",
                fontFamily = MonoFontFamily,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
        LinearProgressIndicator(
            progress = { score / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp)),
        )
    }
}

@Composable
private fun SimilarityMatchesCard(matches: List<SimilarityMatch>) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            Text("图库余弦相似度检索结果", style = MaterialTheme.typography.titleSmall)
            matches.forEach { match ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Image(
                        painter = painterResource(match.sample.drawableRes),
                        contentDescription = stringResource(match.sample.labelRes),
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(RoundedCornerShape(10.dp)),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(match.sample.labelRes),
                            style = MaterialTheme.typography.labelLarge,
                        )
                        Text(
                            text = match.note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Text(
                        text = "${(match.similarity * 100).roundToInt()}%",
                        fontFamily = MonoFontFamily,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }
}

@Composable
private fun OcrAndBarcodeCard(
    context: Context,
    textLines: List<String>,
    barcodes: List<Pair<String, String>>,
) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.padding(14.dp),
        ) {
            if (barcodes.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = AppIcons.QrCode,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp),
                    )
                    Text("识别到的条码 / 二维码", style = MaterialTheme.typography.titleSmall)
                }
                barcodes.forEach { (fmt, raw) ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(fmt, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                Text(raw, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            IconButton(
                                onClick = {
                                    val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cb.setPrimaryClip(ClipData.newPlainText(fmt, raw))
                                    Toast.makeText(context, "已复制条码内容", Toast.LENGTH_SHORT).show()
                                },
                            ) {
                                Icon(AppIcons.Copy, contentDescription = "复制条码", modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }

            if (textLines.isNotEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("识别到的文字行 (${textLines.size})", style = MaterialTheme.typography.titleSmall)
                    IconButton(
                        onClick = {
                            val full = textLines.joinToString("\n")
                            val cb = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cb.setPrimaryClip(ClipData.newPlainText("OCR", full))
                            Toast.makeText(context, "已复制全部文字", Toast.LENGTH_SHORT).show()
                        },
                    ) {
                        Icon(AppIcons.Copy, contentDescription = "复制全部文字", modifier = Modifier.size(18.dp))
                    }
                }
                Text(
                    text = textLines.joinToString("\n"),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface,
                )
            }
        }
    }
}
