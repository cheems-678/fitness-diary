package cn.wangguanwen.fitnessdiary.ui

import android.animation.ValueAnimator
import android.content.Context
import android.database.ContentObserver
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Matrix
import android.graphics.Paint as AndroidPaint
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import androidx.annotation.RequiresApi
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ProvideTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import cn.wangguanwen.fitnessdiary.R
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

internal enum class GlassTone(val shaderCode: Float) {
    /** Warm clear paper-tinted liquid glass for secondary / default pill buttons. */
    Clear(0f),
    /** Smoked charcoal ink glass for primary actions and active selections. */
    Primary(1f),
    /** Warm rose glass for destructive confirmation actions. */
    Danger(2f),
    /** Dark translucent glass for overlays above photos and dark media viewers. */
    DarkOverlay(3f),
    /** Refined warm liquid glass panel for square-cornered cards, headers, and fields. */
    Panel(4f),
    /** Slightly firmer liquid glass panel for high-contrast weight charts. */
    ChartPanel(5f),
}

internal class GlassBackdropState(context: Context) {
    private val appContext = context.applicationContext
    private val cache = mutableMapOf<Int, Pair<Bitmap, BitmapShader>>()
    private val matrix = Matrix()
    private var scene by mutableIntStateOf(0)
    private var rootWidth by mutableIntStateOf(0)
    private var rootHeight by mutableIntStateOf(0)
    private var lastMappedScene: Int = -1
    private var lastMappedWidth: Int = -1
    private var lastMappedHeight: Int = -1

    fun updateScene(nextScene: Int) {
        scene = nextScene
    }

    fun updateRootSize(size: IntSize) {
        rootWidth = size.width
        rootHeight = size.height
    }

