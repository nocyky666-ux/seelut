package com.seelut.app.ui.glass

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.LayerBackdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.backdrop.drawBackdrop
import com.kyant.backdrop.effects.blur
import com.kyant.backdrop.effects.colorControls
import com.kyant.backdrop.effects.lens
import com.kyant.backdrop.highlight.Highlight
import com.kyant.backdrop.highlight.HighlightStyle
import com.kyant.backdrop.shadow.Shadow
import com.kyant.shapes.Capsule
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/**
 * Core Liquid Glass chrome surface following See LUT Clear default + Backdrop 2.0.2 lens/blur/fallback.
 * Note: callers must ensure [backdrop] is never an ancestor layerBackdrop wrapping this node.
 */
@Composable
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop,
    config: GlassConfig,
    shape: () -> Shape,
    colorAccurateMode: Boolean = false,
    exportedBackdrop: LayerBackdrop? = null,
    pressScale: Float = 1f,
    extraSurfaceTint: Color = Color.Unspecified
): Modifier {
    val palette = LocalSeeLutColors.current
    if (colorAccurateMode) {
        val resolvedShape = shape()
        return this
            .graphicsLayer {
                scaleX = pressScale
                scaleY = pressScale
            }
            .clip(resolvedShape)
            .background(palette.elevatedSurface)
            .border(0.5.dp, palette.hairline, resolvedShape)
    }

    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val rimBrush = remember(config.rimShine) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = (0.85f * config.rimShine).coerceIn(0f, 1f)),
            0.45f to Color.White.copy(alpha = (0.14f * config.rimShine).coerceIn(0f, 1f)),
            1f to Color.White.copy(alpha = (0.50f * config.rimShine).coerceIn(0f, 1f))
        )
    }

    val base = this
        .drawBackdrop(
            backdrop = backdrop,
            shape = shape,
            effects = {
                colorControls(saturation = config.backdropSaturation)
                if (isApi31Plus && config.blurDp > 0.25f) {
                    blur(config.blurDp.dp.toPx())
                }
                if (isApi33Plus && config.refraction > 0.5f) {
                    val minDim = size.minDimension.coerceAtLeast(1f)
                    val norm = (config.refraction / 100f).coerceIn(0f, 1f)
                    val heightPx = (minDim * 0.24f * norm).coerceIn(4f.dp.toPx(), 26f.dp.toPx())
                    val amountPx = (minDim * 0.36f * norm).coerceIn(6f.dp.toPx(), 42f.dp.toPx())
                    lens(
                        refractionHeight = heightPx,
                        refractionAmount = amountPx,
                        depthEffect = true,
                        chromaticAberration = config.chromaticDispersion > 0.05f
                    )
                }
            },
            highlight = {
                if (config.rimWidthDp <= 0.05f || config.rimShine <= 0.02f) {
                    null
                } else {
                    Highlight(
                        width = config.rimWidthDp.dp,
                        blurRadius = (config.rimWidthDp * 0.6f).dp,
                        alpha = config.rimShine,
                        style = if (isApi33Plus) {
                            HighlightStyle.Default(
                                color = Color.White.copy(alpha = (0.65f * config.rimShine).coerceIn(0f, 1f)),
                                angle = 45f,
                                falloff = 1.1f
                            )
                        } else {
                            HighlightStyle.Plain
                        }
                    )
                }
            },
            shadow = {
                if (config.shadowStrength <= 0.01f) null
                else Shadow(
                    radius = 16.dp,
                    offset = DpOffset(0.dp, 6.dp),
                    color = Color.Black.copy(alpha = config.shadowStrength),
                    alpha = 1f
                )
            },
            layerBlock = if (pressScale != 1f) {
                {
                    scaleX = pressScale
                    scaleY = pressScale
                }
            } else {
                null
            },
            exportedBackdrop = exportedBackdrop,
            onDrawSurface = {
                val veilAlpha = if (isApi31Plus) {
                    config.surfaceVeilAlpha()
                } else {
                    (config.surfaceVeilAlpha() + 0.32f).coerceAtMost(0.86f)
                }
                val tint = config.tintColor()
                if (config.tintStrength > 0.01f) {
                    drawRect(tint.copy(alpha = config.tintStrength))
                }
                drawRect(Color(0xFF0E1014).copy(alpha = veilAlpha.coerceIn(0.14f, 0.85f)))
                if (extraSurfaceTint != Color.Unspecified) {
                    drawRect(extraSurfaceTint)
                }
            }
        )

    return if (!isApi33Plus && config.rimWidthDp > 0.05f) {
        base.border(config.rimWidthDp.dp, rimBrush, shape())
    } else {
        base
    }
}

