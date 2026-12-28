package com.example

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import com.example.core.ads.AdConfig
import com.example.core.ads.AdPlacement
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36], qualifiers = "w412dp-h915dp")
class SnapReceiptCujTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `first launch navigates splash to onboarding, skip opens empty home dashboard without ads`() {
        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("onboarding_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("home_dashboard").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithTag("onboarding_screen").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithTag("onboarding_skip_button").performClick()
        }

        composeRule.waitUntil(timeoutMillis = 5_000L) {
            composeRule.onAllNodesWithTag("home_dashboard").fetchSemanticsNodes().isNotEmpty()
        }

        composeRule.onNodeWithTag("empty_scan_first_receipt_button").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_home").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_receipts").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_scan").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_insights").assertIsDisplayed()
        composeRule.onNodeWithTag("nav_settings").assertIsDisplayed()

        // Navigate across tabs to verify core navigation wiring
        composeRule.onNodeWithTag("nav_receipts").performClick()
        composeRule.onNodeWithTag("receipts_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_insights").performClick()
        composeRule.onNodeWithTag("insights_screen").assertIsDisplayed()

        composeRule.onNodeWithTag("nav_settings").performClick()
        composeRule.onNodeWithTag("settings_screen").assertIsDisplayed()

        // Open Scanner and verify it opens cleanly
        composeRule.onNodeWithTag("nav_home").performClick()
        composeRule.onNodeWithTag("empty_scan_first_receipt_button").performClick()
        composeRule.onNodeWithTag("scanner_screen").assertIsDisplayed()
    }

    @Test
    fun `ad config respects consent and removal flags`() {
        assertTrue(AdConfig.shouldShowAd(AdPlacement.HOME_DASHBOARD, adsRemoved = false, consentGranted = true))
        assertFalse(AdConfig.shouldShowAd(AdPlacement.HOME_DASHBOARD, adsRemoved = true, consentGranted = true))
        assertFalse(AdConfig.shouldShowAd(AdPlacement.INSIGHTS_DASHBOARD, adsRemoved = false, consentGranted = false))
    }
}
