package cn.wangguanwen.fitnessdiary.ui

import android.animation.ValueAnimator
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.compose.animation.core.withInfiniteAnimationFrameNanos
import androidx.compose.foundation.layout.Spacer
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

private const val ART_WIDTH = 1440f
private const val ART_HEIGHT = 1973f
private const val STEP_NANOS = 33_000_000L

@Composable
internal fun TrendAtmosphere(intrinsicSize: Size, alignment: Alignment, modifier: Modifier) {
    val context = LocalContext.current
    val playing = remember { mutableStateOf(false) }
    val elapsed = remember { mutableFloatStateOf(0f) }
    LifecycleResumeEffect(context) {
        val resolver = context.contentResolver
        val animationScale = Settings.Global.ANIMATOR_DURATION_SCALE
        fun refreshAnimationSetting() {
            // Read the setting itself because this observer can run before ValueAnimator refreshes its cache.
            val platformDefault = if (ValueAnimator.areAnimatorsEnabled()) 1f else 0f
            playing.value = Settings.Global.getFloat(resolver, animationScale, platformDefault) > 0f
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refreshAnimationSetting()
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(animationScale), false, observer)
        refreshAnimationSetting()
        onPauseOrDispose {
            resolver.unregisterContentObserver(observer)
            playing.value = false
        }
    }

    if (playing.value) {
        val painting = remember { AtmospherePainting() }
        LaunchedEffect(Unit) {
            var lastDraw = withInfiniteAnimationFrameNanos { it }
            while (true) {
                withInfiniteAnimationFrameNanos { now ->
                    val delta = now - lastDraw
                    if (delta >= STEP_NANOS) {
                        // Cap the step across stalls so the wisps never jump across the artwork.
                        elapsed.floatValue += delta.coerceAtMost(80_000_000L) / 1_000_000_000f
                        lastDraw = now
                    }
                }
            }
        }
        Spacer(modifier.testTag("trend-atmosphere").drawWithCache {
            val crop = ContentScale.Crop.computeScaleFactor(intrinsicSize, size)
            val width = intrinsicSize.width * crop.scaleX
            val height = intrinsicSize.height * crop.scaleY
            val origin = alignment.align(
                IntSize(width.roundToInt(), height.roundToInt()),
                IntSize(size.width.roundToInt(), size.height.roundToInt()),
                layoutDirection,
            )
            onDrawBehind {
                drawIntoCanvas { canvas ->
                    val native = canvas.nativeCanvas
                    val saved = native.save()
                    native.clipRect(0f, 0f, size.width, size.height)
                    native.translate(origin.x.toFloat(), origin.y.toFloat())
                    native.scale(width / ART_WIDTH, height / ART_HEIGHT)
                    val left = (-origin.x / width * ART_WIDTH).coerceAtLeast(0f)
                    val right = ((size.width - origin.x) / width * ART_WIDTH).coerceAtMost(ART_WIDTH)
                    painting.draw(native, elapsed.floatValue, left, right)
                    native.restoreToCount(saved)
                }
            }
        })
    }
}

