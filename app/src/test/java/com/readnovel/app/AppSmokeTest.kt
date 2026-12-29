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
    fun deskIsStartPageAndTabsAndSettingsOpen() {
        // The app opens on 书桌; with no opened books it shows the guided empty state.
        rule.onNodeWithText("书桌上还没有书").assertIsDisplayed()
        rule.onNodeWithText("去书房导入").assertIsDisplayed()

        // 书房 still holds the empty library and the import entry points.
        rule.onNodeWithContentDescription("书房", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("只读，不打扰").assertIsDisplayed()
        rule.onNodeWithText("从一本自己的书开始").assertIsDisplayed()

        rule.onNodeWithContentDescription("书柜", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithText("还没有书柜").assertIsDisplayed()

        rule.onNodeWithContentDescription("书房", useUnmergedTree = true).performClick()
        rule.waitForIdle()
        rule.onNodeWithContentDescription("设置").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("数据与备份").assertIsDisplayed()
        rule.onNodeWithText("不声明任何权限").assertIsDisplayed()
    }
}
