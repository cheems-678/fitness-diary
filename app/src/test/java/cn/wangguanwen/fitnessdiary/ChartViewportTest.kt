package cn.wangguanwen.fitnessdiary

import cn.wangguanwen.fitnessdiary.ui.ChartAxes
import cn.wangguanwen.fitnessdiary.ui.ChartViewport
import cn.wangguanwen.fitnessdiary.ui.CurvePoint
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ChartViewportTest {
    private val fit = ChartViewport.fit(listOf(CurvePoint(10.0, 65.0), CurvePoint(60.0, 70.0)))

    @Test fun zoomPreservesTheAnchorAndLeavesTheOtherAxisAlone() {
        val zoomed = fit.transform(fit, ChartAxes.DATE, zoom = 2.0, anchorX = .25)
        assertEquals(.25, zoomed.dates.fraction(fit.dates.start + .25 * fit.dates.span), 1e-9)
        assertEquals(fit.weights, zoomed.weights)
        val weightOnly = zoomed.transform(fit, ChartAxes.WEIGHT, zoom = 2.0)
        assertEquals(zoomed.dates, weightOnly.dates)
        assertEquals(fit.weights.span / 2, weightOnly.weights.span, 1e-9)
    }

    @Test fun panningAndZoomOutStopAtTheDataBounds() {
        val near = fit.transform(fit, ChartAxes.BOTH, 4.0)
        val left = near.transform(fit, ChartAxes.BOTH, shiftX = 50.0, shiftY = -50.0)
        assertEquals(fit.dates.start, left.dates.start, 1e-9)
        assertEquals(fit.weights.end, left.weights.end, 1e-9)
        assertEquals(near.dates.span, left.dates.span, 1e-9)
        assertEquals(fit, left.transform(fit, ChartAxes.BOTH, zoom = .01))
    }

    @Test fun onePointAndFlatWeightsHaveUsableLimits() {
        val single = ChartViewport.fit(listOf(CurvePoint(10.0, .01)))
        val close = single.transform(single, ChartAxes.BOTH, zoom = 1_000.0)
        assertEquals(1.0, close.dates.span, 1e-9)
        assertEquals(.05, close.weights.span, 1e-9)
        assertTrue(close.weights.start >= 0.0)
        assertTrue(.01 in single.weights)
        val flat = ChartViewport.fit(listOf(CurvePoint(12.0, 65.0), CurvePoint(12_400.0, 65.0)))
        assertEquals(.5, flat.weights.fraction(65.0), 1e-9)
    }
}
