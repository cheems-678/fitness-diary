package cn.wangguanwen.fitnessdiary

import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class LiquidGlassTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun glassNavBarChipsAndButtonsWorkAcrossScreens() {
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("launch-intro").assertIsDisplayed().performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("launch-intro").assertDoesNotExist()
        compose.mainClock.autoAdvance = true

        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            compose.onAllNodesWithTag("liquid-glass-nav-bar").fetchSemanticsNodes().isNotEmpty() &&
                compose.onAllNodesWithText("30 天").fetchSemanticsNodes().isNotEmpty()
        }

        // Trend glass filter chips toggle selection state
        compose.onNodeWithText("30 天").assertIsSelected()
        compose.onNodeWithText("7 天").assertIsNotSelected().performClick()
        compose.onNodeWithText("7 天").assertIsSelected()
        compose.onNodeWithText("全部").performClick()
        compose.onNodeWithText("全部").assertIsSelected()

        // Floating liquid glass nav bar switches tabs cleanly
        compose.onNodeWithTag("liquid-glass-nav-bar").assertIsDisplayed()
        compose.onNodeWithText("日记").performClick()
        compose.onNodeWithContentDescription("记今天").assertIsDisplayed()
        compose.onNodeWithText("设置").performClick()
        compose.onNodeWithText("导出完整备份").assertIsDisplayed()
        compose.onNodeWithText("从备份恢复").assertIsDisplayed()

        // Date picker glass buttons open and dismiss cleanly
        compose.onNodeWithText("趋势").performClick()
        compose.onNodeWithContentDescription("选择日期补记").performClick()
        compose.onNodeWithText("补记或查看过去的记录").assertExists()
        compose.onNodeWithText("取消").performClick()
        compose.onNodeWithText("补记或查看过去的记录").assertDoesNotExist()
    }
}
