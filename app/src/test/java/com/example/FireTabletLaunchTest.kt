package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import com.example.core.security.configureAppCheck
import com.example.core.security.installReleaseAppCheckProvider
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [28, 30], qualifiers = "w1024dp-h600dp")
class FireTabletLaunchTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app launches cleanly on api 28 and 30 landscape tablet and presents interactive ui`() {
        composeRule.waitUntil(timeoutMillis = 6_000L) {
            composeRule.onAllNodesWithTag("onboarding_screen").fetchSemanticsNodes().isNotEmpty() ||
                composeRule.onAllNodesWithTag("home_dashboard").fetchSemanticsNodes().isNotEmpty()
        }

        if (composeRule.onAllNodesWithTag("onboarding_screen").fetchSemanticsNodes().isNotEmpty()) {
            composeRule.onNodeWithText("Your receipts, organized.").assertIsDisplayed()
            composeRule.onNodeWithTag("onboarding_continue_button").assertIsDisplayed()
            composeRule.onNodeWithTag("onboarding_skip_button").assertIsDisplayed()
            composeRule.onNodeWithTag("onboarding_skip_button").performClick()
        }

        composeRule.waitUntil(timeoutMillis = 6_000L) {
            composeRule.onAllNodesWithTag("home_dashboard").fetchSemanticsNodes().isNotEmpty()
        }
        composeRule.onNodeWithTag("empty_scan_first_receipt_button").assertIsDisplayed()
    }

    @Test
    fun `configureAppCheck and release provider install do not throw on startup`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        configureAppCheck(context, null, installReleaseProvider = false)
        installReleaseAppCheckProvider(context)
    }
}
