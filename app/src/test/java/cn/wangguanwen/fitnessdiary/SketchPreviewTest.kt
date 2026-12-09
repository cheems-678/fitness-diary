package cn.wangguanwen.fitnessdiary

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import android.provider.Settings
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.annotation.LooperMode
import java.io.File
import java.time.LocalDate

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class SketchPreviewTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun renderFourScreensAndVerifyDraftAndDatePicker() {
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeBy(1_700)
        compose.onNodeWithTag("launch-intro").assertIsDisplayed()
        capture("启动画面")
        compose.mainClock.advanceTimeBy(1_150)
        compose.onNodeWithTag("launch-intro").assertExists()
        compose.mainClock.advanceTimeBy(250)
        compose.onNodeWithTag("launch-intro").assertDoesNotExist()
        val model = ViewModelProvider(compose.activity)[DiaryViewModel::class.java]
        runBlocking(Dispatchers.IO) {
            // Start with a single synthetic series, even when the test sandbox is reused.
            model.repository.database.diaryDao().removeAllEntries()
            val weights = listOf(6640, 6605, 6612, 6585, 6562, 6570, 6545, 6530, 6538, 6514, 6525)
            weights.forEachIndexed { index, weight -> model.repository.save(LocalDate.now().minusDays((weights.lastIndex - index).toLong()).toString(), weight,
                if (index == weights.lastIndex) "示例记录：今天练得很认真。\n慢慢记录，慢慢看见自己的变化。" else "示例记录：保持自己的节奏。", emptyList()) }
        }
        val today = LocalDate.now().toString()
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            model.records.any { it.entry.date == today && it.entry.weightHundredths == 6525 }
        }
        settle()
        compose.onNodeWithText("一点一滴，看见自己的变化").assertDoesNotExist()
        compose.onNodeWithText("圆点为实际记录", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("体重变化曲线：", substring = true).assertExists()
        val atmosphere = compose.onNodeWithTag("trend-atmosphere")
        atmosphere.assertExists()
        capture("趋势")
        repeat(40) { frame ->
            capture("风尘帧/${frame.toString().padStart(2, '0')}", halfSize = true)
            if (frame == 20) capture("趋势-风尘")
            compose.mainClock.advanceTimeBy(125)
        }
        try {
            setAnimationScale(0f)
            atmosphere.assertDoesNotExist()
            capture("趋势-静态")
        } finally {
            setAnimationScale(1f)
        }
        atmosphere.assertExists()
        compose.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        settle()
        atmosphere.assertDoesNotExist()
        compose.activityRule.scenario.moveToState(Lifecycle.State.RESUMED)
        settle()
        atmosphere.assertExists()

        compose.mainClock.autoAdvance = true
        val plot = compose.onNodeWithTag("weight-plot").performScrollTo()
        fun plotRange() = plot.fetchSemanticsNode().config[SemanticsProperties.StateDescription]
        fun scrollPosition() = compose.onNode(hasScrollAction()).fetchSemanticsNode()
            .config[SemanticsProperties.VerticalScrollAxisRange].value()
        val rangeBefore = plotRange()
        val scrollBefore = scrollPosition()
        plot.performTouchInput { swipe(center, center - Offset(0f, height * .40f)) }
        check(scrollPosition() > scrollBefore)
        check(plotRange() == rangeBefore)
        plot.performTouchInput {
            pinch(
                start0 = center - Offset(width * .14f, height * .10f),
                end0 = center - Offset(width * .28f, height * .23f),
                start1 = center + Offset(width * .14f, height * .10f),
                end1 = center + Offset(width * .28f, height * .23f),
            )
        }
        val zoomedRange = plotRange()
        check(zoomedRange != rangeBefore)
        plot.performTouchInput { swipe(center, center - Offset(width * .20f, 0f)) }
        check(plotRange() != zoomedRange)
        compose.onNodeWithText("日记").performClick(); settle(); capture("日记")
        atmosphere.assertDoesNotExist()
        compose.onNodeWithContentDescription("记今天").performClick(); settle(); capture("编辑")
        compose.onNodeWithText("添加后会保存一份照片副本", substring = true).assertDoesNotExist()
        compose.onNodeWithText("体重、感想和照片至少填写一项", substring = true).assertDoesNotExist()
        compose.onAllNodes(hasSetTextAction())[1].performTextInput(" 继续坚持。")
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("继续编辑").performClick(); settle()
        compose.onAllNodes(hasSetTextAction())[1].assertTextContains("继续坚持。", substring = true)
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("放弃修改").performClick(); settle()
        compose.onNodeWithText("设置").performClick(); settle(); capture("设置")
        compose.onNodeWithText("导出完整备份").assertIsDisplayed()
        compose.onNodeWithText("日记").performClick(); settle()
        compose.onNodeWithContentDescription("选择日期补记").performClick()
        compose.onNodeWithText("补记或查看过去的记录").assertExists()
        compose.onNodeWithText("记录这一天").performClick(); settle()
        compose.onAllNodes(hasSetTextAction())[0].assertTextContains("65.25")
    }

    private fun settle() { compose.mainClock.advanceTimeBy(600); shadowOf(Looper.getMainLooper()).idle(); compose.waitForIdle() }

    private fun setAnimationScale(scale: Float) {
        compose.runOnIdle {
            val settings = compose.activity.contentResolver
            check(Settings.Global.putFloat(settings, Settings.Global.ANIMATOR_DURATION_SCALE, scale))
        }
        shadowOf(Looper.getMainLooper()).idle()
        settle()
    }

    private fun capture(name: String, halfSize: Boolean = false) {
        val output = File(System.getProperty("fitness.preview.dir"), "$name.png")
        output.parentFile!!.mkdirs()
        val bitmap = compose.runOnIdle {
            val root = compose.activity.window.decorView
            check(root.width > 0 && root.height > 0)
            val scale = if (halfSize) .5f else 1f
            Bitmap.createBitmap((root.width * scale).toInt(), (root.height * scale).toInt(), Bitmap.Config.ARGB_8888).also {
                val canvas = Canvas(it)
                canvas.scale(scale, scale)
                root.draw(canvas)
            }
        }
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        check(output.length() > 10_000) { "界面截图为空" }
    }
}
