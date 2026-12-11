package cn.wangguanwen.fitnessdiary.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import kotlin.random.Random

private val MonthFormatter = DateTimeFormatter.ofPattern("yyyy-MM")
private val WeekdayHeaders = listOf("一", "二", "三", "四", "五", "六", "日")

@Composable
internal fun CardioCalendarSection(
    cardioDates: Set<String>,
    onPickDateToEdit: () -> Unit,
    today: LocalDate = LocalDate.now(),
) {
    val currentMonth = remember(today) { YearMonth.from(today) }
    var displayedMonthText by rememberSaveable { mutableStateOf(currentMonth.toString()) }
    val displayedMonth = remember(displayedMonthText, currentMonth) {
        runCatching { YearMonth.parse(displayedMonthText) }
            .getOrDefault(currentMonth)
            .let { if (it.isAfter(currentMonth)) currentMonth else it }
    }
    val monthPrefix = remember(displayedMonth) { displayedMonth.format(MonthFormatter) + "-" }
    val monthCount = remember(cardioDates, monthPrefix, today) {
        cardioDates.count { dateStr ->
            dateStr.startsWith(monthPrefix) && runCatching { !LocalDate.parse(dateStr).isAfter(today) }.getOrDefault(false)
        }
    }
    val canGoNext = displayedMonth.isBefore(currentMonth)

    Column(Modifier.fillMaxWidth().testTag("cardio-calendar-section")) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            LiquidGlassPanel(
                modifier = Modifier.weight(1f),
                tone = GlassTone.Panel,
                cornerRadius = 10.dp,
                refractionDp = 7.dp,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("有氧打卡", fontSize = 20.sp, fontFamily = Handwriting)
                    Text("每次坚持都算数", fontSize = 11.sp, color = Muted)
                }
            }
            LiquidGlassButton(
                onClick = onPickDateToEdit,
                tone = GlassTone.Clear,
                compact = true,
                modifier = Modifier.testTag("cardio-edit-button"),
            ) {
                Icon(Icons.Outlined.Edit, null, modifier = Modifier.size(15.dp))
                Spacer(Modifier.width(4.dp))
                Text("修改")
            }
        }
        Spacer(Modifier.height(12.dp))
        SketchCard {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("本月已完成有氧", fontSize = 12.sp, color = Muted)
                        Row(
                            verticalAlignment = Alignment.Bottom,
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            Text(
                                text = "$monthCount",
                                fontSize = 28.sp,
                                fontWeight = FontWeight.Bold,
                                color = Ink,
                                lineHeight = 32.sp,
                                modifier = Modifier.testTag("cardio-month-count"),
                            )
                            Text("天", fontSize = 13.sp, color = Muted, modifier = Modifier.padding(bottom = 4.dp))
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        LiquidGlassIconButton(
                            onClick = { displayedMonthText = displayedMonth.minusMonths(1).toString() },
                            tone = GlassTone.Clear,
                            size = 34.dp,
                        ) {
                            Icon(Icons.Outlined.ChevronLeft, "上个月", modifier = Modifier.size(18.dp))
                        }
                        LiquidGlassButton(
                            onClick = { if (displayedMonth != currentMonth) displayedMonthText = currentMonth.toString() },
                            tone = GlassTone.Clear,
                            compact = true,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            modifier = Modifier.testTag("cardio-month-label"),
                        ) {
                            Text(
                                text = displayedMonth.format(MonthFormatter),
                                fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                        LiquidGlassIconButton(
                            onClick = { if (canGoNext) displayedMonthText = displayedMonth.plusMonths(1).toString() },
                            enabled = canGoNext,
                            tone = GlassTone.Clear,
                            size = 34.dp,
                        ) {
                            Icon(Icons.Outlined.ChevronRight, "下个月", modifier = Modifier.size(18.dp))
                        }
                    }
                }

                // Weekday header (Mon - Sun)
                Row(
                    modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
                    horizontalArrangement = Arrangement.spacedBy(5.dp),
                ) {
                    WeekdayHeaders.forEach { day ->
                        Text(
                            text = day,
                            modifier = Modifier.weight(1f),
                            textAlign = TextAlign.Center,
                            fontSize = 12.sp,
                            color = Muted,
                        )
                    }
                }

                // Natural calendar grid
                val firstDay = displayedMonth.atDay(1)
                val leadingBlanks = firstDay.dayOfWeek.value - 1
                val daysInMonth = displayedMonth.lengthOfMonth()
                val cells = remember(displayedMonth) {
                    buildList<LocalDate?> {
                        repeat(leadingBlanks) { add(null) }
                        for (day in 1..daysInMonth) add(displayedMonth.atDay(day))
                        while (size % 7 != 0) add(null)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    cells.chunked(7).forEach { week ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                        ) {
                            week.forEach { date ->
                                if (date == null) {
                                    Spacer(Modifier.weight(1f).height(50.dp))
                                } else {
                                    val dateKey = date.toString()
                                    val checked = dateKey in cardioDates
                                    val isToday = date == today
                                    val isFuture = date.isAfter(today)
                                    CardioDayCell(
                                        date = date,
                                        checked = checked,
                                        isToday = isToday,
                                        isFuture = isFuture,
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CardioDayCell(
    date: LocalDate,
    checked: Boolean,
    isToday: Boolean,
    isFuture: Boolean,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = LocalGlassMotionEnabled.current

    // Animate crayon draw-on stroke when a day transitions to checked
    var previousChecked by remember(date) { mutableStateOf(checked) }
    val strokeProgress = remember(date) { Animatable(if (checked) 1f else 0f) }
    LaunchedEffect(checked, motionEnabled) {
        if (checked && !previousChecked && motionEnabled) {
            strokeProgress.snapTo(0f)
            strokeProgress.animateTo(1f, animationSpec = tween(240, easing = FastOutSlowInEasing))
        } else {
            strokeProgress.snapTo(if (checked) 1f else 0f)
        }
        previousChecked = checked
    }

    val dayText = date.dayOfMonth.toString()

    Box(
        modifier = modifier
            .height(50.dp)
            .testTag("cardio-day-$date")
            .semantics {
                contentDescription = "$date，${if (checked) "已做有氧" else "未做有氧"}${if (isToday) "，今天" else ""}"
                stateDescription = if (checked) "已打卡" else "未打卡"
            }
            .drawWithCache {
                val radius = 11.dp.toPx()
                val strokeWidth = 1.dp.toPx()
                val glassFill = Brush.verticalGradient(
                    0f to Color(0x96FBF8F1),
                    0.5f to Color(0x6CF5F0E6),
                    1f to Color(0x82EAE2D3),
                )
                val glassRim = Brush.linearGradient(
                    0f to Color.White.copy(alpha = .92f),
                    0.5f to Color(0x55B8AFA0),
                    1f to Color.White.copy(alpha = .70f),
                    start = Offset.Zero,
                    end = Offset(size.width, size.height),
                )
                onDrawBehind {
                    if (checked) {
                        drawRoundRect(
                            brush = glassFill,
                            cornerRadius = CornerRadius(radius, radius),
                        )
                        drawRoundRect(
                            brush = glassRim,
                            topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                            size = Size(size.width - strokeWidth, size.height - strokeWidth),
                            cornerRadius = CornerRadius((radius - strokeWidth / 2f).coerceAtLeast(0f)),
                            style = Stroke(strokeWidth),
                        )
                        drawRoundRect(
                            color = Ink.copy(alpha = .16f),
                            topLeft = Offset(0.5.dp.toPx(), 0.5.dp.toPx()),
                            size = Size(size.width - 1.dp.toPx(), size.height - 1.dp.toPx()),
                            cornerRadius = CornerRadius((radius - 0.5.dp.toPx()).coerceAtLeast(0f)),
                            style = Stroke(0.6.dp.toPx()),
                        )
                    }
                }
            },
    ) {
        if (checked) {
            Text(
                text = dayText,
                fontSize = 11.sp,
                lineHeight = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = Ink,
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 4.dp),
            )
            CrayonCheckmark(
                seed = date.toEpochDay(),
                progress = { strokeProgress.value },
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = if (isToday) 7.dp else 5.dp)
                    .size(width = 26.dp, height = 21.dp),
            )
        } else {
            Text(
                text = dayText,
                fontSize = 14.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Medium,
                color = if (isFuture) Ink.copy(alpha = .50f) else Ink,
                modifier = Modifier.align(Alignment.Center),
            )
        }

        if (isToday) {
            TodayPencilUnderline(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 3.dp)
                    .size(width = 16.dp, height = 3.dp),
            )
        }
    }
}

@Composable
private fun TodayPencilUnderline(modifier: Modifier) {
    Canvas(modifier) {
        val y = size.height * 0.55f
        val line = Path().apply {
            moveTo(0f, y + 0.3.dp.toPx())
            quadraticTo(size.width * 0.48f, y - 0.6.dp.toPx(), size.width, y + 0.1.dp.toPx())
        }
        drawPath(line, Ink.copy(alpha = .85f), style = Stroke(1.8.dp.toPx(), cap = StrokeCap.Round))
    }
}

private data class CrayonGrain(
    val t: Float,
    val offsetX: Float,
    val offsetY: Float,
    val radiusFactor: Float,
    val alpha: Float,
)

/**
 * Hand-sketched crayon/graphite checkmark with deterministic per-day organic variation,
 * variable pencil pressure, secondary dry-brush overstroke, and paper-tooth grain specks.
 */
@Composable
private fun CrayonCheckmark(
    seed: Long,
    progress: () -> Float,
    modifier: Modifier = Modifier,
) {
    Box(modifier.drawWithCache {
        val rng = Random(seed * 7919L + 31L)
        fun jitter(low: Float, high: Float) = low + rng.nextFloat() * (high - low)

        val w = size.width
        val h = size.height
        val x0 = w * (0.12f + jitter(-0.03f, 0.03f))
        val y0 = h * (0.48f + jitter(-0.05f, 0.05f))
        val x1 = w * (0.39f + jitter(-0.03f, 0.03f))
        val y1 = h * (0.82f + jitter(-0.04f, 0.03f))
        val x2 = w * (0.90f + jitter(-0.03f, 0.03f))
        val y2 = h * (0.14f + jitter(-0.04f, 0.05f))

        val cx1 = x0 + (x1 - x0) * 0.45f + w * jitter(-0.05f, 0.03f)
        val cy1 = y0 + (y1 - y0) * 0.65f + h * jitter(-0.02f, 0.05f)
        val cx2 = x1 + (x2 - x1) * 0.40f + w * jitter(-0.05f, 0.04f)
        val cy2 = y1 + (y2 - y1) * 0.34f + h * jitter(0.03f, 0.08f)

        val mainPath = Path().apply {
            moveTo(x0, y0)
            quadraticTo(cx1, cy1, x1, y1)
            quadraticTo(cx2, cy2, x2, y2)
        }
        val secondaryPath = Path().apply {
            val ox = 0.65.dp.toPx() * jitter(0.6f, 1.3f)
            val oy = -0.55.dp.toPx() * jitter(0.6f, 1.3f)
            moveTo(x0 + ox * 0.7f, y0 + oy)
            quadraticTo(cx1 + ox, cy1 + oy * 0.5f, x1 + ox * 0.6f, y1 + oy * 0.8f)
            quadraticTo(cx2 - ox * 0.5f, cy2 + oy, x2 - ox * 0.4f, y2 + oy * 0.7f)
        }

        val measure = PathMeasure().apply { setPath(mainPath, false) }
        val totalLen = measure.length.coerceAtLeast(1f)
        val segments = 24
        val samplePoints = Array(segments + 1) { index ->
            val t = index.toFloat() / segments
            val p = measure.getPosition(totalLen * t)
            // Micro hand tremor perpendicular to ideal curve
            val wobble = if (index == 0 || index == segments) 0f else 0.38.dp.toPx()
            Offset(p.x + jitter(-wobble, wobble), p.y + jitter(-wobble, wobble))
        }
        val segmentWidths = FloatArray(segments) { index ->
            val t = index.toFloat() / segments
            // Heavier pencil pressure entering and turning the corner, lighter flicked exit
            val pressure = when {
                t < 0.15f -> 0.85f + (t / 0.15f) * 0.25f
                t < 0.42f -> 1.12f
                else -> 1.10f - ((t - 0.42f) / 0.58f) * 0.52f
            }
            (2.55.dp.toPx() * pressure * jitter(0.92f, 1.08f))
        }
        val grains = List(20) {
            CrayonGrain(
                t = rng.nextFloat(),
                offsetX = jitter(-1.45f, 1.45f).dp.toPx(),
                offsetY = jitter(-1.45f, 1.45f).dp.toPx(),
                radiusFactor = jitter(0.45f, 0.95f).dp.toPx(),
                alpha = jitter(0.18f, 0.48f),
            )
        }

        val haloStroke = Stroke(4.2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val dryStroke = Stroke(1.35.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        val secondaryMeasure = PathMeasure().apply { setPath(secondaryPath, false) }
        val revealedMain = Path()
        val revealedSecondary = Path()

        onDrawBehind {
            val fraction = progress().coerceIn(0f, 1f)
            if (fraction <= 0.001f) return@onDrawBehind

            // Subtle warm paper under-halo so charcoal reads sharply over dark sketch lines
            revealedMain.reset()
            if (measure.getSegment(0f, totalLen * fraction, revealedMain, true)) {
                drawPath(revealedMain, Paper.copy(alpha = .58f), style = haloStroke)
            }

            // Secondary offset wax/graphite stroke for hand-drawn double grain
            revealedSecondary.reset()
            if (secondaryMeasure.getSegment(0f, secondaryMeasure.length * fraction, revealedSecondary, true)) {
                drawPath(revealedSecondary, Ink.copy(alpha = .34f), style = dryStroke)
            }

            // Variable-pressure hand-sketched core segments
            val drawnSegments = (segments * fraction).toInt().coerceIn(0, segments)
            for (i in 0 until drawnSegments) {
                val segAlpha = if (i % 5 == 0) 0.76f else 0.90f
                drawLine(
                    color = Ink.copy(alpha = segAlpha),
                    start = samplePoints[i],
                    end = samplePoints[i + 1],
                    strokeWidth = segmentWidths[i],
                    cap = StrokeCap.Round,
                )
            }
            if (drawnSegments < segments) {
                val segFrac = segments * fraction - drawnSegments
                if (segFrac > 0.01f) {
                    val start = samplePoints[drawnSegments]
                    val end = samplePoints[drawnSegments + 1]
                    val partialEnd = Offset(
                        start.x + (end.x - start.x) * segFrac,
                        start.y + (end.y - start.y) * segFrac,
                    )
                    drawLine(
                        color = Ink.copy(alpha = 0.88f),
                        start = start,
                        end = partialEnd,
                        strokeWidth = segmentWidths[drawnSegments],
                        cap = StrokeCap.Round,
                    )
                }
            }

            // Dry crayon / pencil paper-tooth texture specks along revealed portion
            for (grain in grains) {
                if (grain.t <= fraction) {
                    val base = measure.getPosition(totalLen * grain.t)
                    drawCircle(
                        color = Ink.copy(alpha = grain.alpha),
                        radius = grain.radiusFactor,
                        center = Offset(base.x + grain.offsetX, base.y + grain.offsetY),
                    )
                }
            }
        }
    })
}