/**
 * Large circular Clear Glass action button with icon above label (matching Reference Image 2).
 */
@Composable
fun LiquidGlassCircleButton(
    @DrawableRes iconRes: Int,
    label: String,
    backdrop: Backdrop,
    config: GlassConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 76.dp,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false,
    isAccent: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleAnim = remember { Animatable(1f) }

    LaunchedEffect(pressed, reduceMotion, config.animationSpeed, config.springFlexibility) {
        val target = if (pressed) 0.96f else 1f
        if (reduceMotion) {
            scaleAnim.snapTo(target)
        } else {
            val stiffness = Spring.StiffnessMediumLow * config.animationSpeed
            val damping = (0.45f + config.springFlexibility * 0.45f).coerceIn(0.4f, 0.95f)
            scaleAnim.animateTo(target, spring(dampingRatio = damping, stiffness = stiffness))
        }
    }

    val accentTint = if (isAccent) LocalSeeLutColors.current.accent.copy(alpha = 0.48f) else Color.Unspecified

    Column(
        modifier = modifier
            .size(sizeDp.coerceAtLeast(48.dp))
            .liquidGlassSurface(
                backdrop = backdrop,
                config = config,
                shape = { CircleShape },
                colorAccurateMode = colorAccurateMode,
                pressScale = scaleAnim.value,
                extraSurfaceTint = accentTint
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(if (sizeDp < 64.dp) 4.dp else 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = label,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(if (sizeDp < 64.dp) 20.dp else 24.dp)
        )
        BasicText(
            text = label,
            style = SeeLutType.Caption.copy(
                color = Color.White,
                fontSize = if (sizeDp < 64.dp) 10.sp else 11.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/**
 * Capsule Liquid Glass button with optional leading icon & text.
 */
@Composable
fun LiquidGlassButton(
    label: String,
    backdrop: Backdrop,
    config: GlassConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    @DrawableRes iconRes: Int? = null,
    isPrimaryAccent: Boolean = false,
    isDestructive: Boolean = false,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scaleAnim = remember { Animatable(1f) }

    LaunchedEffect(pressed, reduceMotion, config.animationSpeed) {
        val target = if (pressed) 0.96f else 1f
        if (reduceMotion) scaleAnim.snapTo(target)
        else scaleAnim.animateTo(
            target,
            spring(dampingRatio = 0.65f, stiffness = Spring.StiffnessMedium * config.animationSpeed)
        )
    }

    val tint = when {
        isDestructive -> palette.destructive.copy(alpha = 0.55f)
        isPrimaryAccent -> palette.accent.copy(alpha = 0.62f)
        else -> Color.Unspecified
    }

    Row(
        modifier = modifier
            .height(48.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                config = config,
                shape = { Capsule() },
                colorAccurateMode = colorAccurateMode,
                pressScale = scaleAnim.value,
                extraSurfaceTint = tint
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onClick()
                }
            )
            .padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (iconRes != null) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = null,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(18.dp)
            )
        }
        BasicText(
            text = label,
            style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

data class LiquidTabItem(
    val id: String,
    val label: String,
    @DrawableRes val iconRes: Int
)

/**
 * Floating Liquid Glass capsule tab bar with sliding translucent active indicator pill.
 * Uses a child Box inside BoxWithConstraints for drawBackdrop (never directly on SubcomposeLayout).
 */
@Composable
fun LiquidGlassTabBar(
    tabs: List<LiquidTabItem>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    config: GlassConfig,
    modifier: Modifier = Modifier,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val animatedIndex = remember { Animatable(selectedIndex.toFloat()) }
    var isDragging by remember { mutableStateOf(false) }

    LaunchedEffect(selectedIndex, reduceMotion, config.animationSpeed, config.springFlexibility) {
        if (!isDragging) {
            val target = selectedIndex.toFloat()
            if (reduceMotion) {
                animatedIndex.snapTo(target)
            } else {
                val damping = (0.55f + config.springFlexibility * 0.35f).coerceIn(0.45f, 0.92f)
                val stiffness = Spring.StiffnessMediumLow * config.animationSpeed
                animatedIndex.animateTo(target, spring(dampingRatio = damping, stiffness = stiffness))
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.height(66.dp)
    ) {
        val count = tabs.size.coerceAtLeast(1)
        val density = LocalDensity.current
        val innerWidthDp = maxWidth - 8.dp
        val containerWidthPx = with(density) { innerWidthDp.toPx() }.coerceAtLeast(1f)
        val tabWidthDp = innerWidthDp / count
        val tabWidthPx = containerWidthPx / count

        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassSurface(
                    backdrop = backdrop,
                    config = config,
                    shape = { Capsule() },
                    colorAccurateMode = colorAccurateMode
                )
                .padding(4.dp)
        ) {
            val indicatorOffsetPx = (animatedIndex.value * tabWidthPx).roundToInt()
            Box(
                Modifier
                    .offset { IntOffset(indicatorOffsetPx, 0) }
                    .width(tabWidthDp)
                    .fillMaxHeight()
                    .clip(Capsule())
                    .background(
                        if (colorAccurateMode) Color.White.copy(alpha = 0.16f)
                        else Color(0xFF14161A).copy(alpha = 0.56f)
                    )
                    .border(0.5.dp, Color.White.copy(alpha = 0.25f), Capsule())
            )

            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(count, tabWidthPx) {
                        detectHorizontalDragGestures(
                            onDragStart = { isDragging = true },
                            onDragEnd = {
                                isDragging = false
                                val snapped = animatedIndex.value.roundToInt().coerceIn(0, count - 1)
                                if (snapped != selectedIndex) {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(snapped)
                                } else {
                                    scope.launch {
                                        animatedIndex.animateTo(snapped.toFloat(), spring(0.7f, 350f))
                                    }
                                }
                            },
                            onDragCancel = { isDragging = false },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val deltaIdx = dragAmount / tabWidthPx
                                val next = (animatedIndex.value + deltaIdx).coerceIn(0f, (count - 1).toFloat())
                                scope.launch { animatedIndex.snapTo(next) }
                            }
                        )
                    },
                verticalAlignment = Alignment.CenterVertically
            ) {
                tabs.forEachIndexed { idx, tab ->
                    val isSelected = idx == selectedIndex
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(Capsule())
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    if (idx != selectedIndex) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                        onSelect(idx)
                                    }
                                }
                            ),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp, Alignment.CenterVertically)
                    ) {
                        Image(
                            painter = painterResource(tab.iconRes),
                            contentDescription = tab.label,
                            colorFilter = ColorFilter.tint(
                                if (isSelected) Color.White else Color.White.copy(alpha = 0.78f)
                            ),
                            modifier = Modifier.size(20.dp)
                        )
                        BasicText(
                            text = tab.label,
                            style = TextStyle(
                                color = if (isSelected) Color.White else Color.White.copy(alpha = 0.80f),
                                fontSize = 10.sp,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/**
 * Slider with self-contained trackBackdrop (zero external backdrop recursion),
 * floating glass value bubble when dragged, and double-tap to reset.
 */
@Composable
fun LiquidGlassSlider(
    label: String,
    value: Float,
    defaultValue: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    backdrop: Backdrop,
    config: GlassConfig,
    modifier: Modifier = Modifier,
    valueFormatter: (Float) -> String = { String.format(java.util.Locale.US, "%.2f", it) },
    colorAccurateMode: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    var isDragging by remember { mutableStateOf(false) }
    var currentVal by remember { mutableFloatStateOf(value) }
    currentVal = value
    val trackBackdrop = rememberLayerBackdrop()

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val progress = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = label,
                style = SeeLutType.Footnote.copy(color = palette.labelPrimary, fontWeight = FontWeight.Medium)
            )
            BasicText(
                text = valueFormatter(value),
                style = SeeLutType.Footnote.copy(
                    color = if (kotlin.math.abs(value - defaultValue) > span * 0.005f) palette.accent else palette.labelSecondary
                )
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .pointerInput(valueRange, defaultValue) {
                    detectTapGestures(
                        onDoubleTap = {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            onValueChange(defaultValue)
                        },
                        onTap = { pos ->
                            val frac = (pos.x / size.width.toFloat()).coerceIn(0f, 1f)
                            onValueChange(valueRange.start + frac * span)
                        }
                    )
                }
                .pointerInput(valueRange) {
                    detectHorizontalDragGestures(
                        onDragStart = {
                            isDragging = true
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        },
                        onDragEnd = { isDragging = false },
                        onDragCancel = { isDragging = false },
                        onHorizontalDrag = { change, _ ->
                            change.consume()
                            val frac = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                            val updated = valueRange.start + frac * span
                            onValueChange(updated)
                        }
                    )
                },
            contentAlignment = Alignment.CenterStart
        ) {
            val density = LocalDensity.current
            val trackPx = with(density) { maxWidth.toPx() }
            val thumbSize = 26.dp
            val thumbPx = with(density) { thumbSize.toPx() }
            val thumbOffsetPx = ((trackPx - thumbPx) * progress).roundToInt().coerceAtLeast(0)

            // Isolated track LayerBackdrop (never wraps the thumb/bubble)
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .layerBackdrop(trackBackdrop)
            ) {
                val cy = size.height / 2f
                drawLine(
                    color = Color.White.copy(alpha = 0.22f),
                    start = Offset(0f, cy),
                    end = Offset(size.width, cy),
                    strokeWidth = size.height
                )
                val zeroFrac = if (valueRange.start < 0f && valueRange.endInclusive > 0f) {
                    ((0f - valueRange.start) / span).coerceIn(0f, 1f)
                } else {
                    0f
                }
                drawLine(
                    color = palette.accent,
                    start = Offset(size.width * zeroFrac, cy),
                    end = Offset(size.width * progress, cy),
                    strokeWidth = size.height
                )
            }

            // Glass thumb as sibling of trackBackdrop
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffsetPx, 0) }
                    .size(thumbSize)
                    .liquidGlassSurface(
                        backdrop = trackBackdrop,
                        config = config.copy(cornerRadiusDp = 13f, blurDp = config.blurDp.coerceAtMost(6f)),
                        shape = { CircleShape },
                        colorAccurateMode = colorAccurateMode,
                        pressScale = if (isDragging) 1.2f else 1f,
                        extraSurfaceTint = Color.White.copy(alpha = 0.28f)
                    )
            )

            if (isDragging) {
                Box(
                    modifier = Modifier
                        .offset { IntOffset((thumbOffsetPx - 18).coerceIn(0, (trackPx - 72).toInt().coerceAtLeast(0)), -88) }
                        .liquidGlassSurface(
                            backdrop = trackBackdrop,
                            config = config,
                            shape = { Capsule() },
                            colorAccurateMode = colorAccurateMode
                        )
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        text = valueFormatter(currentVal),
                        style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                    )
                }
            }
        }
    }
}

@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val palette = LocalSeeLutColors.current
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier = modifier
            .clip(shape)
            .background(palette.elevatedSurface)
            .border(0.5.dp, palette.hairline, shape)
            .padding(14.dp),
        content = content
    )
}