    fun currentShader(): BitmapShader? {
        if (rootWidth <= 0 || rootHeight <= 0) return null
        val entry = cache.getOrPut(scene) {
            val resId = when (scene) {
                0 -> R.drawable.bg_trend
                1 -> R.drawable.bg_diary
                else -> R.drawable.bg_settings
            }
            val options = BitmapFactory.Options().apply { inSampleSize = 2 }
            val bitmap = runCatching {
                BitmapFactory.decodeResource(appContext.resources, resId, options)
            }.getOrNull() ?: return null
            bitmap to BitmapShader(bitmap, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        }
        if (lastMappedScene != scene || lastMappedWidth != rootWidth || lastMappedHeight != rootHeight) {
            val bitmap = entry.first
            val bw = bitmap.width.toFloat().coerceAtLeast(1f)
            val bh = bitmap.height.toFloat().coerceAtLeast(1f)
            val scale = max(rootWidth / bw, rootHeight / bh)
            val scaledW = bw * scale
            val scaledH = bh * scale
            val horizontalBias = if (scene == 2) 0.1f else 0f
            val originX = ((rootWidth - scaledW) / 2f) * (1f + horizontalBias)
            val originY = (rootHeight - scaledH) / 2f
            matrix.reset()
            matrix.setScale(scale, scale)
            matrix.postTranslate(originX, originY)
            entry.second.setLocalMatrix(matrix)
            lastMappedScene = scene
            lastMappedWidth = rootWidth
            lastMappedHeight = rootHeight
        }
        return entry.second
    }
}

internal val LocalGlassBackdrop = compositionLocalOf<GlassBackdropState?> { null }
internal val LocalGlassMotionEnabled = compositionLocalOf { true }

@Composable
internal fun GlassBackdropHost(
    scene: Int,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val backdrop = remember(context) { GlassBackdropState(context) }
    backdrop.updateScene(scene)

    val motionEnabled = remember { mutableStateOf(true) }

    LifecycleResumeEffect(context) {
        val resolver = context.contentResolver
        val animationScale = Settings.Global.ANIMATOR_DURATION_SCALE
        fun refresh() {
            val platformDefault = if (ValueAnimator.areAnimatorsEnabled()) 1f else 0f
            motionEnabled.value = Settings.Global.getFloat(resolver, animationScale, platformDefault) > 0f
        }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        resolver.registerContentObserver(Settings.Global.getUriFor(animationScale), false, observer)
        refresh()
        onPauseOrDispose {
            resolver.unregisterContentObserver(observer)
        }
    }

    CompositionLocalProvider(
        LocalGlassBackdrop provides backdrop,
        LocalGlassMotionEnabled provides motionEnabled.value,
    ) {
        Box(
            modifier = modifier.onSizeChanged { backdrop.updateRootSize(it) },
            content = content,
        )
    }
}

@Composable
internal fun LiquidGlassPanel(
    modifier: Modifier = Modifier,
    tone: GlassTone = GlassTone.Panel,
    cornerRadius: Dp = 12.dp,
    refractionDp: Dp = 9.dp,
    elevated: Boolean = false,
    contentAlignment: Alignment = Alignment.TopStart,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassSurfaceBox(
        modifier = modifier,
        tone = tone,
        cornerRadius = cornerRadius,
        refractionDp = refractionDp,
        elevated = elevated,
        contentAlignment = contentAlignment,
    ) {
        CompositionLocalProvider(LocalContentColor provides Ink) {
            content()
        }
    }
}

@Composable
internal fun LiquidGlassButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: GlassTone = GlassTone.Clear,
    compact: Boolean = false,
    mini: Boolean = false,
    cornerRadius: Dp? = null,
    contentPadding: PaddingValues = when {
        mini -> PaddingValues(horizontal = 10.dp, vertical = 4.dp)
        compact -> PaddingValues(horizontal = 14.dp, vertical = 7.dp)
        else -> PaddingValues(horizontal = 20.dp, vertical = 12.dp)
    },
    content: @Composable RowScope.() -> Unit,
) {
    LiquidGlassContainer(
        onClick = onClick,
        modifier = modifier.defaultMinSize(
            minWidth = when {
                mini -> 40.dp
                compact -> 56.dp
                else -> 72.dp
            },
            minHeight = when {
                mini -> 28.dp
                compact -> 38.dp
                else -> 48.dp
            },
        ),
        enabled = enabled,
        tone = tone,
        cornerRadius = cornerRadius,
        pressedScale = 0.955f,
        refractionDp = when {
            mini -> 10.dp
            compact -> 13.dp
            else -> 16.dp
        },
        role = Role.Button,
    ) {
        ProvideTextStyle(
            when {
                mini -> MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp, fontWeight = FontWeight.Medium)
                compact -> MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)
                else -> MaterialTheme.typography.labelLarge
            }
        ) {
            Row(
                modifier = Modifier.padding(contentPadding),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
                content = content,
            )
        }
    }
}

@Composable
internal fun LiquidGlassIconButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tone: GlassTone = GlassTone.Clear,
    size: Dp = 42.dp,
    content: @Composable BoxScope.() -> Unit,
) {
    LiquidGlassContainer(
        onClick = onClick,
        modifier = modifier.size(size),
        enabled = enabled,
        tone = tone,
        cornerRadius = size / 2,
        pressedScale = 0.91f,
        refractionDp = 14.dp,
        role = Role.Button,
    ) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center, content = content)
    }
}

@Composable
internal fun LiquidGlassChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LiquidGlassContainer(
        onClick = onClick,
        modifier = modifier
            .defaultMinSize(minHeight = 38.dp)
            .semantics { this.selected = selected },
        enabled = enabled,
        tone = if (selected) GlassTone.Primary else GlassTone.Clear,
        cornerRadius = 19.dp,
        pressedScale = 0.95f,
        refractionDp = 13.dp,
        role = Role.Tab,
    ) {
        ProvideTextStyle(
            MaterialTheme.typography.labelMedium.copy(
                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            )
        ) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(label, maxLines = 1)
            }
        }
    }
}