private class AtmospherePainting {
    private val dust = createDustRibbon()
    private val charcoal = createCharcoalSprite()
    private val subject = subjectOutline()
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    private val pencil = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF4D4B48.toInt()
    }
    private val mark = Path()
    private val destination = RectF()
    private val ribbons = listOf(
        DustRibbon(625f, 490f, 125f, 5.8f, .12f),
        DustRibbon(750f, 550f, 146f, 5.2f, .68f),
        DustRibbon(823f, 500f, 104f, 4.7f, .35f),
        DustRibbon(950f, 480f, 126f, 5.5f, .89f),
        DustRibbon(1090f, 590f, 108f, 6.4f, .23f),
        DustRibbon(1310f, 666f, 111f, 6.9f, .56f),
    )
    private val edgeMarks = listOf(
        EdgeMarks(.049f, 795f, 63f, .21f), EdgeMarks(.952f, 875f, 77f, .72f),
        EdgeMarks(.019f, 1150f, 86f, .42f), EdgeMarks(.945f, 1345f, 84f, .92f),
        EdgeMarks(.071f, 1606f, 69f, .63f),
    )
    private val specks = Random(191).let { random -> List(22) { makeCharcoalSpeck(random, it % 2 == 0) } }
    private val fragments = Random(940).let { random ->
        List(23) { index ->
            WindFragment(
                y = 580f + index * 29f + random.nextFloat() * 100f,
                radius = 5f + random.nextFloat() * 13f,
                period = 3.3f + random.nextFloat() * 3.1f,
                phase = random.nextFloat(),
            )
        }
    }

    fun draw(canvas: Canvas, time: Float, left: Float, right: Float) {
        canvas.clipOutPath(subject)
        val wind = gust(time)
        val span = right - left
        val travelWidth = span + 410f
        for (ribbon in ribbons) {
            val progress = (time / ribbon.period + ribbon.phase) % 1f
            val x = left - 205f + travelWidth * advance(progress)
            val y = ribbon.y - 99f * progress + 15f * sin(time * 1.35f + ribbon.phase * TAU)
            val growth = .79f + .39f * progress
            val opacity = (.58f + .30f * wind) * sin(PI.toFloat() * progress)
            val saved = canvas.save()
            canvas.rotate(-9f + 5f * sin(time * .9f + ribbon.phase * TAU), x, y)
            drawSprite(canvas, dust, x, y, ribbon.width * growth, ribbon.height * growth, opacity)
            canvas.restoreToCount(saved)
        }
        for (fragment in fragments) {
            val progress = (time / fragment.period + fragment.phase) % 1f
            val age = progress * fragment.period
            val x = left - 62f + (span + 124f) * advance(progress)
            val y = fragment.y - (51f + 22f * wind) * age + 31f * sin(age * 2.8f + fragment.phase * TAU)
            val angle = age * 177f + fragment.phase * 360f
            val flip = .17f + .83f * abs(cos(age * 5.1f + fragment.phase * TAU))
            drawFragment(canvas, fragment.radius, x, y, angle, flip, sin(PI.toFloat() * progress))
        }
        for (speck in specks) {
            val progress = (time / speck.duration + speck.phase) % 1f
            val age = progress * speck.duration
            val x = speck.x + speck.vx * age + 11f * sin(age * 1.15f + speck.phase * TAU)
            val y = speck.y + speck.vy * age
            val flicker = .75f + .25f * sin(time * .8f + speck.phase * TAU)
            val opacity = speck.opacity * flicker * sin(PI.toFloat() * progress)
            drawSprite(canvas, charcoal, x, y, speck.radius * 2f, speck.radius * 2f * speck.stretch, opacity)
        }
        for (group in edgeMarks) drawEdgeMarks(canvas, group, left + span * group.position, wind, time)
    }

    private fun drawFragment(canvas: Canvas, length: Float, x: Float, y: Float, angle: Float, flip: Float, opacity: Float) {
        val curve = length * .49f * flip
        val saved = canvas.save()
        canvas.translate(x, y)
        canvas.rotate(angle)
        mark.rewind()
        mark.moveTo(-length * .87f, curve * .42f)
        mark.quadTo(-length * .33f, -curve * .82f, length * .18f, -curve * .52f)
        mark.moveTo(length * .34f, -curve * .38f)
        mark.lineTo(length * .78f, -curve * .2f)
        pencil.alpha = (172 * opacity).roundToInt()
        pencil.strokeWidth = 1.7f + 1.25f * flip
        canvas.drawPath(mark, pencil)
        pencil.alpha = (68 * opacity).roundToInt()
        pencil.strokeWidth = 1.1f
        canvas.drawLine(-length * .43f, curve * .57f, length * .27f, curve * .38f, pencil)
        canvas.restoreToCount(saved)
    }

    private fun drawEdgeMarks(canvas: Canvas, group: EdgeMarks, x: Float, wind: Float, time: Float) {
        // The scattered strokes suggest grass at the edge of the page.
        for (stroke in 0..3) {
            val variation = sin(stroke * 2.3f + group.phase * TAU)
            val baseX = x + (stroke - 1.4f) * 13f + 4f * variation
            val baseY = group.y + variation * 17f + stroke * 2f
            val height = group.height * (.53f + .44f * abs(variation))
            val sway = height * (.30f + wind * .71f + variation * .23f) + 9f * sin(time * 3.1f + stroke + group.phase * TAU)
            val midX = baseX + sway * .34f
            val midY = baseY - height * .46f
            val tipX = baseX + sway
            val tipY = baseY - height * (1f - .18f * wind)
            mark.rewind()
            mark.moveTo(baseX, baseY)
            mark.quadTo(baseX + sway * .08f, baseY - height * .29f, midX, midY)
            mark.moveTo(midX + 3.3f, midY - 4.8f)
            mark.quadTo(midX + sway * .38f, tipY + height * .08f, tipX, tipY)
            pencil.alpha = 140 + (stroke % 3) * 19
            pencil.strokeWidth = 2.6f + abs(variation) * 1.3f
            canvas.drawPath(mark, pencil)
            pencil.alpha = 49
            pencil.strokeWidth = 1.4f
            canvas.drawLine(baseX + 1.5f, baseY + 1f, midX - 4f, midY + 4f, pencil)
        }
    }

    private fun drawSprite(canvas: Canvas, sprite: Bitmap, x: Float, y: Float, width: Float, height: Float, opacity: Float) {
        destination.set(x - width / 2, y - height / 2, x + width / 2, y + height / 2)
        paint.alpha = (255 * opacity).roundToInt().coerceIn(0, 255)
        canvas.drawBitmap(sprite, null, destination, paint)
    }
}

private val TAU = 2f * PI.toFloat()
private fun gust(time: Float): Float {
    val swell = .5f + .5f * sin(time * TAU / 4.8f - .65f)
    return .13f + .87f * swell * swell
}

private fun advance(progress: Float) = progress - .105f * sin(TAU * progress)

