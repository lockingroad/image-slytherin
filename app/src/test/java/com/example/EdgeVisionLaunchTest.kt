package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.example.data.EdgeModelCatalog
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class EdgeVisionLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun catalog_contains_all_26_unique_models() {
        val models = EdgeModelCatalog.allModels
        assertEquals(26, models.size)
        assertEquals(26, models.map { it.id }.toSet().size)
        assertEquals((1..26).toList(), models.map { it.index })
    }

    @Test
    fun home_screen_renders_and_navigates_to_detail_guide() {
        composeRule.waitForIdle()
        composeRule.onNodeWithText("端侧影像").assertIsDisplayed()
        composeRule.onNodeWithTag("model_search_input").assertIsDisplayed()
        composeRule.onNodeWithTag("model_card_blazeface").assertIsDisplayed()

        // Filter to Zero-DCE and open its detail screen
        composeRule.onNodeWithTag("model_search_input").performTextInput("Zero-DCE")
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("model_card_zero_dce").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Verify tabs and switch to Core Usage Guide tab
        composeRule.onNodeWithTag("tab_workbench").assertIsDisplayed()
        composeRule.onNodeWithTag("tab_guide").assertIsDisplayed().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("核心用法详解").performScrollTo().assertIsDisplayed()
        composeRule.onNodeWithTag("copy_code_button").performScrollTo().assertIsDisplayed()
    }
}
