package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.RectF
import androidx.test.core.app.ApplicationProvider
import com.example.core.image.ImagePipeline
import com.example.core.image.ImageProcessors
import com.example.data.DetectedFaceBox
import com.example.data.EdgeModelCatalog
import com.example.data.SampleAsset
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ImageProcessorsSelfTest {

    private val context: Context = ApplicationProvider.getApplicationContext()

    private fun createSyntheticTestBitmap(w: Int = 128, h: Int = 128): Bitmap {
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        // Top half blue sky, bottom half dark textured ground + bright center subject
        val paint = Paint()
        paint.color = Color.rgb(70, 140, 230)
        canvas.drawRect(0f, 0f, w.toFloat(), h * 0.45f, paint)
        paint.color = Color.rgb(35, 38, 45)
        canvas.drawRect(0f, h * 0.45f, w.toFloat(), h.toFloat(), paint)
        paint.color = Color.rgb(210, 165, 130)
        canvas.drawCircle(w * 0.5f, h * 0.52f, w * 0.22f, paint)
        return bmp
    }

    @Test
    fun all_sample_drawables_decode_cleanly() = runBlocking {
        SampleAsset.entries.forEach { sample ->
            val bmp = ImagePipeline.loadSampleBitmap(context, sample.drawableRes, 480)
            assertTrue("Expected positive width for ${sample.id}", bmp.width > 64)
            assertTrue("Expected positive height for ${sample.id}", bmp.height > 64)
        }
    }

    @Test
    fun all_dsp_image_processors_execute_and_modify_pixels() {
        val src = createSyntheticTestBitmap(128, 128)
        val mask = FloatArray(128 * 128) { idx ->
            val x = idx % 128; val y = idx / 128
            if (x in 32..96 && y in 32..96) 1f else 0f
        }

        // 1. Zero-DCE low-light curve enhancement
        val dce = ImageProcessors.applyZeroDceEnhance(src, 0.7f, 5)
        assertEquals(src.width, dce.width)
        assertNotEquals(src.getPixel(10, 100), dce.getPixel(10, 100))

        // 2. HDRNet bilateral tone mapping
        val hdr = ImageProcessors.applyHdrNetToneMap(src, 0.7f, 0.45f, 0.4f)
        assertEquals(src.width, hdr.width)

        // 3. SepLUT presets
        listOf("teal_orange", "film_warm", "japanese_cool", "cyber_neon", "mono_dramatic").forEach { preset ->
            val lut = ImageProcessors.applyLutPreset(src, preset, 0.85f)
            assertEquals(src.width, lut.width)
        }

        // 4. DeepWB white balance
        val wb = ImageProcessors.applyWhiteBalance(src, 0.7f, 0.25f, -0.1f)
        assertEquals(src.width, wb.width)

        // 5. NAFNet denoise + sharpen
        val denoised = ImageProcessors.applyDenoiseAndDeblur(src, 0.6f, 0.35f)
        assertEquals(src.width, denoised.width)

        // 6. Real-ESRGAN 2x super resolution
        val sr = ImageProcessors.applySuperResolutionPreview(src, 2, 0.55f)
        assertEquals(src.width * 2, sr.width)
        assertEquals(src.height * 2, sr.height)

        // 7. Segmentation composite modes
        listOf("mask", "cutout", "bokeh", "studio_bg").forEach { mode ->
            val (comp, overlay) = ImageProcessors.applySegmentationComposite(src, mask, mode, 0.3f)
            assertEquals(src.width, comp.width)
            assertEquals(src.width, overlay.width)
            if (mode == "cutout") {
                assertEquals(0, Color.alpha(comp.getPixel(2, 2)))
                assertEquals(255, Color.alpha(comp.getPixel(64, 64)))
            }
        }

        // 8. Depth & 3D Relight
        val (relight, depthMap) = ImageProcessors.applyDepthAndRelight(src, mask, 0.5f, 45f, 0.5f, false)
        assertEquals(src.width, relight.width)
        assertEquals(src.width, depthMap.width)

        // 9. Sky replacement
        val (sky, skyOverlay) = ImageProcessors.applySkyReplacement(src, "sunset", 0.8f)
        assertEquals(src.width, sky.width)
        assertEquals(src.width, skyOverlay.width)
        assertNotEquals(src.getPixel(20, 10), sky.getPixel(20, 10))

        // 10. Body warp with and without background mask lock
        val warpLocked = ImageProcessors.applyBodyWarp(src, 0.6f, 0.4f, mask, true)
        val warpUnlocked = ImageProcessors.applyBodyWarp(src, 0.6f, 0.4f, mask, false)
        assertEquals(src.width, warpLocked.width)
        assertEquals(src.width, warpUnlocked.width)

        // 11. Brush mask inpainting (MI-GAN / LaMa)
        val brushMask = Bitmap.createBitmap(128, 128, Bitmap.Config.ARGB_8888)
        Canvas(brushMask).drawCircle(64f, 64f, 12f, Paint().apply { color = Color.WHITE })
        val inpainted = ImageProcessors.applyInpainting(src, brushMask, 16)
        assertEquals(src.width, inpainted.width)

        // 12. SAM 2.1 point region cutout
        val (samCut, _) = ImageProcessors.applyPointRegionCutout(src, PointF(0.5f, 0.52f), 0.35f)
        assertEquals(src.width, samCut.width)

        // 13. BiSeNet makeup overlay
        val fakeFace = DetectedFaceBox(
            box = RectF(0.3f, 0.3f, 0.7f, 0.7f),
            landmarks = emptyList(),
            contours = listOf(
                "UPPER_LIP" to listOf(PointF(0.45f, 0.6f), PointF(0.5f, 0.58f), PointF(0.55f, 0.6f), PointF(0.5f, 0.63f))
            ),
            smileProb = 0.8f,
            leftEyeOpenProb = 0.9f,
            rightEyeOpenProb = 0.9f,
            headEulerY = 0f,
            headEulerZ = 0f,
            trackingId = 1,
        )
        val makeup = ImageProcessors.applyMakeupOverlay(src, listOf(fakeFace), 0.7f, 0.3f, true)
        assertEquals(src.width, makeup.width)

        // 14. Aesthetic / Quality report
        val report = ImageProcessors.analyzeImageQuality(src)
        assertTrue(report.overallScore in 30..98)
        assertTrue(report.verdict.isNotBlank())

        // 15. Feature vector & similarity ranking
        val vec = ImageProcessors.computeFeatureVector(src)
        assertEquals(64, vec.size)
        val ranked = ImageProcessors.rankSimilarSamples(src, listOf(SampleAsset.PORTRAIT to src))
        assertEquals(1, ranked.size)
        assertTrue(ranked.first().similarity > 0.99f)
    }

    @Test
    fun background_lock_scales_both_axes_and_preserves_every_background_pixel() {
        val w = 96
        val pixels = IntArray(w * w) { Color.rgb(it % w, it / w, 50) }
        val src = Bitmap.createBitmap(pixels, w, w, Bitmap.Config.ARGB_8888)
        val zero = FloatArray(pixels.size)
        val half = FloatArray(pixels.size) { if (it % w < w / 2) 1f else 0f }
        for ((slim, leg) in listOf(0.8f to 0f, 0f to 0.8f, 0.8f to 0.8f)) {
            fun warp(mask: FloatArray?, lock: Boolean) = ImageProcessors.applyBodyWarp(src, slim, leg, mask, lock)
            assertTrue(src.sameAs(warp(zero, true)))
            assertTrue(src.sameAs(warp(null, true)))
            val free = warp(zero, false)
            val locked = warp(half, true)
            assertFalse(src.sameAs(locked))
            assertFalse(free.sameAs(locked))
            for (i in pixels.indices) {
                val expected = if (half[i] == 0f) pixels[i] else free.getPixel(i % w, i / w)
                assertEquals(expected, locked.getPixel(i % w, i / w))
            }
        }
    }

    @Test
    fun immutable_same_size_inputs_remain_readable() {
        for (size in listOf(160, 32, 8)) {
            val src = createSyntheticTestBitmap(size, size).copy(Bitmap.Config.ARGB_8888, false)
            val before = src.copy(Bitmap.Config.ARGB_8888, false)
            when (size) {
                160 -> ImageProcessors.analyzeImageQuality(src)
                32 -> ImageProcessors.computeFeatureVector(src)
                8 -> ImageProcessors.applySegmentationComposite(src, FloatArray(64), "bokeh", 0.3f)
            }
            assertFalse(src.isRecycled)
            assertEquals(before.getPixel(0, 0), src.getPixel(0, 0))
            assertTrue(src.sameAs(before))
        }
    }

    @Test
    fun inpainting_fills_wide_strokes_to_the_edge_without_changing_unmasked_pixels() {
        val w = 128
        val region = IntArray(w * w) { if (it % w >= 16 && it / w in 16..111) Color.WHITE else Color.TRANSPARENT }
        val pixels = IntArray(w * w) { if (region[it] == Color.WHITE) Color.BLACK else Color.WHITE }
        pixels[0] = Color.TRANSPARENT
        val mask = Bitmap.createBitmap(region, w, w, Bitmap.Config.ARGB_8888)
        val src = Bitmap.createBitmap(pixels, w, w, Bitmap.Config.ARGB_8888)
        assertEquals(Color.BLACK, src.getPixel(64, 64))
        assertEquals(Color.WHITE, mask.getPixel(64, 64))
        val result = ImageProcessors.applyInpainting(src, mask, 12)
        for (y in 0 until w) for (x in 0 until w) {
            val i = y * w + x
            assertEquals(pixels[i], src.getPixel(x, y))
            assertEquals(region[i], mask.getPixel(x, y))
            assertEquals(if (i == 0) Color.TRANSPARENT else Color.WHITE, result.getPixel(x, y))
        }
    }

    @Test(expected = IllegalArgumentException::class)
    fun inpainting_rejects_a_fully_masked_image() {
        val mask = Bitmap.createBitmap(32, 32, Bitmap.Config.ARGB_8888)
        mask.eraseColor(Color.WHITE)
        ImageProcessors.applyInpainting(createSyntheticTestBitmap(), mask, 28)
    }

    @Test
    fun every_model_in_catalog_has_complete_metadata_and_code_snippet() {
        assertEquals(26, EdgeModelCatalog.allModels.size)
        EdgeModelCatalog.allModels.forEach { m ->
            assertNotNull(EdgeModelCatalog.findById(m.id))
            assertTrue("Missing taskTitle for ${m.id}", m.taskTitle.isNotBlank())
            assertTrue("Missing implementation for ${m.id}", m.implementation.isNotBlank())
            assertTrue("Missing modelName for ${m.id}", m.modelName.isNotBlank())
            assertTrue("Missing pipelineSteps for ${m.id}", m.pipelineSteps.size >= 3)
            assertTrue("Missing coreUsagePoints for ${m.id}", m.coreUsagePoints.size >= 3)
            assertTrue("Missing codeSnippet for ${m.id}", m.codeSnippet.isNotBlank())
        }
    }
}
