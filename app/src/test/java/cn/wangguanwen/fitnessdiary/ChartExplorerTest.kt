package cn.wangguanwen.fitnessdiary

import android.content.pm.ActivityInfo
import android.graphics.Bitmap
import android.graphics.Canvas
import android.net.Uri
import android.os.Looper
import android.view.View
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModelProvider
import cn.wangguanwen.fitnessdiary.ui.DisplayedChartViewport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
@Config(sdk = [34], qualifiers = "zh-rCN-w891dp-h411dp-land-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ChartExplorerTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()
    private val plot get() = compose.onNodeWithTag("weight-plot")
    private fun viewport() = plot.fetchSemanticsNode().config[DisplayedChartViewport]

    @Test fun tapAndOpenDailyRecordPreserveBothZoomedAxes() {
        val model = ViewModelProvider(compose.activity)[DiaryViewModel::class.java]
        val today = LocalDate.now()
        val selected = today.minusDays(14)
        val cache = compose.activity.cacheDir
        runBlocking(Dispatchers.IO) {
            model.repository.database.diaryDao().removeAllEntries()
            val source = File.createTempFile("chart-sample-", ".png", cache)
            val bitmap = Bitmap.createBitmap(24, 24, Bitmap.Config.ARGB_8888)
            bitmap.eraseColor(0xff746c60.toInt())
            source.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
            bitmap.recycle()
            val photo = model.repository.importPhoto(Uri.fromFile(source))
            listOf(28L to 8000, 20L to 7945, 14L to 7900, 7L to 7838, 0L to 7800).forEach { (days, weight) ->
                val date = today.minusDays(days)
                model.repository.save(date.toString(), weight, "示例记录：${date.dayOfMonth} 日的训练。",
                    if (date == selected) listOf(photo) else emptyList())
            }
        }
        compose.waitUntil(15_000) { shadowOf(Looper.getMainLooper()).idle(); model.records.size == 5 }
        val chart = hasContentDescription("展开大图")
        compose.onNode(hasScrollAction()).performScrollToNode(chart)
        assertGestureOnlyControls()
        compose.onNode(chart).performClick()
        compose.onNodeWithText("体重曲线").assertIsDisplayed()
        compose.onNodeWithTag("trend-atmosphere").assertDoesNotExist()
        assertGestureOnlyControls()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE, compose.activity.requestedOrientation)
        val initial = viewport()

        spreadFingers()
        val pinched = viewport()
        assertNotEquals(initial.dates, pinched.dates)
        assertNotEquals(initial.weights, pinched.weights)
        plot.performTouchInput { swipe(center, center - Offset(width * .14f, 0f)) }
        val beforeSelection = viewport()
        assertNotEquals(pinched.dates, beforeSelection.dates)

        fun tapPoint(date: LocalDate, kilograms: Double, displayed: String) {
            val range = viewport()
            check(date.toEpochDay().toDouble() in range.dates && kilograms in range.weights)
            plot.performTouchInput {
                val left = 62.dp.toPx()
                val right = width - 9.dp.toPx()
                val top = 12.dp.toPx()
                val bottom = height - 27.dp.toPx()
                click(Offset(
                    left + range.dates.fraction(date.toEpochDay().toDouble()).toFloat() * (right - left),
                    bottom - range.weights.fraction(kilograms).toFloat() * (bottom - top),
                ))
            }
            compose.onNodeWithText("体重曲线").assertIsDisplayed()
            compose.onNodeWithText("$date  $displayed kg").assertIsDisplayed()
            compose.onNodeWithContentDescription("选中 $displayed kg", substring = true).assertExists()
            compose.onNodeWithText("进入当日记录").assertIsDisplayed()
            assertEquals(range, viewport())
        }
        tapPoint(today.minusDays(7), 78.38, "78.38")
        tapPoint(selected, 79.0, "79.00")
        capture("横屏曲线") { compose.activity.window.decorView }
        compose.onNodeWithText("进入当日记录").performClick()
        compose.onNodeWithText("记录详情").assertIsDisplayed()
        compose.onNodeWithText("79.00 kg").assertIsDisplayed()
        compose.onNodeWithText("示例记录：${selected.dayOfMonth} 日的训练。").assertIsDisplayed()
        capture("当日记录") { compose.activity.window.decorView }
        compose.onNodeWithContentDescription("第 1 张照片").performScrollTo().performClick()
        compose.onNodeWithContentDescription("关闭照片").assertIsDisplayed().performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        assertEquals(beforeSelection, viewport())
        compose.onNodeWithText("$selected  79.00 kg").assertIsDisplayed()

        compose.activityRule.scenario.recreate()
        compose.onNodeWithText("体重曲线").assertIsDisplayed()
        assertEquals(beforeSelection, viewport())
        compose.onNodeWithText("$selected  79.00 kg").assertIsDisplayed()

        compose.onNodeWithContentDescription("缩放轴：双轴").performClick()
        compose.onNodeWithText("体重").performClick()
        val beforeWeightZoom = viewport()
        spreadFingers()
        assertEquals(beforeWeightZoom.dates, viewport().dates)
        assertNotEquals(beforeWeightZoom.weights, viewport().weights)
        compose.onNodeWithContentDescription("重置曲线").performClick()
        assertEquals(initial, viewport())

        compose.onNodeWithText("进入当日记录").performClick()
        compose.onNodeWithText("编辑").performClick()
        compose.onNodeWithText("每日记录").assertIsDisplayed()
        assertEquals(ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED, compose.activity.requestedOrientation)
        compose.onAllNodes(hasSetTextAction())[0].assertTextContains("79.00")
    }

    private fun assertGestureOnlyControls() {
        compose.onNodeWithContentDescription("图表高度", substring = true).assertDoesNotExist()
        compose.onNodeWithContentDescription("放大曲线").assertDoesNotExist()
        compose.onNodeWithContentDescription("缩小曲线").assertDoesNotExist()
    }

    private fun spreadFingers() {
        plot.performTouchInput {
            pinch(
                start0 = center - Offset(width * .12f, height * .12f),
                end0 = center - Offset(width * .26f, height * .26f),
                start1 = center + Offset(width * .12f, height * .12f),
                end1 = center + Offset(width * .26f, height * .26f),
            )
        }
    }

    private fun capture(name: String, root: () -> View) {
        val output = File(System.getProperty("fitness.preview.dir"), "$name.png")
        output.parentFile!!.mkdirs()
        val bitmap = compose.runOnIdle {
            root().let { view -> Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888).also { view.draw(Canvas(it)) } }
        }
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
    }
}
