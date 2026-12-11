package cn.wangguanwen.fitnessdiary.ui

import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateCentroid
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.SemanticsPropertyKey
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.wangguanwen.fitnessdiary.data.DiaryEntry
import cn.wangguanwen.fitnessdiary.data.WeightFormat
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.floor

private val TrendPlotHeight = 220.dp
internal val DisplayedChartViewport = SemanticsPropertyKey<ChartViewport>("DisplayedChartViewport")

@Composable
internal fun WeightChart(
    entries: List<DiaryEntry>,
    view: ChartView,
    onViewChange: ((ChartView) -> ChartView) -> Unit,
    expanded: Boolean,
    onExpand: () -> Unit,
    onOpenRecord: (String) -> Unit,
    modifier: Modifier = Modifier,
    onBack: (() -> Unit)? = null,
) {
    val data = remember(entries) { ChartData(entries) }
    val bounds = data.bounds
    val viewport = view.viewport?.let { saved -> bounds?.let(saved::constrainedTo) } ?: bounds
    val selected = remember(data, view.selectedDate) {
        entries.find { it.date == view.selectedDate } ?: entries.lastOrNull()
    }
    fun select(date: String) {
        onViewChange { it.copy(selectedDate = date) }
    }
    var axesMenu by remember { mutableStateOf(false) }

    LiquidGlassPanel(
        modifier = modifier.fillMaxWidth(),
        tone = GlassTone.ChartPanel,
        cornerRadius = if (expanded) 10.dp else 12.dp,
        refractionDp = if (expanded) 7.dp else 8.dp,
    ) {
        if (expanded) {
            Column(
                Modifier.fillMaxSize().padding(horizontal = 8.dp, vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (onBack != null) {
                        LiquidGlassIconButton(onClick = onBack, tone = GlassTone.Clear, size = 28.dp) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, "返回", modifier = Modifier.size(16.dp))
                        }
                    }
                    Text("体重曲线", color = Ink, fontSize = 14.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    Text(
                        selected?.let { "${it.date}  ${WeightFormat.display(it.weightHundredths!!)} kg" }
                            ?: "这个时段还没有体重记录",
                        Modifier.weight(1f),
                        color = Ink,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (selected != null) {
                        LiquidGlassButton(
                            onClick = { onOpenRecord(selected.date) },
                            tone = GlassTone.Primary,
                            mini = true,
                        ) { Text("进入当日记录") }
                    }
                    if (viewport != null && bounds != null) {
                        Box {
                            LiquidGlassButton(
                                onClick = { axesMenu = true },
                                tone = GlassTone.Clear,
                                mini = true,
                                modifier = Modifier.semantics {
                                    contentDescription = "缩放轴：${view.axes.label}"
                                },
                            ) { Text(view.axes.label) }
                            DropdownMenu(expanded = axesMenu, onDismissRequest = { axesMenu = false }, containerColor = Paper) {
                                ChartAxes.entries.forEach { axes ->
                                    DropdownMenuItem(text = { Text(axes.label) }, onClick = {
                                        onViewChange { it.copy(axes = axes) }
                                        axesMenu = false
                                    })
                                }
                            }
                        }
                        LiquidGlassIconButton(
                            onClick = { onViewChange { it.copy(viewport = null) } },
                            tone = GlassTone.Clear,
                            size = 28.dp,
                        ) { Icon(Icons.Outlined.RestartAlt, "重置曲线", modifier = Modifier.size(16.dp)) }
                    }
                }
                if (viewport == null || bounds == null) {
                    Box(Modifier.fillMaxWidth().weight(1f), contentAlignment = Alignment.Center) {
                        Text("记录体重后，这里会出现变化曲线", color = Muted, fontSize = 12.sp)
                    }
                } else {
                    ChartPlot(
                        data, bounds, viewport, view.axes, view.selectedDate, expanded = true,
                        onViewChange = onViewChange, onSelect = ::select, onOpenRecord = onOpenRecord,
                        modifier = Modifier.fillMaxWidth().weight(1f),
                    )
                }
            }
        } else {
            Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(selected?.let { "${it.date}  ${WeightFormat.display(it.weightHundredths!!)} kg" }
                        ?: "这个时段还没有体重记录", Modifier.weight(1f), color = Ink, fontSize = 13.sp,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    LiquidGlassIconButton(onClick = onExpand, tone = GlassTone.Clear, size = 38.dp) {
                        Icon(Icons.Outlined.Fullscreen, "展开大图", modifier = Modifier.size(20.dp))
                    }
                }

                if (viewport == null || bounds == null) {
                    Box(Modifier.fillMaxWidth().height(TrendPlotHeight), contentAlignment = Alignment.Center) {
                        Text("记录体重后，这里会出现变化曲线", color = Muted, fontSize = 12.sp)
                    }
                } else {
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box {
                            LiquidGlassButton(
                                onClick = { axesMenu = true },
                                tone = GlassTone.Clear,
                                compact = true,
                                modifier = Modifier.semantics {
                                    contentDescription = "缩放轴：${view.axes.label}"
                                },
                            ) { Text(view.axes.label) }
                            DropdownMenu(expanded = axesMenu, onDismissRequest = { axesMenu = false }, containerColor = Paper) {
                                ChartAxes.entries.forEach { axes ->
                                    DropdownMenuItem(text = { Text(axes.label) }, onClick = {
                                        onViewChange { it.copy(axes = axes) }
                                        axesMenu = false
                                    })
                                }
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        LiquidGlassIconButton(
                            onClick = { onViewChange { it.copy(viewport = null) } },
                            tone = GlassTone.Clear,
                            size = 38.dp,
                        ) { Icon(Icons.Outlined.RestartAlt, "重置曲线", modifier = Modifier.size(20.dp)) }
                    }
                    ChartPlot(data, bounds, viewport, view.axes, view.selectedDate, expanded = false,
                        onViewChange = onViewChange, onSelect = ::select, onOpenRecord = onOpenRecord,
                        modifier = Modifier.fillMaxWidth().height(TrendPlotHeight))
                }
            }
        }
    }
}