@Composable
internal fun LiquidGlassFab(
    onClick: () -> Unit,
    icon: ImageVector,
    iconDescription: String,
    text: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    LiquidGlassContainer(
        onClick = onClick,
        modifier = modifier.defaultMinSize(minHeight = 56.dp),
        enabled = enabled,
        tone = GlassTone.Primary,
        cornerRadius = 28.dp,
        pressedScale = 0.945f,
        refractionDp = 18.dp,
        elevated = true,
        role = Role.Button,
    ) {
        ProvideTextStyle(MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold)) {
            Row(
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(icon, iconDescription, modifier = Modifier.size(22.dp))
                Text(text)
            }
        }
    }
}

@Composable
internal fun LiquidGlassActionCard(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    LiquidGlassContainer(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        enabled = enabled,
        tone = GlassTone.Panel,
        cornerRadius = 12.dp,
        pressedScale = 0.978f,
        refractionDp = 10.dp,
        role = Role.Button,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
            content = content,
        )
    }
}

@Composable
internal fun LiquidGlassNavBar(
    items: List<Pair<String, ImageVector>>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val motionEnabled = LocalGlassMotionEnabled.current
    val density = LocalDensity.current
    var trackSize by remember { mutableStateOf(IntSize.Zero) }
    val animatedIndex by animateFloatAsState(
        targetValue = selectedIndex.toFloat(),
        animationSpec = if (motionEnabled) {
            spring(dampingRatio = Spring.DampingRatioLowBouncy, stiffness = Spring.StiffnessMediumLow)
        } else {
            tween(0)
        },
        label = "玻璃导航滑块",
    )

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        LiquidGlassSurfaceBox(
            modifier = Modifier
                .fillMaxWidth()
                .height(64.dp)
                .testTag("liquid-glass-nav-bar"),
            tone = GlassTone.Clear,
            cornerRadius = 32.dp,
            refractionDp = 18.dp,
            elevated = true,
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(5.dp)
                    .onSizeChanged { trackSize = it },
            ) {
                if (trackSize.width > 0 && items.isNotEmpty()) {
                    val slotWidthPx = trackSize.width.toFloat() / items.size
                    val slotWidthDp = with(density) { slotWidthPx.toDp() }
                    val slotHeightDp = with(density) { trackSize.height.toDp() }
                    LiquidGlassSurfaceBox(
                        modifier = Modifier
                            .offset { IntOffset((animatedIndex * slotWidthPx).roundToInt(), 0) }
                            .size(slotWidthDp, slotHeightDp),
                        tone = GlassTone.Primary,
                        cornerRadius = 27.dp,
                        refractionDp = 14.dp,
                        elevated = false,
                    ) {}
                }
                Row(
                    modifier = Modifier.fillMaxSize(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    items.forEachIndexed { index, (label, icon) ->
                        val isSelected = selectedIndex == index
                        val interactionSource = remember { MutableInteractionSource() }
                        val pressed by interactionSource.collectIsPressedAsState()
                        val itemScaleState = animateFloatAsState(
                            targetValue = if (pressed && motionEnabled) 0.94f else 1f,
                            animationSpec = if (motionEnabled) {
                                spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium,
                                )
                            } else {
                                tween(0)
                            },
                            label = "导航项按压缩放",
                        )
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) Paper else Ink.copy(alpha = .78f),
                            animationSpec = if (motionEnabled) tween(180) else tween(0),
                            label = "导航项文字颜色",
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                                .graphicsLayer {
                                    scaleX = itemScaleState.value
                                    scaleY = itemScaleState.value
                                }
                                .semantics { selected = isSelected }
                                .clickable(
                                    interactionSource = interactionSource,
                                    indication = null,
                                    role = Role.Tab,
                                    onClick = { onSelect(index) },
                                ),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(icon, null, tint = contentColor, modifier = Modifier.size(21.dp))
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = label,
                                color = contentColor,
                                fontFamily = Handwriting,
                                fontSize = 13.sp,
                                lineHeight = 15.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LiquidGlassContainer(
    onClick: () -> Unit,
    modifier: Modifier,
    enabled: Boolean,
    tone: GlassTone,
    cornerRadius: Dp?,
    pressedScale: Float,
    refractionDp: Dp,
    elevated: Boolean = false,
    role: Role,
    content: @Composable BoxScope.() -> Unit,
) {
    val motionEnabled = LocalGlassMotionEnabled.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val touchPos = remember { mutableStateOf(Offset.Unspecified) }

    val scaleState = animateFloatAsState(
        targetValue = if (pressed && enabled && motionEnabled) pressedScale else 1f,
        animationSpec = if (motionEnabled) {
            spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium)
        } else {
            tween(0)
        },
        label = "玻璃按键缩放",
    )
    val pressState = animateFloatAsState(
        targetValue = if (pressed && enabled) 1f else 0f,
        animationSpec = if (motionEnabled) tween(durationMillis = 150) else tween(0),
        label = "玻璃按压高光",
    )

    val contentColor = when (tone) {
        GlassTone.Clear, GlassTone.Panel, GlassTone.ChartPanel -> Ink
        GlassTone.Primary, GlassTone.Danger -> Paper
        GlassTone.DarkOverlay -> Color.White
    }.let { if (enabled) it else it.copy(alpha = .45f) }

    LiquidGlassSurfaceBox(
        modifier = modifier
            .graphicsLayer {
                scaleX = scaleState.value
                scaleY = scaleState.value
                alpha = if (enabled) 1f else .58f
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    touchPos.value = down.position
                    do {
                        val event = awaitPointerEvent(pass = PointerEventPass.Initial)
                        event.changes.firstOrNull()?.let { change ->
                            touchPos.value = change.position
                        }
                    } while (event.changes.any { it.pressed })
                }
            }
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = role,
                onClick = onClick,
            ),
        tone = tone,
        cornerRadius = cornerRadius,
        refractionDp = refractionDp,
        elevated = elevated,
        pressAmount = { pressState.value },
        touchPosition = { touchPos.value },
    ) {
        CompositionLocalProvider(LocalContentColor provides contentColor) {
            content()
        }
    }
}