private data class DustRibbon(val y: Float, val width: Float, val height: Float, val period: Float, val phase: Float)
private data class EdgeMarks(val position: Float, val y: Float, val height: Float, val phase: Float)
private data class WindFragment(val y: Float, val radius: Float, val period: Float, val phase: Float)

private data class CharcoalSpeck(
    val x: Float, val y: Float, val radius: Float, val opacity: Float,
    val vx: Float, val vy: Float, val stretch: Float, val phase: Float, val duration: Float,
)

/*
 * Charcoal sprite, random speck parameters and drift adapted from HALOFLUX by Ryder191
 * (RYDER CODE / Ms MAIKEBAIs CAT), mobile.html:832–863.
 * Required Notice: Copyright (c) 2026 Ryder191 (RYDER CODE / Ms MAIKEBAIs CAT) - https://github.com/Ryder191/haloflux
 * Required Notice: Noncommercial use only. Any commercial use is strictly prohibited. No commercial licenses are offered.
 * See assets/licenses/HALOFLUX.txt; upstream commit 2009eb1c1e59f3f9cf8eaa9bc97406d1cecaec07.
 */
private fun makeCharcoalSpeck(random: Random, left: Boolean): CharcoalSpeck {
    fun range(low: Float, high: Float) = low + random.nextFloat() * (high - low)
    val big = random.nextFloat() < .3f
    return CharcoalSpeck(
        x = if (left) range(356f, 440f) else range(922f, 1030f),
        y = range(630f, 1130f),
        radius = if (big) range(3.6f, 6f) else range(1.6f, 3.2f),
        opacity = if (big) range(.3f, .54f) else range(.35f, .60f),
        vx = range(84f, 163f),
        vy = -range(14f, 33f),
        stretch = if (random.nextFloat() < .3f) range(1.15f, 1.8f) else 1f,
        phase = random.nextFloat(),
        duration = range(2.5f, 5.3f),
    )
}

private fun createCharcoalSprite(): Bitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).also { bitmap ->
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        shader = RadialGradient(32f, 32f, 32f,
            intArrayOf(0xF54B4B4B.toInt(), 0x99545454.toInt(), 0x35606060, 0x18606060, Color.TRANSPARENT),
            floatArrayOf(0f, .50f, .82f, .93f, 1f), Shader.TileMode.CLAMP)
    }
    Canvas(bitmap).drawRect(0f, 0f, 64f, 64f, brush)
}

private fun createDustRibbon(): Bitmap = Bitmap.createBitmap(320, 112, Bitmap.Config.ARGB_8888).also { bitmap ->
    val canvas = Canvas(bitmap)
    val ribbon = Path().apply {
        moveTo(12f, 78f)
        cubicTo(73f, 63f, 107f, 79f, 151f, 57f)
        cubicTo(193f, 32f, 215f, 62f, 302f, 32f)
    }
    val brush = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
    }
    val fade = floatArrayOf(0f, .22f, .65f, 1f)
    brush.shader = LinearGradient(0f, 0f, 320f, 0f,
        intArrayOf(0x00757575, 0x98757575.toInt(), 0x74676767, 0x00676767), fade, Shader.TileMode.CLAMP)
    brush.strokeWidth = 19f
    brush.alpha = 88
    brush.maskFilter = BlurMaskFilter(8f, BlurMaskFilter.Blur.NORMAL)
    canvas.drawPath(ribbon, brush)
    brush.shader = LinearGradient(0f, 0f, 320f, 0f,
        intArrayOf(0x00666666, 0xAA666666.toInt(), 0x80606060.toInt(), 0x00606060), fade, Shader.TileMode.CLAMP)
    brush.maskFilter = null
    brush.alpha = 200
    val grain = Random(393)
    repeat(31) { index ->
        val x = 20f + grain.nextFloat() * 278f
        val y = 78f - x * .135f + 11f * sin(x / 36f) + (grain.nextFloat() - .5f) * 22f
        val length = 4f + grain.nextFloat() * (if (index % 4 == 0) 37f else 14f)
        brush.strokeWidth = .65f + grain.nextFloat() * 1.6f
        canvas.drawLine(x, y, x + length, y - length * .18f, brush)
    }
}

/** Conservative silhouette in the original sketch's coordinates. Only the moving layer is clipped. */
private fun subjectOutline() = Path().apply {
    moveTo(579f, 607f)
    cubicTo(600f, 559f, 567f, 443f, 662f, 441f)
    cubicTo(769f, 421f, 804f, 491f, 776f, 612f)
    cubicTo(884f, 630f, 984f, 643f, 974f, 775f)
    cubicTo(959f, 881f, 970f, 1134f, 867f, 1213f)
    lineTo(811f, 1217f)
    lineTo(807f, 1560f)
    lineTo(523f, 1560f)
    lineTo(564f, 1210f)
    cubicTo(478f, 1250f, 417f, 1198f, 417f, 1122f)
    cubicTo(377f, 977f, 388f, 893f, 405f, 815f)
    cubicTo(356f, 653f, 439f, 629f, 511f, 625f)
    close()
}
