package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `read app name from context`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Reverse Lab", appName)
    }

    @Test
    fun `launch dashboard and navigate to settings via drawer`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("dashboard_open_apk_button").assertIsDisplayed()
        composeRule.onNodeWithTag("open_drawer_button").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("drawer_nav_settings").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("Workstation Settings").assertIsDisplayed()
    }

    @Test
    fun `navigate to code search and rebuild workspace via bottom navigation`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("bottom_nav_search").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No Active Workspace").assertIsDisplayed()

        composeRule.onNodeWithTag("bottom_nav_rebuild").performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("No APK Workspace Active").assertIsDisplayed()
    }
}
