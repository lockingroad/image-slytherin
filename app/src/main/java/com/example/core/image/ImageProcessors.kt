package com.example.core.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PointF
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.Shader
import com.example.data.DetectedFaceBox
import com.example.data.QualityReport
import com.example.data.SampleAsset
import com.example.data.SimilarityMatch
import java.util.ArrayDeque
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Pure Kotlin on-device pixel-processing algorithms matching the mathematical
 * behavior of classic mobile computational photography & editing models.
 * Used directly by DSP models and combined with ML Kit masks for hybrid tools.
 */
object ImageProcessors {

    // Zero-DCE / SCI iterative curve enhancement: LE(x) = x + alpha * x * (1 - x)
    fun applyZeroDceEnhance(src: Bitmap, strength: Float, iterations: Int): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val alpha = strength.coerceIn(0f, 1.0f)
        val steps = iterations.coerceIn(1, 8)
        for (i in pixels.indices) {
            val c = pixels[i]
            var r = ((c shr 16) and 0xFF) / 255f
            var g = ((c shr 8) and 0xFF) / 255f
            var b = (c and 0xFF) / 255f
            val luma = 0.299f * r + 0.587f * g + 0.114f * b
            val adaptiveAlpha = alpha * (1.15f - luma * 0.55f).coerceIn(0.35f, 1.15f)
            repeat(steps) {
                r += adaptiveAlpha * r * (1f - r)
                g += adaptiveAlpha * g * (1f - g)
                b += adaptiveAlpha * b * (1f - b)
            }
            val ri = (r * 255f).roundToInt().coerceIn(0, 255)
            val gi = (g * 255f).roundToInt().coerceIn(0, 255)
            val bi = (b * 255f).roundToInt().coerceIn(0, 255)
            pixels[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    // HDRNet-inspired local bilateral luminance tone mapping
    fun applyHdrNetToneMap(src: Bitmap, shadowLift: Float, highlightRecovery: Float, localContrast: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val smallW = max(8, w / 8)
        val smallH = max(8, h / 8)
        val baseLumaSmall = FloatArray(smallW * smallH)
        for (sy in 0 until smallH) {
            val y = min(h - 1, sy * h / smallH)
            for (sx in 0 until smallW) {
                val x = min(w - 1, sx * w / smallW)
                val c = pixels[y * w + x]
                baseLumaSmall[sy * smallW + sx] =
                    (0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)) / 255f
            }
        }
        // Simple 2-pass box blur to approximate low-res bilateral grid base layer
        val blurred = boxBlurFloat(baseLumaSmall, smallW, smallH, 2)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val sy = min(smallH - 1, y * smallH / h)
            for (x in 0 until w) {
                val sx = min(smallW - 1, x * smallW / w)
                val base = blurred[sy * smallW + sx].coerceAtLeast(0.02f)
                val c = pixels[y * w + x]
                val r = ((c shr 16) and 0xFF) / 255f
                val g = ((c shr 8) and 0xFF) / 255f
                val b = (c and 0xFF) / 255f
                val luma = (0.299f * r + 0.587f * g + 0.114f * b).coerceAtLeast(0.005f)
                val liftedBase = base + shadowLift * (1f - base).pow(2.2f) * base * 2.2f
                val compressedBase = liftedBase - highlightRecovery * base.pow(2.4f) * (1f - base * 0.4f) * 0.45f
                val detailRatio = (luma / base).pow(1f + localContrast * 0.65f)
                val targetLuma = (compressedBase * detailRatio).coerceIn(0f, 1.0f)
                val gain = (targetLuma / luma).coerceIn(0.3f, 2.8f)
                val ri = (r * gain * 255f).roundToInt().coerceIn(0, 255)
                val gi = (g * gain * 255f).roundToInt().coerceIn(0, 255)
                val bi = (b * gain * 255f).roundToInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // SepLUT-inspired 1D curve + 3x3 color matrix preset renderer
    fun applyLutPreset(src: Bitmap, preset: String, intensity: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val mix = intensity.coerceIn(0f, 1f)
        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r0 = ((c shr 16) and 0xFF) / 255f
            val g0 = ((c shr 8) and 0xFF) / 255f
            val b0 = (c and 0xFF) / 255f
            val (rt, gt, bt) = when (preset) {
                "film_warm" -> Triple(
                    sCurve(r0 * 1.08f + 0.03f),
                    sCurve(g0 * 1.01f + 0.01f),
                    sCurve(b0 * 0.88f + 0.02f)
                )
                "teal_orange" -> {
                    val lum = 0.299f * r0 + 0.587f * g0 + 0.114f * b0
                    val warm = lum.coerceIn(0f, 1f)
                    val cool = 1f - warm
                    Triple(
                        (r0 + warm * 0.14f - cool * 0.08f).coerceIn(0f, 1f),
                        (g0 + cool * 0.04f - warm * 0.02f).coerceIn(0f, 1f),
                        (b0 + cool * 0.16f - warm * 0.10f).coerceIn(0f, 1f)
                    )
                }
                "japanese_cool" -> Triple(
                    (r0 * 0.92f + 0.05f).coerceIn(0f, 1f),
                    (g0 * 1.02f + 0.04f).coerceIn(0f, 1f),
                    (b0 * 1.08f + 0.06f).coerceIn(0f, 1f)
                )
                "cyber_neon" -> Triple(
                    sCurve(r0 * 1.15f + b0 * 0.12f),
                    sCurve(g0 * 0.95f + 0.02f),
                    sCurve(b0 * 1.25f + 0.06f)
                )
                "mono_dramatic" -> {
                    val lum = sCurve(0.299f * r0 + 0.587f * g0 + 0.114f * b0)
                    Triple(lum, lum, lum)
                }
                else -> Triple(r0, g0, b0)
            }
            val ri = ((r0 * (1f - mix) + rt * mix) * 255f).roundToInt().coerceIn(0, 255)
            val gi = ((g0 * (1f - mix) + gt * mix) * 255f).roundToInt().coerceIn(0, 255)
            val bi = ((b0 * (1f - mix) + bt * mix) * 255f).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // DeepWB-inspired Gray-World auto white balance + temperature & tint shift
    fun applyWhiteBalance(src: Bitmap, autoStrength: Float, tempShift: Float, tintShift: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        var sumR = 0.0
        var sumG = 0.0
        var sumB = 0.0
        var count = 0
        val step = max(1, pixels.size / 20000)
        for (i in pixels.indices step step) {
            val c = pixels[i]
            sumR += (c shr 16) and 0xFF
            sumG += (c shr 8) and 0xFF
            sumB += c and 0xFF
            count++
        }
        val avgR = (sumR / count).coerceAtLeast(1.0)
        val avgG = (sumG / count).coerceAtLeast(1.0)
        val avgB = (sumB / count).coerceAtLeast(1.0)
        val gray = (avgR + avgG + avgB) / 3.0
        val gainR = (1.0 + (gray / avgR - 1.0) * autoStrength).coerceIn(0.6, 1.6).toFloat()
        val gainG = (1.0 + (gray / avgG - 1.0) * autoStrength).coerceIn(0.7, 1.4).toFloat()
        val gainB = (1.0 + (gray / avgB - 1.0) * autoStrength).coerceIn(0.6, 1.6).toFloat()

        val tempR = (1f + tempShift * 0.28f)
        val tempB = (1f - tempShift * 0.28f)
        val tintG = (1f - tintShift * 0.18f)
        val tintRB = (1f + tintShift * 0.09f)

        val out = IntArray(w * h)
        for (i in pixels.indices) {
            val c = pixels[i]
            val r = (((c shr 16) and 0xFF) * gainR * tempR * tintRB).roundToInt().coerceIn(0, 255)
            val g = (((c shr 8) and 0xFF) * gainG * tintG).roundToInt().coerceIn(0, 255)
            val b = ((c and 0xFF) * gainB * tempB * tintRB).roundToInt().coerceIn(0, 255)
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // NAFNet-inspired edge-preserving bilateral denoise + unsharp mask deblur
    fun applyDenoiseAndDeblur(src: Bitmap, denoiseStrength: Float, sharpenAmount: Float): Bitmap {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val denoised = IntArray(w * h)
        val sigmaColor = 12f + denoiseStrength * 42f
        val invTwoSigmaSq = 1f / (2f * sigmaColor * sigmaColor)
        val radius = if (denoiseStrength > 0.05f) 2 else 0

        for (y in 0 until h) {
            for (x in 0 until w) {
                val center = pixels[y * w + x]
                val cr = (center shr 16) and 0xFF
                val cg = (center shr 8) and 0xFF
                val cb = center and 0xFF
                if (radius == 0) {
                    denoised[y * w + x] = center
                    continue
                }
                var sumR = 0f
                var sumG = 0f
                var sumB = 0f
                var sumW = 0f
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -radius..radius) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        val nc = pixels[ny * w + nx]
                        val nr = (nc shr 16) and 0xFF
                        val ng = (nc shr 8) and 0xFF
                        val nb = nc and 0xFF
                        val diffSq = ((nr - cr) * (nr - cr) + (ng - cg) * (ng - cg) + (nb - cb) * (nb - cb)).toFloat()
                        val wt = exp(-diffSq * invTwoSigmaSq)
                        sumR += nr * wt
                        sumG += ng * wt
                        sumB += nb * wt
                        sumW += wt
                    }
                }
                val dr = (sumR / sumW).roundToInt().coerceIn(0, 255)
                val dg = (sumG / sumW).roundToInt().coerceIn(0, 255)
                val db = (sumB / sumW).roundToInt().coerceIn(0, 255)
                denoised[y * w + x] = (0xFF shl 24) or (dr shl 16) or (dg shl 8) or db
            }
        }

        if (sharpenAmount <= 0.02f) {
            return Bitmap.createBitmap(denoised, w, h, Bitmap.Config.ARGB_8888)
        }
        val out = IntArray(w * h)
        val amt = sharpenAmount * 1.4f
        for (y in 0 until h) {
            for (x in 0 until w) {
                val c = denoised[y * w + x]
                val l = denoised[y * w + max(0, x - 1)]
                val r = denoised[y * w + min(w - 1, x + 1)]
                val t = denoised[max(0, y - 1) * w + x]
                val b = denoised[min(h - 1, y + 1) * w + x]
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF
                val avgR = (((l shr 16) and 0xFF) + ((r shr 16) and 0xFF) + ((t shr 16) and 0xFF) + ((b shr 16) and 0xFF)) * 0.25f
                val avgG = (((l shr 8) and 0xFF) + ((r shr 8) and 0xFF) + ((t shr 8) and 0xFF) + ((b shr 8) and 0xFF)) * 0.25f
                val avgB = ((l and 0xFF) + (r and 0xFF) + (t and 0xFF) + (b and 0xFF)) * 0.25f
                val or = (cr + (cr - avgR) * amt).roundToInt().coerceIn(0, 255)
                val og = (cg + (cg - avgG) * amt).roundToInt().coerceIn(0, 255)
                val ob = (cb + (cb - avgB) * amt).roundToInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (or shl 16) or (og shl 8) or ob
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // Real-ESRGAN preview: 2x upscale + edge-adaptive clarity
    fun applySuperResolutionPreview(src: Bitmap, scaleFactor: Int, clarity: Float): Bitmap {
        val safeScale = scaleFactor.coerceIn(2, 2) // cap at 2x to keep memory smooth
        val up = Bitmap.createScaledBitmap(src, src.width * safeScale, src.height * safeScale, true)
        val w = up.width
        val h = up.height
        val pixels = IntArray(w * h)
        up.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val amt = (clarity * 1.15f).coerceIn(0f, 1.5f)
        for (y in 0 until h) {
            val y0 = max(0, y - 1)
            val y1 = min(h - 1, y + 1)
            for (x in 0 until w) {
                val x0 = max(0, x - 1)
                val x1 = min(w - 1, x + 1)
                val c = pixels[y * w + x]
                val l = pixels[y * w + x0]
                val r = pixels[y * w + x1]
                val t = pixels[y0 * w + x]
                val b = pixels[y1 * w + x]
                val cr = (c shr 16) and 0xFF
                val cg = (c shr 8) and 0xFF
                val cb = c and 0xFF
                val ar = (((l shr 16) and 0xFF) + ((r shr 16) and 0xFF) + ((t shr 16) and 0xFF) + ((b shr 16) and 0xFF)) * 0.25f
                val ag = (((l shr 8) and 0xFF) + ((r shr 8) and 0xFF) + ((t shr 8) and 0xFF) + ((b shr 8) and 0xFF)) * 0.25f
                val ab = ((l and 0xFF) + (r and 0xFF) + (t and 0xFF) + (b and 0xFF)) * 0.25f
                val or = (cr + (cr - ar) * amt).roundToInt().coerceIn(0, 255)
                val og = (cg + (cg - ag) * amt).roundToInt().coerceIn(0, 255)
                val ob = (cb + (cb - ab) * amt).roundToInt().coerceIn(0, 255)
                out[y * w + x] = (0xFF shl 24) or (or shl 16) or (og shl 8) or ob
            }
        }
        up.recycle()
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // Apply segmentation mask into Cutout (transparent), Bokeh blur, Backdrop tint, or Mask overlay
    fun applySegmentationComposite(
        src: Bitmap,
        alphaMask: FloatArray, // length = w * h, values 0f..1f foreground
        mode: String,
        feather: Float,
    ): Pair<Bitmap, Bitmap> {
        val w = src.width
        val h = src.height
        val srcPixels = IntArray(w * h)
        src.getPixels(srcPixels, 0, w, 0, 0, w, h)

        val blurBitmap = if (mode == "bokeh") {
            fastBlurBitmap(src, 12 + (feather * 14).roundToInt())
        } else null
        val blurPixels = if (blurBitmap != null) {
            IntArray(w * h).also { blurBitmap.getPixels(it, 0, w, 0, 0, w, h) }
        } else null
        blurBitmap?.recycle()

        val outPixels = IntArray(w * h)
        val maskOverlay = IntArray(w * h)
        val edgeLo = (0.5f - feather * 0.35f).coerceIn(0.05f, 0.48f)
        val edgeHi = (0.5f + feather * 0.35f).coerceIn(0.52f, 0.95f)

        for (i in 0 until w * h) {
            val rawA = alphaMask[i].coerceIn(0f, 1f)
            val a = ((rawA - edgeLo) / (edgeHi - edgeLo)).coerceIn(0f, 1f)
            val sc = srcPixels[i]
            val sr = (sc shr 16) and 0xFF
            val sg = (sc shr 8) and 0xFF
            val sb = sc and 0xFF

            // Visualization overlay (cyan tint on foreground)
            val ovA = (a * 140f).roundToInt().coerceIn(0, 140)
            maskOverlay[i] = (ovA shl 24) or (0x22 shl 16) or (0xD3 shl 8) or 0xEE

            outPixels[i] = when (mode) {
                "cutout" -> {
                    val alphaInt = (a * 255f).roundToInt().coerceIn(0, 255)
                    (alphaInt shl 24) or (sr shl 16) or (sg shl 8) or sb
                }
                "bokeh" -> {
                    val bc = blurPixels!![i]
                    val br = (bc shr 16) and 0xFF
                    val bg = (bc shr 8) and 0xFF
                    val bb = bc and 0xFF
                    val rr = (sr * a + br * (1f - a)).roundToInt().coerceIn(0, 255)
                    val gg = (sg * a + bg * (1f - a)).roundToInt().coerceIn(0, 255)
                    val bOut = (sb * a + bb * (1f - a)).roundToInt().coerceIn(0, 255)
                    (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bOut
                }
                "studio_bg" -> {
                    val rr = (sr * a + 30f * (1f - a)).roundToInt().coerceIn(0, 255)
                    val gg = (sg * a + 58f * (1f - a)).roundToInt().coerceIn(0, 255)
                    val bb = (sb * a + 138f * (1f - a)).roundToInt().coerceIn(0, 255)
                    (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
                else -> {
                    // Mask highlight mode
                    val rr = (sr * 0.65f + (34f * a + 15f * (1f - a)) * 0.35f).roundToInt().coerceIn(0, 255)
                    val gg = (sg * 0.65f + (211f * a + 23f * (1f - a)) * 0.35f).roundToInt().coerceIn(0, 255)
                    val bb = (sb * 0.65f + (238f * a + 42f * (1f - a)) * 0.35f).roundToInt().coerceIn(0, 255)
                    (0xFF shl 24) or (rr shl 16) or (gg shl 8) or bb
                }
            }
        }
        return Bitmap.createBitmap(outPixels, w, h, Bitmap.Config.ARGB_8888) to
            Bitmap.createBitmap(maskOverlay, w, h, Bitmap.Config.ARGB_8888)
    }

    // Depth Anything V2 preview: subject-aware depth map + bokeh + 3D directional fill light
    fun applyDepthAndRelight(
        src: Bitmap,
        subjectMask: FloatArray?,
        bokehStrength: Float,
        relightAngleDeg: Float,
        relightStrength: Float,
        showDepthMap: Boolean,
    ): Pair<Bitmap, Bitmap> {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val depth = FloatArray(w * h)
        for (y in 0 until h) {
            val ny = y.toFloat() / h
            for (x in 0 until w) {
                val nx = x.toFloat() / w
                val idx = y * w + x
                val radial = 1f - sqrt(((nx - 0.5f) * 1.15f).pow(2) + ((ny - 0.48f) * 1.1f).pow(2)).coerceIn(0f, 1f)
                val maskVal = subjectMask?.get(idx)
                depth[idx] = if (maskVal != null) {
                    (maskVal * 0.72f + (0.2f + ny * 0.35f) * 0.28f).coerceIn(0f, 1f)
                } else {
                    (radial * 0.65f + ny * 0.35f).coerceIn(0f, 1f)
                }
            }
        }

        val heatmap = IntArray(w * h)
        for (i in depth.indices) {
            val d = depth[i]
            val r = (d * 255f * 1.2f).roundToInt().coerceIn(0, 255)
            val g = (sinApprox(d * PI.toFloat()) * 210f).roundToInt().coerceIn(0, 255)
            val b = ((1f - d) * 240f).roundToInt().coerceIn(0, 255)
            heatmap[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val depthBitmap = Bitmap.createBitmap(heatmap, w, h, Bitmap.Config.ARGB_8888)
        if (showDepthMap) return depthBitmap to depthBitmap

        val blurred = if (bokehStrength > 0.04f) {
            fastBlurBitmap(src, (4 + bokehStrength * 16).roundToInt())
        } else null
        val blurPixels = blurred?.let { b ->
            IntArray(w * h).also { b.getPixels(it, 0, w, 0, 0, w, h); b.recycle() }
        }

        val rad = relightAngleDeg * (PI / 180.0).toFloat()
        val lx = kotlin.math.cos(rad)
        val ly = kotlin.math.sin(rad)
        val out = IntArray(w * h)
        for (y in 0 until h) {
            val ny = (y.toFloat() / h - 0.5f) * 2f
            for (x in 0 until w) {
                val nx = (x.toFloat() / w - 0.5f) * 2f
                val i = y * w + x
                val d = depth[i]
                val sc = pixels[i]
                var r = ((sc shr 16) and 0xFF).toFloat()
                var g = ((sc shr 8) and 0xFF).toFloat()
                var b = (sc and 0xFF).toFloat()

                if (blurPixels != null) {
                    val blurMix = ((0.62f - d) * 2.2f * bokehStrength).coerceIn(0f, 1f)
                    val bc = blurPixels[i]
                    r = r * (1f - blurMix) + ((bc shr 16) and 0xFF) * blurMix
                    g = g * (1f - blurMix) + ((bc shr 8) and 0xFF) * blurMix
                    b = b * (1f - blurMix) + (bc and 0xFF) * blurMix
                }

                if (relightStrength > 0.02f) {
                    val dot = ((nx * lx + ny * ly) * 0.5f + 0.5f).coerceIn(0f, 1f)
                    val lightBoost = (dot - 0.35f) * relightStrength * d * 1.1f
                    r *= (1f + lightBoost * 1.12f)
                    g *= (1f + lightBoost * 0.98f)
                    b *= (1f + lightBoost * 0.85f)
                }

                out[i] = (0xFF shl 24) or
                    (r.roundToInt().coerceIn(0, 255) shl 16) or
                    (g.roundToInt().coerceIn(0, 255) shl 8) or
                    b.roundToInt().coerceIn(0, 255)
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888) to depthBitmap
    }

    // Sky segmentation heuristic + realistic sky tint replacement
    fun applySkyReplacement(src: Bitmap, preset: String, blendStrength: Float): Pair<Bitmap, Bitmap> {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val overlay = IntArray(w * h)
        val hsv = FloatArray(3)

        val (topColor, horizonColor) = when (preset) {
            "sunset" -> Triple(234, 88, 12) to Triple(253, 186, 116)
            "starry" -> Triple(15, 23, 42) to Triple(67, 56, 202)
            else -> Triple(29, 78, 216) to Triple(186, 230, 253)
        }

        for (y in 0 until h) {
            val ny = y.toFloat() / h
            val heightWeight = ((0.62f - ny) / 0.38f).coerceIn(0f, 1f)
            val gradT = (ny / 0.58f).coerceIn(0f, 1f)
            val skyR = topColor.first * (1f - gradT) + horizonColor.first * gradT
            val skyG = topColor.second * (1f - gradT) + horizonColor.second * gradT
            val skyB = topColor.third * (1f - gradT) + horizonColor.third * gradT

            for (x in 0 until w) {
                val i = y * w + x
                val c = pixels[i]
                Color.colorToHSV(c, hsv)
                val isBlueOrBrightSky =
                    (hsv[0] in 175f..255f && hsv[1] > 0.14f && hsv[2] > 0.38f) ||
                        (hsv[1] < 0.22f && hsv[2] > 0.72f)
                val mask = if (isBlueOrBrightSky) (heightWeight * 0.95f) else (heightWeight * 0.08f)
                val m = (mask * blendStrength).coerceIn(0f, 1f)
                val sr = (c shr 16) and 0xFF
                val sg = (c shr 8) and 0xFF
                val sb = c and 0xFF
                out[i] = (0xFF shl 24) or
                    ((sr * (1f - m) + skyR * m).roundToInt().coerceIn(0, 255) shl 16) or
                    ((sg * (1f - m) + skyG * m).roundToInt().coerceIn(0, 255) shl 8) or
                    (sb * (1f - m) + skyB * m).roundToInt().coerceIn(0, 255)
                overlay[i] = ((mask * 120f).roundToInt().coerceIn(0, 120) shl 24) or (0x60 shl 16) or (0xA5 shl 8) or 0xFA
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888) to
            Bitmap.createBitmap(overlay, w, h, Bitmap.Config.ARGB_8888)
    }

    // Body slimming / leg stretch warp with optional foreground mask lock to keep background straight
    fun applyBodyWarp(
        src: Bitmap,
        slimStrength: Float,
        legStretch: Float,
        subjectMask: FloatArray?,
        lockBackground: Boolean,
    ): Bitmap {
        val w = src.width
        val h = src.height
        if (lockBackground && subjectMask == null) return src.copy(Bitmap.Config.ARGB_8888, false)
        val srcPixels = IntArray(w * h)
        src.getPixels(srcPixels, 0, w, 0, 0, w, h)
        val out = IntArray(w * h)
        val waistY = h * 0.50f
        val waistSpan = h * 0.24f
        val legStartY = h * 0.56f

        for (y in 0 until h) {
            val dyWaist = (y - waistY) / waistSpan
            val waistFalloff = exp(-dyWaist * dyWaist * 1.6f)
            val srcYBase = if (legStretch > 0.01f && y > legStartY) {
                val t = (y - legStartY) / (h - legStartY)
                legStartY + (h - legStartY) * t.pow(1f + legStretch * 0.42f)
            } else {
                y.toFloat()
            }

            for (x in 0 until w) {
                val idx = y * w + x
                val dx = (x - w * 0.5f) / (w * 0.34f)
                val radialFalloff = exp(-dx * dx * 1.4f)
                val bgFactor = if (lockBackground && subjectMask != null) {
                    subjectMask[idx].coerceIn(0f, 1f)
                } else {
                    1f
                }
                val sy = (y + (srcYBase - y) * bgFactor).roundToInt().coerceIn(0, h - 1)
                val shiftX = (x - w * 0.5f) * slimStrength * 0.28f * waistFalloff * radialFalloff * bgFactor
                val sx = (x + shiftX).roundToInt().coerceIn(0, w - 1)
                out[idx] = srcPixels[sy * w + sx]
            }
        }
        return Bitmap.createBitmap(out, w, h, Bitmap.Config.ARGB_8888)
    }

    // Interactive brush-mask inpainting (multi-pass diffusion approximation for MI-GAN/LaMa demo)
    fun applyInpainting(src: Bitmap, maskBitmap: Bitmap, iterations: Int): Bitmap {
        val w = src.width
        val h = src.height
        val scaledMask = if (maskBitmap.width == w && maskBitmap.height == h) {
            maskBitmap
        } else {
            Bitmap.createScaledBitmap(maskBitmap, w, h, false)
        }
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        // Reuse mask storage as a FIFO. Seed every hole from the nearest known pixel
        // before smoothing, so even a wide stroke cannot retain the original object.
        val queue = IntArray(pixels.size)
        scaledMask.getPixels(queue, 0, w, 0, 0, w, h)
        if (scaledMask !== maskBitmap) scaledMask.recycle()
        val unknown = BooleanArray(pixels.size) { (queue[it] ushr 24) > 20 }
        var tail = 0
        for (i in pixels.indices) {
            if (!unknown[i]) queue[tail++] = i
        }
        require(tail > 0) { "请在涂抹区域外保留部分图像作为修补参考" }
        val firstMasked = tail
        fun fill(index: Int, color: Int) {
            if (unknown[index]) {
                unknown[index] = false
                pixels[index] = color
                queue[tail++] = index
            }
        }
        var head = 0
        while (head < tail && tail < pixels.size) {
            val i = queue[head++]
            val x = i % w
            if (x > 0) fill(i - 1, pixels[i])
            if (x < w - 1) fill(i + 1, pixels[i])
            if (i >= w) fill(i - w, pixels[i])
            if (i < pixels.size - w) fill(i + w, pixels[i])
        }

        val next = IntArray(tail - firstMasked)
        repeat(iterations.coerceIn(12, 48)) {
            for (j in next.indices) {
                val i = queue[firstMasked + j]
                val x = i % w
                val left = if (x > 0) pixels[i - 1] else pixels[i]
                val right = if (x < w - 1) pixels[i + 1] else pixels[i]
                val up = if (i >= w) pixels[i - w] else pixels[i]
                val down = if (i < pixels.size - w) pixels[i + w] else pixels[i]
                fun mean(shift: Int): Int = (((left ushr shift) and 255) + ((right ushr shift) and 255) +
                    ((up ushr shift) and 255) + ((down ushr shift) and 255) + 2) / 4
                next[j] = Color.argb(mean(24), mean(16), mean(8), mean(0))
            }
            for (j in next.indices) pixels[queue[firstMasked + j]] = next[j]
        }
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    // SAM 2.1 interactive point prompt preview: color-similarity region growing flood fill
    fun applyPointRegionCutout(
        src: Bitmap,
        pointNormalized: PointF,
        tolerance: Float,
    ): Pair<Bitmap, Bitmap> {
        val w = src.width
        val h = src.height
        val pixels = IntArray(w * h)
        src.getPixels(pixels, 0, w, 0, 0, w, h)
        val sx = (pointNormalized.x * w).roundToInt().coerceIn(0, w - 1)
        val sy = (pointNormalized.y * h).roundToInt().coerceIn(0, h - 1)
        val seed = pixels[sy * w + sx]
        val sr = (seed shr 16) and 0xFF
        val sg = (seed shr 8) and 0xFF
        val sb = seed and 0xFF
        val maxDistSq = (tolerance * 160f).pow(2)

        val visited = BooleanArray(w * h)
        val mask = FloatArray(w * h)
        val queue = ArrayDeque<Int>()
        val startIdx = sy * w + sx
        visited[startIdx] = true
        queue.add(startIdx)
        var filled = 0
        val maxPixels = (w * h * 0.72f).toInt()
        while (queue.isNotEmpty() && filled < maxPixels) {
            val idx = queue.removeFirst()
            mask[idx] = 1f
            filled++
            val x = idx % w
            val y = idx / w
            val neighbors = intArrayOf(
                if (x > 0) idx - 1 else -1,
                if (x < w - 1) idx + 1 else -1,
                if (y > 0) idx - w else -1,
                if (y < h - 1) idx + w else -1,
            )
            for (n in neighbors) {
                if (n < 0 || visited[n]) continue
                visited[n] = true
                val nc = pixels[n]
                val dr = ((nc shr 16) and 0xFF) - sr
                val dg = ((nc shr 8) and 0xFF) - sg
                val db = (nc and 0xFF) - sb
                if (dr * dr + dg * dg + db * db <= maxDistSq) {
                    queue.add(n)
                }
            }
        }
        return applySegmentationComposite(src, mask, "cutout", 0.25f)
    }

    // BiSeNet Face Parsing makeup simulation driven by real ML Kit facial contours
    fun applyMakeupOverlay(
        src: Bitmap,
        faces: List<DetectedFaceBox>,
        lipTint: Float,
        skinSmooth: Float,
        showRegions: Boolean,
    ): Bitmap {
        val base = if (skinSmooth > 0.08f) {
            val smoothed = applyDenoiseAndDeblur(src, skinSmooth * 0.7f, 0f)
            smoothed.copy(Bitmap.Config.ARGB_8888, true).also { smoothed.recycle() }
        } else {
            src.copy(Bitmap.Config.ARGB_8888, true)
        }
        val canvas = Canvas(base)
        val w = base.width.toFloat()
        val h = base.height.toFloat()

        faces.forEach { face ->
            face.contours.forEach { (name, pts) ->
                if (pts.size < 3) return@forEach
                val path = Path().apply {
                    moveTo(pts.first().x * w, pts.first().y * h)
                    pts.drop(1).forEach { lineTo(it.x * w, it.y * h) }
                    close()
                }
                when {
                    name.contains("LIP") -> {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb((lipTint * 130).roundToInt().coerceIn(0, 150), 214, 48, 88)
                            style = Paint.Style.FILL
                            xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_OVER)
                        }
                        canvas.drawPath(path, paint)
                    }
                    showRegions && name == "FACE" -> {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(46, 34, 211, 238)
                            style = Paint.Style.FILL
                        }
                        canvas.drawPath(path, paint)
                    }
                    showRegions && name.contains("EYE") -> {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(90, 167, 139, 250)
                            style = Paint.Style.FILL
                        }
                        canvas.drawPath(path, paint)
                    }
                    showRegions && name.contains("BROW") -> {
                        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                            color = Color.argb(120, 251, 191, 36)
                            style = Paint.Style.STROKE
                            strokeWidth = 3f
                        }
                        canvas.drawPath(path, paint)
                    }
                }
            }
        }
        return base
    }

    // Real quantitative aesthetic & image quality analysis (sharpness via Laplacian variance, exposure, contrast, saturation, thirds)
    fun analyzeImageQuality(src: Bitmap): QualityReport {
        val sample = Bitmap.createScaledBitmap(src, 160, 160, true)
        val w = sample.width
        val h = sample.height
        val pixels = IntArray(w * h)
        sample.getPixels(pixels, 0, w, 0, 0, w, h)
        if (sample !== src) sample.recycle()

        val luma = FloatArray(w * h)
        var sumLuma = 0f
        var sumSat = 0f
        var minL = 255f
        var maxL = 0f
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            val c = pixels[i]
            val l = 0.299f * ((c shr 16) and 0xFF) + 0.587f * ((c shr 8) and 0xFF) + 0.114f * (c and 0xFF)
            luma[i] = l
            sumLuma += l
            if (l < minL) minL = l
            if (l > maxL) maxL = l
            Color.colorToHSV(c, hsv)
            sumSat += hsv[1]
        }
        val meanL = sumLuma / luma.size
        var varL = 0f
        var lapSum = 0f
        var lapCount = 0
        var thirdsEnergy = 0f
        var totalEnergy = 0.001f

        for (y in 1 until h - 1) {
            for (x in 1 until w - 1) {
                val i = y * w + x
                val dl = luma[i] - meanL
                varL += dl * dl
                val lap = abs(4f * luma[i] - luma[i - 1] - luma[i + 1] - luma[i - w] - luma[i + w])
                lapSum += lap
                lapCount++
                val edge = abs(luma[i + 1] - luma[i - 1]) + abs(luma[i + w] - luma[i - w])
                totalEnergy += edge
                val nearThirdX = abs(x - w / 3f) < w * 0.1f || abs(x - 2 * w / 3f) < w * 0.1f
                val nearThirdY = abs(y - h / 3f) < h * 0.1f || abs(y - 2 * h / 3f) < h * 0.1f
                if (nearThirdX || nearThirdY) thirdsEnergy += edge
            }
        }
        val stdDev = sqrt(varL / luma.size)
        val sharpnessRaw = lapSum / max(1, lapCount)
        val sharpness = (sharpnessRaw * 4.5f).roundToInt().coerceIn(20, 98)
        val exposure = (100 - abs(meanL - 126f) * 0.72f).roundToInt().coerceIn(25, 98)
        val contrast = (stdDev * 1.48f).roundToInt().coerceIn(25, 97)
        val satMean = sumSat / pixels.size
        val saturation = (100 - abs(satMean - 0.36f) * 145f).roundToInt().coerceIn(30, 96)
        val composition = ((thirdsEnergy / totalEnergy) * 165f).roundToInt().coerceIn(45, 96)
        val overall = (sharpness * 0.28f + exposure * 0.24f + contrast * 0.18f + saturation * 0.14f + composition * 0.16f)
            .roundToInt().coerceIn(30, 98)
        val verdict = when {
            overall >= 82 -> "成片素质优异，可直接精修或发布"
            overall >= 68 -> "画质良好，可适度优化曝光与锐度"
            meanL < 72 -> "偏暗欠曝，建议配合 Zero-DCE / HDRNet 提亮"
            else -> "对比度或清晰度偏弱，建议进行去噪超分"
        }
        return QualityReport(
            overallScore = overall,
            sharpnessScore = sharpness,
            exposureScore = exposure,
            contrastScore = contrast,
            saturationScore = saturation,
            compositionScore = composition,
            brightnessMean = meanL.roundToInt(),
            dynamicRange = (maxL - minL).roundToInt(),
            verdict = verdict,
        )
    }

    // Real 64-dim HSV color + spatial luminance descriptor for cosine similarity matching
    fun computeFeatureVector(src: Bitmap): FloatArray {
        val small = Bitmap.createScaledBitmap(src, 32, 32, true)
        val pixels = IntArray(32 * 32)
        small.getPixels(pixels, 0, 32, 0, 0, 32, 32)
        if (small !== src) small.recycle()
        val vec = FloatArray(64)
        val hsv = FloatArray(3)
        for (i in pixels.indices) {
            Color.colorToHSV(pixels[i], hsv)
            val hBin = ((hsv[0] / 360f) * 24f).toInt().coerceIn(0, 23)
            val sBin = (hsv[1] * 8f).toInt().coerceIn(0, 7)
            val vBin = (hsv[2] * 8f).toInt().coerceIn(0, 7)
            vec[hBin] += 1f
            vec[24 + sBin] += 1f
            vec[32 + vBin] += 1f
            val row = i / 32
            val col = i % 32
            val quad = (if (row >= 16) 2 else 0) + (if (col >= 16) 1 else 0)
            vec[40 + quad * 6 + (hsv[2] * 5f).toInt().coerceIn(0, 5)] += 0.6f
        }
        val norm = sqrt(vec.sumOf { (it * it).toDouble() }).toFloat().coerceAtLeast(1e-5f)
        for (i in vec.indices) vec[i] /= norm
        return vec
    }

    fun rankSimilarSamples(
        query: Bitmap,
        gallery: List<Pair<SampleAsset, Bitmap>>,
    ): List<SimilarityMatch> {
        val qVec = computeFeatureVector(query)
        return gallery.map { (asset, bmp) ->
            val v = computeFeatureVector(bmp)
            var dot = 0f
            for (i in qVec.indices) dot += qVec[i] * v[i]
            val sim = dot.coerceIn(0f, 1f)
            val note = when {
                sim > 0.96f -> "颜色与空间统计高度相似"
                sim > 0.78f -> "色调与光影结构相近"
                sim > 0.58f -> "部分特征匹配"
                else -> "颜色与空间统计差异明显"
            }
            SimilarityMatch(asset, sim, note)
        }.sortedByDescending { it.similarity }
    }

    private fun sCurve(x: Float): Float {
        val v = x.coerceIn(0f, 1f)
        return (v * v * (3f - 2f * v)).coerceIn(0f, 1f)
    }

    private fun sinApprox(x: Float): Float = kotlin.math.sin(x)

    private fun boxBlurFloat(src: FloatArray, w: Int, h: Int, radius: Int): FloatArray {
        val out = FloatArray(src.size)
        for (y in 0 until h) {
            for (x in 0 until w) {
                var sum = 0f
                var cnt = 0
                for (dy in -radius..radius) {
                    val ny = (y + dy).coerceIn(0, h - 1)
                    for (dx in -radius..radius) {
                        val nx = (x + dx).coerceIn(0, w - 1)
                        sum += src[ny * w + nx]
                        cnt++
                    }
                }
                out[y * w + x] = sum / cnt
            }
        }
        return out
    }

    private fun fastBlurBitmap(src: Bitmap, radius: Int): Bitmap {
        val scale = 0.25f
        val sw = max(8, (src.width * scale).roundToInt())
        val sh = max(8, (src.height * scale).roundToInt())
        val small = Bitmap.createScaledBitmap(src, sw, sh, true)
        val pixels = IntArray(sw * sh)
        small.getPixels(pixels, 0, sw, 0, 0, sw, sh)
        if (small !== src) small.recycle()
        val r = (radius / 4).coerceIn(1, 5)
        val temp = IntArray(sw * sh)
        // 2-pass separable box blur
        repeat(2) {
            for (y in 0 until sh) {
                for (x in 0 until sw) {
                    var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                    for (dx in -r..r) {
                        val nx = (x + dx).coerceIn(0, sw - 1)
                        val c = pixels[y * sw + nx]
                        sr += (c shr 16) and 0xFF
                        sg += (c shr 8) and 0xFF
                        sb += c and 0xFF
                        cnt++
                    }
                    temp[y * sw + x] = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                }
            }
            for (y in 0 until sh) {
                for (x in 0 until sw) {
                    var sr = 0; var sg = 0; var sb = 0; var cnt = 0
                    for (dy in -r..r) {
                        val ny = (y + dy).coerceIn(0, sh - 1)
                        val c = temp[ny * sw + x]
                        sr += (c shr 16) and 0xFF
                        sg += (c shr 8) and 0xFF
                        sb += c and 0xFF
                        cnt++
                    }
                    pixels[y * sw + x] = (0xFF shl 24) or ((sr / cnt) shl 16) or ((sg / cnt) shl 8) or (sb / cnt)
                }
            }
        }
        val blurred = Bitmap.createBitmap(pixels, sw, sh, Bitmap.Config.ARGB_8888)
        val res = Bitmap.createScaledBitmap(blurred, src.width, src.height, true)
        if (res !== blurred) blurred.recycle()
        return res
    }
}
