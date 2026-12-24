package com.example.core.ui

import android.graphics.Bitmap
import android.graphics.PointF
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.example.data.CanvasInteractionMode
import com.example.data.WorkbenchOutput
import com.example.data.TextEditRegion
import com.example.ui.theme.CanvasMatteDark
import com.example.ui.theme.OverlayAmber
import com.example.ui.theme.OverlayCyan
import com.example.ui.theme.OverlayEmerald
import com.example.ui.theme.OverlayRose
import com.example.ui.theme.OverlayViolet
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Reusable interactive image editing canvas supporting:
 * - Pinch zoom & pan
 * - Before / After split-slider comparison
 * - Normalized vector overlays (faces, contours, 33-pt pose skeleton, objects, OCR, QR)
 * - Optional rule-of-thirds composition grid
 * - Freehand brush masking for MI-GAN/LaMa inpainting
 * - Point prompt tapping for SAM 2.1 interactive segmentation
 */
@Composable
fun ImageLabCanvas(
    originalBitmap: Bitmap?,
    output: WorkbenchOutput,
    interactionMode: CanvasInteractionMode,
    brushStrokes: List<List<PointF>>,
    brushRadiusNorm: Float,
    showOverlays: Boolean,
    showCompositionGrid: Boolean,
    compareEnabled: Boolean,
    isProcessing: Boolean,
    onToggleOverlay: () -> Unit,
    onToggleCompare: () -> Unit,
    onBrushStrokeStart: (PointF) -> Unit,
    onBrushStrokePoint: (PointF) -> Unit,
    onTapPoint: (PointF) -> Unit,
    textEditRegions: List<TextEditRegion> = emptyList(),
    selectedTextIndex: Int? = null,
    modifier: Modifier = Modifier,
) {
    var scale by remember(originalBitmap) { mutableFloatStateOf(1f) }
    var panOffset by remember(originalBitmap) { mutableStateOf(Offset.Zero) }
    var splitFraction by remember(originalBitmap) { mutableFloatStateOf(0.5f) }

    val hasProcessed = output.processedBitmap != null
    val effectiveCompare = compareEnabled && hasProcessed && (interactionMode == CanvasInteractionMode.VIEW_AND_COMPARE || textEditRegions.isNotEmpty())

    val origImg = remember(originalBitmap) { originalBitmap?.asImageBitmap() }
    val procImg = remember(output.processedBitmap) { output.processedBitmap?.asImageBitmap() }
    val maskImg = remember(output.overlayMaskBitmap) { output.overlayMaskBitmap?.asImageBitmap() }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(18.dp))
            .background(CanvasMatteDark)
            .clipToBounds(),
    ) {
        if (origImg == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    text = "点击下方「导入照片」或选择示例图开始",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color(0xFF94A3B8),
                )
            }
            return@Box
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(interactionMode, textEditRegions.isNotEmpty()) {
                    if (interactionMode == CanvasInteractionMode.VIEW_AND_COMPARE || textEditRegions.isNotEmpty()) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val newScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = newScale
                            panOffset = if (newScale <= 1.01f) {
                                Offset.Zero
                            } else {
                                Offset(
                                    (panOffset.x + pan.x).coerceIn(-size.width * 0.6f, size.width * 0.6f),
                                    (panOffset.y + pan.y).coerceIn(-size.height * 0.6f, size.height * 0.6f),
                                )
                            }
                        }
                    }
                },
        ) {
            val density = LocalDensity.current
            val cw = with(density) { maxWidth.toPx() }
            val ch = with(density) { maxHeight.toPx() }
            val imgRatio = origImg.width.toFloat() / origImg.height.toFloat()
            val containerRatio = cw / ch.coerceAtLeast(1f)
            val drawW: Float
            val drawH: Float
            if (imgRatio > containerRatio) {
                drawW = cw
                drawH = cw / imgRatio
            } else {
                drawH = ch
                drawW = ch * imgRatio
            }
            val left = (cw - drawW) / 2f
            val top = (ch - drawH) / 2f

            val gestureMod = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    scaleX = scale
                    scaleY = scale
                    translationX = panOffset.x
                    translationY = panOffset.y
                }
                .pointerInput(interactionMode, left, top, drawW, drawH) {
                    when (interactionMode) {
                        CanvasInteractionMode.BRUSH_MASK -> {
                            detectDragGestures(
                                onDragStart = { pos ->
                                    val nx = ((pos.x - left) / drawW).coerceIn(0f, 1f)
                                    val ny = ((pos.y - top) / drawH).coerceIn(0f, 1f)
                                    onBrushStrokeStart(PointF(nx, ny))
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    val nx = ((change.position.x - left) / drawW).coerceIn(0f, 1f)
                                    val ny = ((change.position.y - top) / drawH).coerceIn(0f, 1f)
                                    onBrushStrokePoint(PointF(nx, ny))
                                },
                            )
                        }
                        CanvasInteractionMode.TAP_POINT -> {
                            detectTapGestures { pos ->
                                val nx = ((pos.x - left) / drawW).coerceIn(0f, 1f)
                                val ny = ((pos.y - top) / drawH).coerceIn(0f, 1f)
                                onTapPoint(PointF(nx, ny))
                            }
                        }
                        CanvasInteractionMode.VIEW_AND_COMPARE -> Unit
                    }
                }

            Canvas(modifier = gestureMod) {
                val dstOffset = IntOffset(left.roundToInt(), top.roundToInt())
                val dstSize = IntSize(drawW.roundToInt(), drawH.roundToInt())

                // Subtle checkerboard underneath for transparent cutouts
                drawCheckerboard(left, top, drawW, drawH)

                if (effectiveCompare && procImg != null) {
                    val splitX = left + drawW * splitFraction
                    // Left side: original
                    clipRect(left = left, top = top, right = splitX, bottom = top + drawH) {
                        drawImage(origImg, dstOffset = dstOffset, dstSize = dstSize)
                    }
                    // Right side: processed
                    clipRect(left = splitX, top = top, right = left + drawW, bottom = top + drawH) {
                        drawImage(procImg, dstOffset = dstOffset, dstSize = dstSize)
                    }
                    // Divider line & handle circle
                    drawLine(
                        color = Color.White,
                        start = Offset(splitX, top),
                        end = Offset(splitX, top + drawH),
                        strokeWidth = 3f,
                    )
                    drawCircle(
                        color = Color.White,
                        radius = 16.dp.toPx(),
                        center = Offset(splitX, top + drawH * 0.5f),
                    )
                    drawCircle(
                        color = CanvasMatteDark,
                        radius = 12.dp.toPx(),
                        center = Offset(splitX, top + drawH * 0.5f),
                        style = Stroke(width = 2.dp.toPx()),
                    )
                } else {
                    val displayBitmap = procImg ?: origImg
                    drawImage(displayBitmap, dstOffset = dstOffset, dstSize = dstSize)
                }

                // Optional semi-transparent segmentation / depth mask overlay
                if (showOverlays && maskImg != null && !effectiveCompare && procImg == null) {
                    drawImage(maskImg, dstOffset = dstOffset, dstSize = dstSize, alpha = 0.58f)
                }

                // Rule-of-thirds composition grid for aesthetic scoring
                if (showCompositionGrid) {
                    val gridColor = Color.White.copy(alpha = 0.42f)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(12f, 10f), 0f)
                    for (i in 1..2) {
                        val gx = left + drawW * i / 3f
                        val gy = top + drawH * i / 3f
                        drawLine(gridColor, Offset(gx, top), Offset(gx, top + drawH), 1.5f, pathEffect = dash)
                        drawLine(gridColor, Offset(left, gy), Offset(left + drawW, gy), 1.5f, pathEffect = dash)
                    }
                }

                // Vector overlays mapped to exact image rect
                if (showOverlays) {
                    drawVisionOverlays(output, left, top, drawW, drawH, textEditRegions, selectedTextIndex)
                }

                // Tap prompt marker (SAM 2.1)
                output.tapPointNormalized?.let { pt ->
                    val cx = left + pt.x * drawW
                    val cy = top + pt.y * drawH
                    drawCircle(Color.White, radius = 14.dp.toPx(), center = Offset(cx, cy), style = Stroke(3.dp.toPx()))
                    drawCircle(OverlayCyan, radius = 6.dp.toPx(), center = Offset(cx, cy))
                }

                // Brush mask strokes (MI-GAN / LaMa-Dilated)
                if (brushStrokes.isNotEmpty()) {
                    val strokePx = (brushRadiusNorm * min(drawW, drawH) * 2f).coerceAtLeast(10f)
                    val brushPaintColor = Color(0x99FB7185)
                    brushStrokes.forEach { stroke ->
                        if (stroke.size == 1) {
                            val pt = stroke.first()
                            drawCircle(
                                color = brushPaintColor,
                                radius = strokePx / 2f,
                                center = Offset(left + pt.x * drawW, top + pt.y * drawH),
                            )
                        } else if (stroke.size > 1) {
                            val path = Path().apply {
                                moveTo(left + stroke.first().x * drawW, top + stroke.first().y * drawH)
                                stroke.drop(1).forEach { lineTo(left + it.x * drawW, top + it.y * drawH) }
                            }
                            drawPath(
                                path = path,
                                color = brushPaintColor,
                                style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round),
                            )
                        }
                    }
                }
            }

            // Keep text boxes tappable outside the narrow split handle.
            if (effectiveCompare) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((left + drawW * splitFraction - with(density) { 20.dp.toPx() }).roundToInt(), 0) }
                        .width(40.dp)
                        .fillMaxHeight()
                        .pointerInput(drawW) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                splitFraction = (splitFraction + drag.x / drawW).coerceIn(0.05f, 0.95f)
                            }
                        },
                )
                // Labels for 原图 / 处理后
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(start = 12.dp, bottom = 54.dp),
                ) {
                    Text(
                        text = "原图",
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
                Surface(
                    color = Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(end = 12.dp, bottom = 54.dp),
                ) {
                    Text(
                        text = "处理后",
                        style = MaterialTheme.typography.labelSmall,
                        color = OverlayCyan,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                    )
                }
            }

            // Interaction hint chip at top-left
            val hintText = when {
                interactionMode == CanvasInteractionMode.BRUSH_MASK -> "手指涂抹需要消除的区域"
                interactionMode == CanvasInteractionMode.TAP_POINT && textEditRegions.isNotEmpty() -> "点选文字框，点空白处可添加手动选区"
                interactionMode == CanvasInteractionMode.TAP_POINT -> "点击画面选择区域"
                scale > 1.05f -> "${String.format("%.1f", scale)}× 缩放中"
                else -> null
            }
            if (hintText != null) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                ) {
                    Text(
                        text = hintText,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            // Top-right floating latency chip
            if (output.latencyMs > 0L) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp),
                ) {
                    Text(
                        text = "${output.latencyMs} ms",
                        style = MaterialTheme.typography.labelSmall,
                        color = OverlayEmerald,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            // Bottom floating toolbar (48.dp touch targets!)
            Surface(
                color = Color.Black.copy(alpha = 0.68f),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 10.dp),
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 6.dp),
                ) {
                    IconButton(
                        onClick = onToggleOverlay,
                        modifier = Modifier.testTag("canvas_overlay_toggle"),
                    ) {
                        Icon(
                            imageVector = AppIcons.Layers,
                            contentDescription = "切换叠加层",
                            tint = if (showOverlays) OverlayCyan else Color.White.copy(alpha = 0.55f),
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    if (hasProcessed && (interactionMode == CanvasInteractionMode.VIEW_AND_COMPARE || textEditRegions.isNotEmpty())) {
                        IconButton(
                            onClick = onToggleCompare,
                            modifier = Modifier.testTag("canvas_compare_toggle"),
                        ) {
                            Icon(
                                imageVector = AppIcons.Compare,
                                contentDescription = "原图对比",
                                tint = if (compareEnabled) OverlayAmber else Color.White.copy(alpha = 0.65f),
                                modifier = Modifier.size(20.dp),
                            )
                        }
                    }
                    IconButton(
                        onClick = {
                            scale = 1f
                            panOffset = Offset.Zero
                            splitFraction = 0.5f
                        },
                        modifier = Modifier.testTag("canvas_reset_view"),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Refresh,
                            contentDescription = "重置视图",
                            tint = Color.White,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
            }
        }

        // Loading scrim while ML Kit / pixel kernel runs
        if (isProcessing) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.35f)),
                contentAlignment = Alignment.Center,
            ) {
                Surface(
                    color = Color(0xEE0F172A),
                    shape = CircleShape,
                ) {
                    CircularProgressIndicator(
                        color = OverlayCyan,
                        strokeWidth = 3.dp,
                        modifier = Modifier
                            .padding(14.dp)
                            .size(26.dp),
                    )
                }
            }
        }
    }
}