@Composable
private fun ChartPlot(
    data: ChartData, bounds: ChartViewport, viewport: ChartViewport, axes: ChartAxes,
    selectedDate: String?, expanded: Boolean, onViewChange: ((ChartView) -> ChartView) -> Unit,
    onSelect: (String) -> Unit, onOpenRecord: (String) -> Unit, modifier: Modifier,
) {
    val currentViewport by rememberUpdatedState(viewport)
    val currentAxes by rememberUpdatedState(axes)
    val updateView by rememberUpdatedState(onViewChange)
    val select by rememberUpdatedState(onSelect)
    val density = LocalDensity.current
    val textSize = with(density) { 11.sp.toPx() }
    val labels = remember(textSize) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ink.toArgb()
            this.textSize = textSize
        }
    }
    val visible = data.visible(viewport)
    val selectedIndex = visible.indexOfFirst { data.entries[it].date == selectedDate }
    val selected = visible.getOrNull(selectedIndex)
    val selectedWeight = selected?.let { WeightFormat.display(data.entries[it].weightHundredths!!) + " kg" }
    val labelWidth = labels.measureText("000.00 kg")
    Canvas(modifier.testTag("weight-plot").semantics {
        this[DisplayedChartViewport] = viewport
        contentDescription = "体重变化曲线：${visible.size} 个可见记录" + (selectedWeight?.let { "，选中 $it" } ?: "")
        val low = String.format(Locale.ROOT, "%.2f", viewport.weights.start)
        val high = String.format(Locale.ROOT, "%.2f", viewport.weights.end)
        stateDescription = "${LocalDate.ofEpochDay(ceil(viewport.dates.start).toLong())} 至 ${LocalDate.ofEpochDay(floor(viewport.dates.end).toLong())}，$low 至 $high kg"
        customActions = buildList {
            visible.getOrNull(if (selectedIndex < 0) visible.lastIndex else selectedIndex - 1)?.let { index ->
                add(CustomAccessibilityAction("选择上一条体重") { onSelect(data.entries[index].date); true })
            }
            visible.getOrNull(selectedIndex + 1)?.let { index ->
                add(CustomAccessibilityAction("选择下一条体重") { onSelect(data.entries[index].date); true })
            }
            if (expanded && selectedIndex >= 0 && selectedDate != null) {
                add(CustomAccessibilityAction("查看选中日期的记录") { onOpenRecord(selectedDate); true })
            }
        }
    }.pointerInput(data, expanded, labelWidth) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val plot = plotRect(size.width.toFloat(), size.height.toFloat(), labelWidth)
            val touchArea = plot.inflate(7.dp.toPx())
            if (plot.width <= 0 || plot.height <= 0 || !touchArea.contains(down.position)) return@awaitEachGesture
            val slop = viewConfiguration.touchSlop
            var working = currentViewport
            var moved = false
            var multiTouch = false
            var ownsDrag = false

            do {
                val event = awaitPointerEvent()
                if (event.changes.any { it.isConsumed }) break
                val primary = event.changes.firstOrNull { it.id == down.id }
                val fingers = event.changes.count { it.pressed && it.previousPressed }
                val total = (primary?.position ?: down.position) - down.position
                val pan = event.calculatePan()
                if (event.changes.count { it.pressed } >= 2) multiTouch = true
                if (!moved && total.getDistance() > slop) {
                    moved = true
                    val horizontal = abs(total.x) > abs(total.y)
                    ownsDrag = expanded || (horizontal && currentAxes.dates)
                    if (!ownsDrag && !multiTouch) break
                }

                if (multiTouch || ownsDrag) {
                    val mode = currentAxes
                    val pinch = fingers >= 2
                    val centroid = event.calculateCentroid(useCurrent = false).takeIf { it != Offset.Unspecified } ?: down.position
                    val zoom = if (pinch) event.calculateZoom().toDouble() else 1.0
                    working = working.transform(
                        bounds, mode, zoom.coerceIn(.1, 10.0),
                        anchorX = ((centroid.x - plot.left) / plot.width).toDouble(),
                        anchorY = ((plot.bottom - centroid.y) / plot.height).toDouble(),
                        shiftX = (pan.x / plot.width).toDouble(),
                        shiftY = if (expanded || pinch) (-pan.y / plot.height).toDouble() else 0.0,
                    )
                    val next = working
                    updateView { it.copy(viewport = next) }
                    event.changes.forEach { if (it.pressed) it.consume() }
                } else if (primary != null && !primary.pressed && !moved && touchArea.contains(primary.position)) {
                    val limit = 24.dp.toPx()
                    val hit = data.visible(working).map { index ->
                        index to (plot.project(data.points[index], working) - primary.position).getDistance()
                    }.minByOrNull { it.second }?.takeIf { it.second <= limit }?.first
                    hit?.let { select(data.entries[it].date) }
                }
            } while (event.changes.any { it.pressed })
        }
    }) {
        val plot = plotRect(size.width, size.height, labelWidth)
        if (plot.width <= 0 || plot.height <= 0) return@Canvas
        drawChart(data, viewport, plot, visible, selected, selectedWeight, labels, expanded)
    }
}

