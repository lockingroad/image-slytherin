package com.example

import android.graphics.Bitmap
import android.graphics.Color
import com.example.core.image.MlKitVisionEngine
import com.example.core.image.isEmptyMask
import com.example.core.image.orFallback
import com.example.core.image.runVision
import com.example.data.VisionOutcome
import com.example.ui.viewmodel.ImageAnalysis
import com.example.ui.viewmodel.LatestRequest
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.yield
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import kotlin.coroutines.Continuation
import kotlin.coroutines.resume
import kotlin.coroutines.suspendCoroutine

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class VisionRuntimeTest {
    @Test
    fun fallback_preserves_primary_outcome_and_engine() = runBlocking {
        val success = runVision("primary", 0, { it == 0 }) { 1 }
        val empty = runVision("primary", 0, { it == 0 }) { 0 }
        val failed = runVision("primary", 0, { it == 0 }) { error("unavailable") }
        assertEquals(success, success.orFallback { error("unexpected fallback") })
        assertEquals(empty, empty.orFallback(onlyOnFailure = true) { error("unexpected fallback") })
        for ((primary, outcome) in listOf(empty to VisionOutcome.EMPTY, failed to VisionOutcome.FAILED)) {
            val result = primary.orFallback { runVision("estimate", 0, { it == 0 }) { 5 } }
            assertEquals(5, result.value)
            assertEquals(listOf("primary", "estimate"), result.steps.map { it.engine })
            assertEquals(listOf(outcome, VisionOutcome.SUCCESS), result.steps.map { it.outcome })
        }
    }

    @Test(expected = CancellationException::class)
    fun cancellation_is_not_a_failed_detection() {
        runBlocking { runVision("primary", 0, { it == 0 }) { throw CancellationException() } }
    }

    @Test
    fun low_scores_do_not_produce_a_usable_mask_or_trigger_fallback() = runBlocking {
        val result = runVision<FloatArray?>("segmentation", null, ::isEmptyMask) {
            floatArrayOf(0.15f, 0.5f)
        }.orFallback(onlyOnFailure = true) { error("unexpected fallback") }
        assertNull(result.value)
        assertEquals(VisionOutcome.EMPTY, result.steps.single().outcome)
    }

    @Test
    fun background_lock_refuses_estimates_and_only_caches_real_masks_for_the_current_image() = runBlocking {
        var calls = 0
        fun image() = ImageAnalysis(Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)) { bitmap ->
            runVision<FloatArray?>("primary", null, ::isEmptyMask) {
                if (++calls <= 2) error("unavailable")
                FloatArray(bitmap.width * bitmap.height) { 1f }
            }
        }
        val first = image()
        assertNull(MlKitVisionEngine.estimateMask(first.bitmap).value)
        for (y in 16..48) for (x in 16..48) first.bitmap.setPixel(x, y, Color.WHITE)
        val preview = first.selfieMask()
        assertEquals(listOf(VisionOutcome.FAILED, VisionOutcome.SUCCESS), preview.steps.map { it.outcome })
        val locked = first.selfieMask(allowEstimate = false)
        assertNull(locked.value)
        assertEquals(VisionOutcome.FAILED, locked.steps.single().outcome)
        val recovered = first.selfieMask(allowEstimate = false)
        assertNotNull(recovered.value)
        assertSame(recovered, first.selfieMask())
        assertEquals(3, calls)
        image().selfieMask()
        assertEquals(4, calls)
    }

    @Test
    fun estimated_regions_have_no_confidence() {
        val image = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
        image.eraseColor(Color.WHITE)
        assertTrue(MlKitVisionEngine.detectObjectsHeuristic(image).isEmpty())
        for (y in 16..48) for (x in 16..48) image.setPixel(x, y, Color.BLACK)
        assertNull(MlKitVisionEngine.detectObjectsHeuristic(image).single().confidence)
    }

    @Test
    fun replaced_work_cannot_publish_a_late_result_or_failure() = runBlocking {
        val requests = LatestRequest(this)
        val events = mutableListOf<String>()
        fun submit(work: suspend () -> String) {
            requests.start(work, { events += "error" }, { events += "cancel" }) { events += it }
        }
        for (fail in listOf(false, true)) {
            lateinit var pending: Continuation<Unit>
            submit {
                suspendCoroutine { pending = it }
                if (fail) error("stale")
                "old"
            }
            yield()
            submit { "latest" }
            yield()
            pending.resume(Unit)
            yield()
        }
        assertEquals(listOf("latest", "latest"), events)
    }
}
