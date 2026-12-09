package cn.wangguanwen.fitnessdiary.ui

import androidx.compose.runtime.saveable.listSaver
import kotlin.math.max

internal enum class ChartAxes(val label: String, val dates: Boolean, val weights: Boolean) {
    BOTH("双轴", true, true), DATE("日期", true, false), WEIGHT("体重", false, true),
}

internal data class ChartRange(val start: Double, val end: Double) {
    val span get() = end - start

    operator fun contains(value: Double) = value in start..end
    fun fraction(value: Double) = (value - start) / span

    fun transform(bounds: ChartRange, minimum: Double, zoom: Double, anchor: Double, shift: Double): ChartRange {
        val width = (span / zoom).coerceIn(minimum.coerceAtMost(bounds.span), bounds.span)
        val focal = anchor.coerceIn(0.0, 1.0)
        val nextStart = (start + focal * (span - width) - shift * width)
            .coerceIn(bounds.start, max(bounds.start, bounds.end - width))
        return ChartRange(nextStart, nextStart + width)
    }
}

internal data class ChartViewport(val dates: ChartRange, val weights: ChartRange) {
    fun transform(
        bounds: ChartViewport, axes: ChartAxes, zoom: Double = 1.0,
        anchorX: Double = .5, anchorY: Double = .5, shiftX: Double = 0.0, shiftY: Double = 0.0,
    ) = ChartViewport(
        if (axes.dates) dates.transform(bounds.dates, 1.0, zoom, anchorX, shiftX) else dates,
        if (axes.weights) weights.transform(bounds.weights, .05, zoom, anchorY, shiftY) else weights,
    )

    fun constrainedTo(bounds: ChartViewport) = transform(bounds, ChartAxes.BOTH, anchorX = 0.0, anchorY = 0.0)

    companion object {
        fun fit(points: List<CurvePoint>): ChartViewport {
            val low = points.minOf { it.y }
            val high = points.maxOf { it.y }
            val padding = max(.5, (high - low) * .15)
            return ChartViewport(
                ChartRange(points.first().x - .5, points.last().x + .5),
                ChartRange(max(0.0, low - padding), high + padding),
            )
        }
    }
}

internal data class ChartView(
    val viewport: ChartViewport? = null,
    val selectedDate: String? = null,
    val axes: ChartAxes = ChartAxes.BOTH,
) {
    companion object {
        val Saver = listSaver<ChartView, Any>(
            save = { state ->
                val viewport = state.viewport
                listOf(state.axes.name, state.selectedDate.orEmpty(), viewport != null,
                    viewport?.dates?.start ?: 0.0, viewport?.dates?.end ?: 0.0,
                    viewport?.weights?.start ?: 0.0, viewport?.weights?.end ?: 0.0)
            },
            restore = { values ->
                ChartView(
                    viewport = if (values[2] == true) ChartViewport(
                        ChartRange(values[3] as Double, values[4] as Double),
                        ChartRange(values[5] as Double, values[6] as Double),
                    ) else null,
                    selectedDate = (values[1] as String).ifEmpty { null },
                    axes = ChartAxes.valueOf(values[0] as String),
                )
            },
        )
    }
}