@Composable
private fun LiquidGlassSurfaceBox(
    modifier: Modifier,
    tone: GlassTone,
    cornerRadius: Dp?,
    refractionDp: Dp,
    elevated: Boolean,
    contentAlignment: Alignment = Alignment.Center,
    pressAmount: () -> Float = { 0f },
    touchPosition: () -> Offset = { Offset.Unspecified },
    content: @Composable BoxScope.() -> Unit,
) {
    val backdrop = LocalGlassBackdrop.current
    val rootOrigin = remember { mutableStateOf(Offset.Zero) }
    val agslRenderer = remember { createAgslRendererOrNull() }

    Box(
        modifier = modifier
            .onGloballyPositioned { coordinates ->
                rootOrigin.value = coordinates.positionInRoot()
            }
            .drawWithCache {
                val radiusPx = cornerRadius?.toPx()?.coerceAtMost(min(size.width, size.height) / 2f)
                    ?: (min(size.width, size.height) / 2f)
                val refractionPx = refractionDp.toPx()
                val pillPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(Offset.Zero, size),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                    )
                }
                val shadowOffset1 = (if (elevated) 4.dp else 2.dp).toPx()
                val shadowOffset2 = (if (elevated) 7.dp else 4.dp).toPx()

                onDrawBehind {
                    if (size.width <= 1f || size.height <= 1f) return@onDrawBehind

                    val shadowAlpha = when {
                        tone == GlassTone.DarkOverlay -> .22f
                        tone == GlassTone.Primary && elevated -> .24f
                        tone == GlassTone.Primary -> .16f
                        tone == GlassTone.Panel || tone == GlassTone.ChartPanel -> if (elevated) .13f else .08f
                        elevated -> .14f
                        else -> .09f
                    }
                    clipPath(pillPath, ClipOp.Difference) {
                        drawRoundRect(
                            color = Ink.copy(alpha = shadowAlpha),
                            topLeft = Offset(0f, shadowOffset1),
                            size = size,
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                        drawRoundRect(
                            color = Ink.copy(alpha = shadowAlpha * .45f),
                            topLeft = Offset(0f, shadowOffset2),
                            size = size,
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                        )
                    }

                    val press = pressAmount().coerceIn(0f, 1f)
                    val touch = touchPosition().let { pos ->
                        if (pos == Offset.Unspecified) Offset(size.width * .5f, size.height * .5f) else pos
                    }

                    val backdropShader = if (tone != GlassTone.DarkOverlay) backdrop?.currentShader() else null
                    val drewWithAgsl = if (
                        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        agslRenderer != null &&
                        backdropShader != null
                    ) {
                        agslRenderer.draw(
                            drawScope = this,
                            backdropShader = backdropShader,
                            rootOrigin = rootOrigin.value,
                            cornerRadiusPx = radiusPx,
                            pressAmount = press,
                            touchPos = touch,
                            tone = tone,
                            refractionPx = refractionPx,
                        )
                    } else {
                        false
                    }

                    if (!drewWithAgsl) {
                        drawFallbackGlass(
                            pillPath = pillPath,
                            radiusPx = radiusPx,
                            tone = tone,
                            press = press,
                            touch = touch,
                        )
                    }
                }
            },
        contentAlignment = contentAlignment,
        content = content,
    )
}

