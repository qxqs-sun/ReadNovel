package com.readnovel.app

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.SQLiteMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [33])
@SQLiteMode(SQLiteMode.Mode.LEGACY)
class AppSmokeTest {
    @get:Rule
    val rule = createAndroidComposeRule<MainActivity>()

    @Test
    fun emptyLibraryDeskShelvesAndSettingsOpen() {
        rule.onNodeWithText("只读，不打扰").assertIsDisplayed()
        rule.onNodeWithText("从一本自己的书开始").assertIsDisplayed()

        // Bottom navigation: 书桌 (recently opened) and 书柜 (shelves) both have friendly empty states.
        rule.onNodeWithContentDescription("书桌", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("书桌上还没有书").assertIsDisplayed()
        rule.onNodeWithContentDescription("书柜", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("还没有书柜").assertIsDisplayed()
        rule.onNodeWithContentDescription("书房", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("只读，不打扰").assertIsDisplayed()

        rule.onNodeWithContentDescription("设置").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("数据与备份").assertIsDisplayed()
        rule.onNodeWithText("不声明任何权限").assertIsDisplayed()
    }
}
