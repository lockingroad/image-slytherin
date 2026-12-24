package com.example

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import com.example.core.image.TextEditProcessor
import com.example.data.TextAlignment
import com.example.data.TextEditRegion
import com.example.data.TextInk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class TextEditProcessorTest {
    private fun source(): Bitmap {
        val w = 120
        val h = 80
        val pixels = IntArray(w * h) { Color.WHITE }
        for (y in 32 until 48) for (x in 40 until 80) pixels[y * w + x] = Color.BLACK
        return Bitmap.createBitmap(pixels, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun edit(text: String) = TextEditRegion(
        box = RectF(40f / 120, 32f / 80, 80f / 120, 48f / 80),
        recognizedText = "OLD", replacementText = text, modified = true,
    )

    @Test fun erase_removes_text_and_preserves_source_and_surrounding_pixels() {
        val src = source()
        val result = TextEditProcessor.render(src, listOf(edit("")))
        assertEquals(Color.WHITE, result.getPixel(60, 40))
        assertEquals(Color.WHITE, result.getPixel(5, 5))
        assertEquals(Color.BLACK, src.getPixel(60, 40))
        assertFalse(src.isRecycled)
        assertFalse(result.isRecycled)
    }

    @Test fun replacement_draws_ink_only_in_region() {
        val src = source()
        val result = TextEditProcessor.render(src, listOf(edit("TEST").copy(
            alignment = TextAlignment.CENTER, ink = TextInk.BLACK, fontScale = 1.2f,
        )))
        assertEquals(Color.WHITE, result.getPixel(5, 5))
        assertTrue((32 until 48).any { y -> (40 until 80).any { x -> result.getPixel(x, y) != Color.WHITE } })
        assertEquals(Color.BLACK, src.getPixel(60, 40))
    }

    @Test fun unmodified_region_does_not_remove_original_text() {
        val src = source()
        val result = TextEditProcessor.render(src, listOf(edit("CHANGE").copy(modified = false)))
        assertEquals(Color.BLACK, result.getPixel(60, 40))
        assertNotEquals(src, result)
    }

    @Test(expected = IllegalArgumentException::class)
    fun refuses_excessive_region_without_recycling_source() {
        TextEditProcessor.render(source(), listOf(edit("").copy(box = RectF(0f, 0f, 1f, 1f))))
    }
}