private fun DrawScope.drawFallbackGlass(
    pillPath: Path,
    radiusPx: Float,
    tone: GlassTone,
    press: Float,
    touch: Offset,
) {
    val bodyBrush = when (tone) {
        GlassTone.Clear -> Brush.verticalGradient(
            0f to Color(0x9CFBF8F1),
            0.48f to Color(0x6EF5F0E6),
            1f to Color(0x82E8E0D1),
        )
        GlassTone.Panel -> Brush.verticalGradient(
            0f to Color(0x7AF9F5EC),
            0.52f to Color(0x5CF5F0E6),
            1f to Color(0x6CECE4D7),
        )
        GlassTone.ChartPanel -> Brush.verticalGradient(
            0f to Color(0x96FAF6EE),
            0.52f to Color(0x7AF5F0E6),
            1f to Color(0x8AEFE8DB),
        )
        GlassTone.Primary -> Brush.verticalGradient(
            0f to Color(0xBD3A3630),
            0.5f to Color(0xC9282520),
            1f to Color(0xD11E1B17),
        )
        GlassTone.Danger -> Brush.verticalGradient(
            0f to Color(0xB8BA3F3B),
            1f to Color(0xC48F2725),
        )
        GlassTone.DarkOverlay -> Brush.verticalGradient(
            0f to Color(0x8F2A2723),
            1f to Color(0xA3181614),
        )
    }
    drawPath(pillPath, brush = bodyBrush)

    clipPath(pillPath) {
        val isPanel = tone == GlassTone.Panel || tone == GlassTone.ChartPanel
        val domeHeight = if (isPanel) min(size.height * 0.28f, 44.dp.toPx()) else size.height * 0.56f
        val domeAlpha = when {
            tone == GlassTone.Clear -> .46f
            isPanel -> .30f
            else -> .22f
        }
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.White.copy(alpha = domeAlpha),
                1f to Color.Transparent,
                startY = 0f,
                endY = domeHeight,
            ),
            size = Size(size.width, domeHeight),
        )

        if (press > 0.01f) {
            val flareRadius = max(size.width, size.height) * 0.65f
            drawCircle(
                brush = Brush.radialGradient(
                    0f to Color.White.copy(alpha = (if (tone == GlassTone.Clear || isPanel) .34f else .28f) * press),
                    1f to Color.Transparent,
                    center = touch,
                    radius = flareRadius,
                ),
                radius = flareRadius,
                center = touch,
            )
        }
    }

    val isLight = tone == GlassTone.Clear || tone == GlassTone.Panel || tone == GlassTone.ChartPanel
    val borderBrush = when (tone) {
        GlassTone.Clear, GlassTone.Panel, GlassTone.ChartPanel -> Brush.linearGradient(
            0f to Color.White.copy(alpha = if (tone == GlassTone.Clear) .92f else .84f),
            0.45f to Color(0x5CC7BEB0),
            1f to Color(0x88FFFFFF),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        GlassTone.Primary, GlassTone.DarkOverlay -> Brush.linearGradient(
            0f to Color.White.copy(alpha = .52f),
            0.5f to Color.White.copy(alpha = .12f),
            1f to Color.White.copy(alpha = .32f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
        GlassTone.Danger -> Brush.linearGradient(
            0f to Color.White.copy(alpha = .58f),
            0.5f to Color(0x33691817),
            1f to Color.White.copy(alpha = .34f),
            start = Offset.Zero,
            end = Offset(size.width, size.height),
        )
    }
    val strokeWidth = (if (tone == GlassTone.Panel || tone == GlassTone.ChartPanel) 1.15.dp else 1.25.dp).toPx()
    drawRoundRect(
        brush = borderBrush,
        topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
        size = Size(size.width - strokeWidth, size.height - strokeWidth),
        cornerRadius = CornerRadius((radiusPx - strokeWidth / 2f).coerceAtLeast(0f)),
        style = Stroke(strokeWidth),
    )

    if (isLight) {
        val hairline = 0.6.dp.toPx()
        drawRoundRect(
            color = Ink.copy(alpha = if (tone == GlassTone.Clear) .16f else .18f),
            topLeft = Offset(hairline / 2f, hairline / 2f),
            size = Size(size.width - hairline, size.height - hairline),
            cornerRadius = CornerRadius((radiusPx - hairline / 2f).coerceAtLeast(0f)),
            style = Stroke(hairline),
        )
    }
}

private fun createAgslRendererOrNull(): AgslGlassRenderer? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
    return runCatching { AgslGlassRenderer() }.getOrNull()
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private class AgslGlassRenderer {
    private val shader = RuntimeShader(LIQUID_GLASS_AGSL)
    private val paint = AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG)

    fun draw(
        drawScope: DrawScope,
        backdropShader: BitmapShader,
        rootOrigin: Offset,
        cornerRadiusPx: Float,
        pressAmount: Float,
        touchPos: Offset,
        tone: GlassTone,
        refractionPx: Float,
    ): Boolean = runCatching {
        shader.setInputShader("backdrop", backdropShader)
        shader.setFloatUniform("resolution", drawScope.size.width, drawScope.size.height)
        shader.setFloatUniform("rootOrigin", rootOrigin.x, rootOrigin.y)
        shader.setFloatUniform("cornerRadius", cornerRadiusPx)
        shader.setFloatUniform("pressAmount", pressAmount)
        shader.setFloatUniform("touchPos", touchPos.x, touchPos.y)
        shader.setFloatUniform("tone", tone.shaderCode)
        shader.setFloatUniform("refraction", refractionPx)
        paint.shader = shader
        drawScope.drawIntoCanvas { canvas ->
            canvas.nativeCanvas.drawRect(0f, 0f, drawScope.size.width, drawScope.size.height, paint)
        }
        true
    }.getOrDefault(false)
}

private const val LIQUID_GLASS_AGSL = """
uniform shader backdrop;
uniform float2 resolution;
uniform float2 rootOrigin;
uniform float cornerRadius;
uniform float pressAmount;
uniform float2 touchPos;
uniform float tone;
uniform float refraction;

float sdRoundedBox(float2 p, float2 b, float r) {
    float2 q = abs(p) - b + float2(r);
    return length(max(q, float2(0.0))) + min(max(q.x, q.y), 0.0) - r;
}

float2 roundedBoxNormal(float2 p, float2 b, float r) {
    float eps = 1.25;
    float dx = sdRoundedBox(p + float2(eps, 0.0), b, r) - sdRoundedBox(p - float2(eps, 0.0), b, r);
    float dy = sdRoundedBox(p + float2(0.0, eps), b, r) - sdRoundedBox(p - float2(0.0, eps), b, r);
    float2 g = float2(dx, dy);
    return g / max(length(g), 0.0001);
}

half3 sampleBlurred(float2 pos, float blur) {
    half3 c = backdrop.eval(pos).rgb * half(0.24);
    c += backdrop.eval(pos + float2(blur, 0.0)).rgb * half(0.11);
    c += backdrop.eval(pos + float2(-blur, 0.0)).rgb * half(0.11);
    c += backdrop.eval(pos + float2(0.0, blur)).rgb * half(0.11);
    c += backdrop.eval(pos + float2(0.0, -blur)).rgb * half(0.11);
    float d = blur * 0.72;
    c += backdrop.eval(pos + float2(d, d)).rgb * half(0.08);
    c += backdrop.eval(pos + float2(-d, d)).rgb * half(0.08);
    c += backdrop.eval(pos + float2(d, -d)).rgb * half(0.08);
    c += backdrop.eval(pos + float2(-d, -d)).rgb * half(0.08);
    return c;
}

half4 main(float2 fragCoord) {
    float2 halfSize = resolution * 0.5;
    float2 p = fragCoord - halfSize;
    float r = min(cornerRadius, min(halfSize.x, halfSize.y));
    float dist = sdRoundedBox(p, halfSize, r);
    if (dist > 0.75) {
        return half4(0.0);
    }
    float aa = clamp(0.75 - dist, 0.0, 1.0);

    bool isPanel = tone >= 3.5;
    float rimWidth = isPanel
        ? clamp(min(resolution.x, resolution.y) * 0.16, 10.0, 22.0)
        : clamp(min(resolution.x, resolution.y) * 0.38, 10.0, 28.0);
    float edge = smoothstep(-rimWidth, 0.0, dist);
    float bevel = edge * edge;
    float2 normal = roundedBoxNormal(p, halfSize, r);

    float refractMag = refraction * (1.0 + 0.35 * pressAmount);
    float2 baseScreen = rootOrigin + fragCoord;
    float2 shift = -normal * bevel * refractMag;
    float lensCurve = isPanel ? -0.6 : -2.2;
    float2 centerLens = (p / max(halfSize, float2(1.0))) * (lensCurve * (1.0 - edge));
    float2 samplePos = baseScreen + shift + centerLens;

    float blur = isPanel ? mix(4.2, 1.8, bevel) : mix(3.6, 1.5, bevel);
    half3 frosted = sampleBlurred(samplePos, blur);

    float disp = bevel * ((isPanel ? 1.1 : 1.6) + 1.2 * pressAmount);
    half chR = backdrop.eval(samplePos - normal * disp).r;
    half chB = backdrop.eval(samplePos + normal * disp).b;
    half3 refracted = half3(
        mix(frosted.r, chR, half(bevel * (isPanel ? 0.30 : 0.42))),
        frosted.g,
        mix(frosted.b, chB, half(bevel * (isPanel ? 0.30 : 0.42)))
    );

    float vGrad = clamp(fragCoord.y / max(resolution.y, 1.0), 0.0, 1.0);
    half3 glazed;
    half alpha;
    if (tone < 0.5) {
        half3 paperTop = half3(0.985, 0.968, 0.935);
        half3 paperBot = half3(0.935, 0.908, 0.855);
        half3 tint = mix(paperTop, paperBot, half(vGrad));
        glazed = mix(refracted, tint, half(0.26 - 0.08 * bevel + 0.08 * pressAmount));
        float dome = (1.0 - smoothstep(0.0, 0.55, vGrad)) * (1.0 - bevel * 0.5);
        glazed += half3(0.085, 0.082, 0.075) * half(dome);
        alpha = half(0.88);
    } else if (tone < 1.5) {
        half3 inkTop = half3(0.20, 0.185, 0.165);
        half3 inkBot = half3(0.13, 0.118, 0.104);
        half3 tint = mix(inkTop, inkBot, half(vGrad));
        glazed = mix(refracted * half(0.56), tint, half(0.56 - 0.14 * bevel));
        float dome = 1.0 - smoothstep(0.0, 0.50, vGrad);
        glazed += half3(0.10, 0.095, 0.088) * half(dome);
        alpha = half(0.90);
    } else if (tone < 2.5) {
        half3 roseTint = half3(0.66, 0.20, 0.19);
        glazed = mix(refracted * half(0.62), roseTint, half(0.50 - 0.12 * bevel));
        float dome = 1.0 - smoothstep(0.0, 0.50, vGrad);
        glazed += half3(0.12, 0.09, 0.09) * half(dome);
        alpha = half(0.88);
    } else if (tone < 3.5) {
        half3 darkTint = half3(0.12, 0.11, 0.10);
        glazed = mix(refracted * half(0.55), darkTint, half(0.46 - 0.10 * bevel));
        alpha = half(0.84);
    } else if (tone < 4.5) {
        // Panel: airy high-transparency liquid glass
        half3 paperTop = half3(0.978, 0.960, 0.926);
        half3 paperBot = half3(0.945, 0.920, 0.875);
        half3 tint = mix(paperTop, paperBot, half(vGrad));
        glazed = mix(refracted, tint, half(0.28 - 0.08 * bevel + 0.06 * pressAmount));
        float topSheen = (1.0 - smoothstep(0.0, 0.22, vGrad)) * (1.0 - bevel * 0.4);
        glazed += half3(0.055, 0.052, 0.048) * half(topSheen);
        alpha = half(0.84);
    } else {
        // ChartPanel: clearer translucent glass keeping curve readability
        half3 paperTop = half3(0.980, 0.962, 0.930);
        half3 paperBot = half3(0.950, 0.926, 0.882);
        half3 tint = mix(paperTop, paperBot, half(vGrad));
        glazed = mix(refracted, tint, half(0.38 - 0.09 * bevel));
        float topSheen = (1.0 - smoothstep(0.0, 0.18, vGrad)) * (1.0 - bevel * 0.4);
        glazed += half3(0.05, 0.048, 0.044) * half(topSheen);
        alpha = half(0.88);
    }

    float2 lightDir = normalize(float2(-0.52, -0.85));
    float topLight = pow(max(dot(-normal, lightDir), 0.0001), 2.2);
    float botBounce = pow(max(dot(normal, lightDir), 0.0001), 2.8) * 0.42;
    float rimLine = smoothstep(-3.4, -0.4, dist);
    float innerRim = smoothstep(-rimWidth * 0.72, -1.5, dist) * (1.0 - smoothstep(-1.5, 0.0, dist));

    half specStrength = (tone < 0.5) ? half(0.74) : (isPanel ? half(0.64) : half(0.50));
    half3 specular = half3(1.0, 0.99, 0.96) * half((topLight * 0.85 + botBounce) * rimLine) * specStrength;
    specular += half3(1.0, 0.99, 0.96) * half(topLight * innerRim * (isPanel ? 0.18 : 0.24));

    float touchDist = length(fragCoord - touchPos);
    float maxRadius = max(resolution.x, resolution.y) * 0.75;
    float flareArg = touchDist / max(maxRadius * 0.45, 18.0);
    float flare = exp(-(flareArg * flareArg)) * pressAmount;
    half flareGain = (tone < 0.5 || isPanel) ? half(0.26) : half(0.24);
    glazed += half3(1.0, 0.99, 0.95) * half(flare) * flareGain;

    float outerStroke = smoothstep(-2.0, -0.4, dist);
    if (tone < 0.5 || isPanel) {
        half3 edgeShadow = half3(0.34, 0.31, 0.27);
        glazed = mix(glazed, edgeShadow, half(outerStroke * (1.0 - topLight) * 0.24));
    }

    half3 finalColor = clamp(glazed + specular, half3(0.0), half3(1.0));
    half finalAlpha = alpha * half(aa);
    return half4(finalColor * finalAlpha, finalAlpha);
}
"""