private fun DrawScope.drawCheckerboard(left: Float, top: Float, width: Float, height: Float) {
    val tile = 14.dp.toPx()
    val dark = Color(0xFF1E2430)
    val light = Color(0xFF283040)
    drawRect(color = dark, topLeft = Offset(left, top), size = Size(width, height))
    val cols = (width / tile).toInt() + 1
    val rows = (height / tile).toInt() + 1
    for (r in 0 until rows) {
        for (c in 0 until cols) {
            if ((r + c) % 2 == 0) {
                val tx = left + c * tile
                val ty = top + r * tile
                val tw = (left + width - tx).coerceAtMost(tile)
                val th = (top + height - ty).coerceAtMost(tile)
                if (tw > 0f && th > 0f) {
                    drawRect(light, topLeft = Offset(tx, ty), size = Size(tw, th))
                }
            }
        }
    }
}

private fun DrawScope.drawVisionOverlays(
    output: WorkbenchOutput,
    left: Float,
    top: Float,
    drawW: Float,
    drawH: Float,
    textEditRegions: List<TextEditRegion>,
    selectedTextIndex: Int?,
) {
    // Faces (bounding box + landmarks + contours)
    output.faces.forEach { face ->
        val rLeft = left + face.box.left * drawW
        val rTop = top + face.box.top * drawH
        val rW = face.box.width() * drawW
        val rH = face.box.height() * drawH
        drawRect(
            color = OverlayCyan,
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
            style = Stroke(width = 2.2.dp.toPx()),
        )
        // Landmarks
        face.landmarks.forEach { (_, pt) ->
            drawCircle(
                color = OverlayAmber,
                radius = 4.dp.toPx(),
                center = Offset(left + pt.x * drawW, top + pt.y * drawH),
            )
        }
        // Contours
        face.contours.forEach { (name, pts) ->
            if (pts.size < 2) return@forEach
            val color = when {
                name.contains("LIP") -> OverlayRose
                name.contains("EYE") -> OverlayViolet
                name.contains("BROW") -> OverlayAmber
                else -> OverlayCyan
            }
            val path = Path().apply {
                moveTo(left + pts.first().x * drawW, top + pts.first().y * drawH)
                pts.drop(1).forEach { lineTo(left + it.x * drawW, top + it.y * drawH) }
            }
            drawPath(path, color = color.copy(alpha = 0.85f), style = Stroke(width = 1.6.dp.toPx()))
        }
    }

    // Pose 33-point skeleton
    output.poses.forEach { pose ->
        val byType = pose.points.associateBy { it.type }
        pose.bones.forEach { (a, b) ->
            val pa = byType[a]
            val pb = byType[b]
            if (pa != null && pb != null && pa.likelihood > 0.35f && pb.likelihood > 0.35f) {
                drawLine(
                    color = OverlayEmerald,
                    start = Offset(left + pa.x * drawW, top + pa.y * drawH),
                    end = Offset(left + pb.x * drawW, top + pb.y * drawH),
                    strokeWidth = 2.6.dp.toPx(),
                    cap = StrokeCap.Round,
                )
            }
        }
        pose.points.filter { it.likelihood > 0.35f }.forEach { pt ->
            drawCircle(
                color = Color.White,
                radius = 4.2.dp.toPx(),
                center = Offset(left + pt.x * drawW, top + pt.y * drawH),
            )
            drawCircle(
                color = OverlayCyan,
                radius = 2.4.dp.toPx(),
                center = Offset(left + pt.x * drawW, top + pt.y * drawH),
            )
        }
    }

    // Objects
    output.objects.forEach { obj ->
        val rLeft = left + obj.box.left * drawW
        val rTop = top + obj.box.top * drawH
        val rW = obj.box.width() * drawW
        val rH = obj.box.height() * drawH
        drawRect(
            color = OverlayAmber,
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
            style = Stroke(width = 2.4.dp.toPx()),
        )
    }

    // OCR lines
    output.textLines.forEach { line ->
        val rLeft = left + line.box.left * drawW
        val rTop = top + line.box.top * drawH
        val rW = line.box.width() * drawW
        val rH = line.box.height() * drawH
        drawRect(
            color = OverlayEmerald.copy(alpha = 0.2f),
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
        )
        drawRect(
            color = OverlayEmerald,
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
            style = Stroke(width = 1.6.dp.toPx()),
        )
    }

    textEditRegions.forEachIndexed { index, region ->
        if (index == selectedTextIndex || region.recognizedText.isEmpty()) {
            val box = region.box
            drawRect(
                color = if (index == selectedTextIndex) OverlayAmber else OverlayEmerald,
                topLeft = Offset(left + box.left * drawW, top + box.top * drawH),
                size = Size(box.width() * drawW, box.height() * drawH),
                style = Stroke(width = 2.8.dp.toPx()),
            )
        }
    }

    // Barcodes / QR
    output.barcodes.forEach { code ->
        val rLeft = left + code.box.left * drawW
        val rTop = top + code.box.top * drawH
        val rW = code.box.width() * drawW
        val rH = code.box.height() * drawH
        drawRect(
            color = OverlayRose.copy(alpha = 0.16f),
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
        )
        drawRect(
            color = OverlayRose,
            topLeft = Offset(rLeft, rTop),
            size = Size(rW, rH),
            style = Stroke(width = 2.4.dp.toPx()),
        )
    }
}
