package cn.wangguanwen.fitnessdiary

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertTrue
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
import java.time.YearMonth
import java.time.format.DateTimeFormatter

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "zh-rCN-w411dp-h891dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class CardioCalendarTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    @Test fun cardioCalendarDayCellsAreDisplayOnlyAndEditButtonOpensDatePickerToEditor() {
        compose.mainClock.autoAdvance = false
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("launch-intro").assertIsDisplayed().performTouchInput { click() }
        compose.mainClock.advanceTimeByFrame()
        compose.onNodeWithTag("launch-intro").assertDoesNotExist()
        compose.mainClock.autoAdvance = true

        val today = LocalDate.now()
        val currentMonth = YearMonth.from(today)
        val model = ViewModelProvider(compose.activity)[DiaryViewModel::class.java]
        val seededDays = buildList {
            for (day in 1..today.dayOfMonth) {
                if (day % 2 == 1 || day == today.dayOfMonth) {
                    add(currentMonth.atDay(day).toString())
                }
            }
        }
        runBlocking(Dispatchers.IO) {
            model.repository.database.diaryDao().removeAllEntries()
            model.repository.database.diaryDao().removeAllCardioDays()
            seededDays.forEach { model.repository.toggleCardio(it, today) }
        }

        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            model.loaded && model.cardioDates.size == seededDays.size
        }

        val list = compose.onNode(hasScrollAction())
        list.performScrollToNode(hasTestTag("cardio-calendar-section"))
        compose.onNodeWithTag("cardio-month-count").assertTextEquals("${seededDays.size}")
        compose.onNodeWithTag("cardio-day-$today").assert(hasStateDescription("已打卡"))
        compose.onNodeWithTag("cardio-edit-button").assertIsDisplayed()

        // Capture rendered cardio calendar preview
        capture("有氧打卡")

        // Calendar day cells must be purely non-clickable to avoid accidental triggers
        compose.onNodeWithTag("cardio-day-$today").assert(hasClickAction().not())
        compose.onNodeWithTag("cardio-day-$today").performTouchInput { click() }
        compose.onNodeWithText("每日记录").assertDoesNotExist()
        assertTrue(today.toString() in model.cardioDates)

        // Clicking "修改" opens date picker -> confirming enters editor with cardio state loaded
        compose.onNodeWithTag("cardio-edit-button").performClick()
        compose.onNodeWithText("补记或查看过去的记录").assertExists()
        compose.onNodeWithText("记录这一天").performClick()
        compose.onNodeWithText("每日记录").assertIsDisplayed()
        compose.onNodeWithText("今天是否完成有氧？").assertIsDisplayed()
        compose.onNodeWithTag("editor-cardio-yes").assertIsSelected()
        compose.onNodeWithTag("editor-cardio-no").assertIsNotSelected()

        // Changing cardio marks editor dirty; saving updates the calendar
        compose.onNodeWithTag("editor-cardio-no").performClick()
        compose.onNodeWithContentDescription("返回").performClick()
        compose.onNodeWithText("保留这次修改？").assertIsDisplayed()
        compose.onNodeWithText("继续编辑").performClick()
        compose.onNodeWithText("保存").performClick()

        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            model.editor == null && today.toString() !in model.cardioDates
        }
        compose.onNodeWithTag("cardio-day-$today").assert(hasStateDescription("未打卡"))
        compose.onNodeWithTag("cardio-month-count").assertTextEquals("${seededDays.size - 1}")

        // Re-open via "修改" -> "记录这一天" and save cardio-only without creating a blank diary entry
        compose.onNodeWithTag("cardio-edit-button").performClick()
        compose.onNodeWithText("记录这一天").performClick()
        compose.onNodeWithText("今天是否完成有氧？").assertIsDisplayed()
        compose.onNodeWithTag("editor-cardio-no").assertIsSelected()
        compose.onNodeWithTag("editor-cardio-yes").performClick()
        compose.onNodeWithText("保存").performClick()

        compose.waitUntil(10_000) {
            shadowOf(Looper.getMainLooper()).idle()
            model.editor == null && today.toString() in model.cardioDates
        }
        compose.onNodeWithTag("cardio-day-$today").assert(hasStateDescription("已打卡"))
        compose.onNodeWithTag("cardio-month-count").assertTextEquals("${seededDays.size}")
        assertTrue(model.records.isEmpty())

        // Month navigation: previous month enabled, next month disabled on current month
        val formatter = DateTimeFormatter.ofPattern("yyyy-MM")
        compose.onNodeWithContentDescription("下个月").assertIsNotEnabled()
        compose.onNodeWithContentDescription("上个月").performClick()
        compose.onNodeWithTag("cardio-month-label").assertTextEquals(currentMonth.minusMonths(1).format(formatter))
        compose.onNodeWithContentDescription("下个月").assertIsEnabled().performClick()
        compose.onNodeWithTag("cardio-month-label").assertTextEquals(currentMonth.format(formatter))
        compose.onNodeWithContentDescription("下个月").assertIsNotEnabled()
    }

    private fun capture(name: String) {
        val output = File(System.getProperty("fitness.preview.dir"), "$name.png")
        output.parentFile!!.mkdirs()
        val bitmap = compose.runOnIdle {
            val root = compose.activity.window.decorView
            check(root.width > 0 && root.height > 0)
            Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888).also {
                root.draw(Canvas(it))
            }
        }
        output.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        bitmap.recycle()
        check(output.length() > 10_000) { "界面截图为空" }
    }
}