private class ChartData(val entries: List<DiaryEntry>) {
    val points = entries.map { CurvePoint(LocalDate.parse(it.date).toEpochDay().toDouble(), it.weightHundredths!! / 100.0) }
    val bounds = points.takeIf { it.isNotEmpty() }?.let(ChartViewport::fit)
    val segments = smoothSegments(points)

    fun indexAtOrAfter(day: Double): Int {
        val index = points.binarySearchBy(day) { it.x }
        return if (index < 0) -index - 1 else index
    }

    fun visible(viewport: ChartViewport): List<Int> =
        (indexAtOrAfter(viewport.dates.start) until indexAtOrAfter(Math.nextUp(viewport.dates.end)))
            .filter { points[it].y in viewport.weights }
}

private fun Density.plotRect(width: Float, height: Float, labelWidth: Float) =
    Rect((labelWidth + 11.dp.toPx()).coerceAtMost(width * .43f), 12.dp.toPx(), width - 9.dp.toPx(), height - 27.dp.toPx())

private fun Rect.project(point: CurvePoint, viewport: ChartViewport) = Offset(
    left + (viewport.dates.fraction(point.x) * width).toFloat(),
    bottom - (viewport.weights.fraction(point.y) * height).toFloat(),
)

private fun DrawScope.drawChart(
    data: ChartData, viewport: ChartViewport, plot: Rect, visible: List<Int>,
    selected: Int?, selectedWeight: String?, labels: Paint, expanded: Boolean,
) {
    val canvas = drawContext.canvas.nativeCanvas
    val grid = Pencil.copy(alpha = .42f)
    val dashed = PathEffect.dashPathEffect(floatArrayOf(3.dp.toPx(), 4.dp.toPx()))
    val rows = if (expanded && plot.height >= 190.dp.toPx()) 4 else 3
    val selectedPoint = selected?.let { plot.project(data.points[it], viewport) }
    val metrics = labels.fontMetrics
    val lineHeight = metrics.descent - metrics.ascent
    val baselineOffset = -(metrics.ascent + metrics.descent) / 2f
    for (step in 0..rows) {
        val y = plot.top + plot.height * step / rows
        val value = viewport.weights.end - viewport.weights.span * step / rows
        drawLine(grid, Offset(plot.left, y), Offset(plot.right, y), .7.dp.toPx(), pathEffect = dashed)
        if (selectedPoint == null || abs(y - selectedPoint.y) > lineHeight + 4.dp.toPx()) {
            drawAxisLabel(String.format(Locale.ROOT, "%.2f", value), plot.left, y, labels, baselineOffset, lineHeight, false)
        }
    }

    clipRect(plot.left, plot.top, plot.right, plot.bottom) {
        val first = (data.indexAtOrAfter(viewport.dates.start) - 1).coerceAtLeast(0)
        val last = data.indexAtOrAfter(viewport.dates.end).coerceAtMost(data.segments.size)
        if (first < last) {
            val start = plot.project(data.segments[first].start, viewport)
            val end = plot.project(data.segments[last - 1].end, viewport)
            val line = Path().apply {
                moveTo(start.x, start.y)
                for (index in first until last) {
                    val segment = data.segments[index]
                    val a = plot.project(segment.firstControl, viewport)
                    val b = plot.project(segment.secondControl, viewport)
                    val c = plot.project(segment.end, viewport)
                    cubicTo(a.x, a.y, b.x, b.y, c.x, c.y)
                }
            }
            val fill = Path().apply {
                addPath(line)
                lineTo(end.x, plot.bottom)
                lineTo(start.x, plot.bottom)
                close()
            }
            drawPath(fill, Brush.verticalGradient(listOf(Ink.copy(alpha = .10f), Ink.copy(alpha = .01f)), plot.top, plot.bottom))
            drawPath(line, Paper, style = Stroke(5.8.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
            drawPath(line, Ink, style = Stroke(2.6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
        if (selectedPoint != null) {
            val start = Offset(plot.left, selectedPoint.y)
            drawLine(Paper, start, selectedPoint, 2.8.dp.toPx(), pathEffect = dashed)
            drawLine(Ink, start, selectedPoint, 1.15.dp.toPx(), pathEffect = dashed)
        }
    }
    for (index in visible) {
        if (index == selected) continue
        val point = plot.project(data.points[index], viewport)
        drawCircle(Paper, 4.dp.toPx(), point)
        drawCircle(Ink, 3.dp.toPx(), point, style = Stroke(1.6.dp.toPx()))
    }
    if (selectedPoint != null && selectedWeight != null) {
        drawCircle(Paper, 8.dp.toPx(), selectedPoint)
        drawCircle(Ink, 4.dp.toPx(), selectedPoint, style = Stroke(1.6.dp.toPx()))
        drawCircle(Ink, 1.6.dp.toPx(), selectedPoint)
        drawCircle(Ink, 2.dp.toPx(), Offset(plot.left, selectedPoint.y))
        drawAxisLabel(selectedWeight, plot.left, selectedPoint.y, labels, baselineOffset, lineHeight, true)
    }

    val firstDay = ceil(viewport.dates.start).toLong()
    val lastDay = floor(viewport.dates.end).toLong()
    val formatter = if (LocalDate.ofEpochDay(firstDay).year == LocalDate.ofEpochDay(lastDay).year) ShortDate else YearDate
    val count = ((plot.width / (labels.measureText("00/00/00") + 14.dp.toPx())).toInt())
        .coerceIn(2, if (expanded) 7 else 4).toLong()
    val days = lastDay - firstDay
    val intervals = minOf(count - 1, days)
    val ticks = if (intervals == 0L) listOf(firstDay)
        else (0L..intervals).map { firstDay + days * it / intervals }
    labels.textAlign = Paint.Align.CENTER
    var previousRight = Float.NEGATIVE_INFINITY
    for (day in ticks) {
        val label = LocalDate.ofEpochDay(day).format(formatter)
        val halfWidth = labels.measureText(label) / 2
        val x = plot.left + viewport.dates.fraction(day.toDouble()).toFloat() * plot.width
        val center = x.coerceIn(halfWidth, maxOf(halfWidth, size.width - halfWidth))
        if (center - halfWidth > previousRight + 6.dp.toPx()) {
            drawRoundRect(Paper.copy(alpha = .70f), Offset((center - halfWidth - 2.dp.toPx()).coerceAtLeast(0f), size.height - lineHeight - 4.dp.toPx()),
                Size((halfWidth + 2.dp.toPx()) * 2f, lineHeight + 2.dp.toPx()), CornerRadius(3.dp.toPx()))
            canvas.drawText(label, center, size.height - 5.dp.toPx(), labels)
            previousRight = center + halfWidth
        }
    }
}

private fun DrawScope.drawAxisLabel(
    text: String, axis: Float, y: Float, labels: Paint, baselineOffset: Float, lineHeight: Float, selected: Boolean,
) {
    val padding = 3.dp.toPx()
    val right = axis - padding
    val measuredWidth = labels.measureText(text)
    val textWidth = measuredWidth.coerceAtMost((right - 2 * padding).coerceAtLeast(1f))
    val boxWidth = textWidth + 2 * padding
    val boxHeight = (lineHeight + if (selected) 3.dp.toPx() else 0f).coerceAtMost(size.height)
    val top = (y - boxHeight / 2f).coerceIn(0f, size.height - boxHeight)
    drawRoundRect(if (selected) Ink else Paper.copy(alpha = .70f), Offset(right - boxWidth, top),
        Size(boxWidth, boxHeight), CornerRadius(4.dp.toPx()))
    labels.textAlign = Paint.Align.RIGHT
    labels.color = (if (selected) Paper else Ink).toArgb()
    labels.textScaleX = textWidth / measuredWidth
    drawContext.canvas.nativeCanvas.drawText(text, right - padding, top + boxHeight / 2f + baselineOffset, labels)
    labels.textScaleX = 1f
    labels.color = Ink.toArgb()
}

private val ShortDate = DateTimeFormatter.ofPattern("MM/dd")
private val YearDate = DateTimeFormatter.ofPattern("yy/MM/dd")
