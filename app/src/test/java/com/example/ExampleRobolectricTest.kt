package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w411dp-h915dp-xxhdpi")
class ExampleRobolectricTest {

    @get:Rule
    val composeTestRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun appNameMatchesToolkitBrand() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        assertEquals("IL2CPP Toolkit", context.getString(R.string.app_name))
    }

    @Test
    fun twoPrimaryDestinationsNavigateAndSettingsOpens() {
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dumper_screen").assertIsDisplayed()
        composeTestRule.onNodeWithTag("pick_binary_button").assertIsDisplayed()
        composeTestRule.onNodeWithTag("dumper_screen")
            .performScrollToNode(hasTestTag("pick_metadata_button"))
        composeTestRule.onNodeWithTag("pick_metadata_button").assertIsDisplayed()

        // Switch to Static Analyzer
        composeTestRule.onNodeWithTag("nav_analyzer").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("analyzer_screen").assertIsDisplayed()

        // Open Settings dialog
        composeTestRule.onNodeWithTag("settings_button").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithText("Engine & Analysis Settings").assertIsDisplayed()
        composeTestRule.onNodeWithTag("settings_close_button").performClick()
        composeTestRule.waitForIdle()

        // Return to Metadata Dumper
        composeTestRule.onNodeWithTag("nav_dumper").performClick()
        composeTestRule.waitForIdle()
        composeTestRule.onNodeWithTag("dumper_screen").assertIsDisplayed()
    }
}
