package com.seelut.app.ui.glass

import android.os.Build
import androidx.annotation.DrawableRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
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
import com.kyant.shapes.Capsule
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Super-Smooth Clear Liquid Glass surface powered by Backdrop 2.0.2 with prismatic
 * chromatic edge dispersion, bright directional specular bevel, and elastic scale deformation.
 * Callers must NEVER place a node with drawBackdrop inside the same backdrop's layerBackdrop modifier.
 */
@Composable
fun Modifier.liquidGlassSurface(
    backdrop: Backdrop,
    config: GlassConfig,
    shape: () -> Shape,
    colorAccurateMode: Boolean = false,
    exportedBackdrop: LayerBackdrop? = null,
    pressScale: Float = 1f,
    scaleXDeform: Float = 1f,
    scaleYDeform: Float = 1f,
    extraSurfaceTint: Color = Color.Unspecified,
    surfaceVeilOverride: Float? = null,
    enableBackdropShader: Boolean = true
): Modifier {
    val palette = LocalSeeLutColors.current
    val effScaleX = pressScale * scaleXDeform
    val effScaleY = pressScale * scaleYDeform
    if (colorAccurateMode || !enableBackdropShader) {
        val resolvedShape = shape()
        val fill = if (colorAccurateMode) palette.elevatedSurface
        else if (extraSurfaceTint != Color.Unspecified) extraSurfaceTint
        else Color.White.copy(alpha = 0.08f)
        return this
            .graphicsLayer {
                scaleX = effScaleX
                scaleY = effScaleY
            }
            .clip(resolvedShape)
            .background(fill)
            .border(
                width = 0.75.dp,
                brush = Brush.linearGradient(
                    0f to Color.White.copy(alpha = 0.48f),
                    0.5f to Color(0xFF8BE7FF).copy(alpha = 0.24f),
                    1f to Color.White.copy(alpha = 0.28f)
                ),
                shape = resolvedShape
            )
    }

    val isApi33Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
    val isApi31Plus = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    val disp = config.chromaticDispersion.coerceIn(0f, 1f)
    val shine = config.rimShine.coerceIn(0f, 1f)

    val prismaticRimBrush = remember(shine, disp) {
        Brush.linearGradient(
            0.0f to Color.White.copy(alpha = (0.85f * shine).coerceIn(0f, 1f)),
            0.28f to Color(0xFF8BE7FF).copy(alpha = (0.30f * disp + 0.14f * shine).coerceIn(0f, 0.75f)),
            0.55f to Color.White.copy(alpha = (0.14f * shine).coerceIn(0f, 0.5f)),
            0.78f to Color(0xFFE3A6FF).copy(alpha = (0.26f * disp + 0.12f * shine).coerceIn(0f, 0.65f)),
            1.0f to Color.White.copy(alpha = (0.58f * shine).coerceIn(0f, 1f))
        )
    }

    val base = this
        .drawBackdrop(
            backdrop = backdrop,
            shape = shape,
            effects = {
                colorControls(
                    brightness = if (config.preset == GlassPreset.CLEAR) 0.03f else 0f,
                    saturation = config.backdropSaturation
                )
                if (isApi31Plus && config.blurDp > 0.25f) {
                    blur(config.blurDp.dp.toPx())
                }
                if (isApi33Plus && config.refraction > 0.5f) {
                    val minDim = size.minDimension.coerceAtLeast(1f)
                    val norm = (config.refraction / 100f).coerceIn(0f, 1f)
                    val heightPx = (minDim * 0.28f * norm).coerceIn(4.dp.toPx(), 28.dp.toPx())
                    val amountPx = (minDim * 0.46f * norm).coerceIn(7.dp.toPx(), 48.dp.toPx())
                    lens(
                        refractionHeight = heightPx,
                        refractionAmount = amountPx,
                        depthEffect = true,
                        chromaticAberration = disp > 0.04f
                    )
                }
            },
            highlight = {
                if (config.rimWidthDp <= 0.05f || shine <= 0.02f) {
                    null
                } else {
                    Highlight(
                        width = config.rimWidthDp.dp,
                        blurRadius = (config.rimWidthDp * 0.65f).dp,
                        alpha = shine,
                        style = if (isApi33Plus) {
                            HighlightStyle.Default(
                                color = Color.White.copy(alpha = (0.72f * shine).coerceIn(0f, 1f)),
                                angle = 45f,
                                falloff = 1.05f
                            )
                        } else {
                            HighlightStyle.Plain
                        }
                    )
                }
            },
            shadow = null,
            layerBlock = if (effScaleX != 1f || effScaleY != 1f) {
                {
                    scaleX = effScaleX
                    scaleY = effScaleY
                }
            } else {
                null
            },
            exportedBackdrop = exportedBackdrop,
            onDrawSurface = {
                val veilAlpha = surfaceVeilOverride ?: if (isApi31Plus) {
                    config.surfaceVeilAlpha()
                } else {
                    (config.surfaceVeilAlpha() + 0.30f).coerceAtMost(0.84f)
                }
                val tint = config.tintColor()
                if (config.tintStrength > 0.005f) {
                    drawRect(tint.copy(alpha = config.tintStrength * 0.7f))
                }
                drawRect(Color(0xFF0C0E13).copy(alpha = veilAlpha.coerceIn(0.04f, 0.88f)))
                if (extraSurfaceTint != Color.Unspecified) {
                    drawRect(extraSurfaceTint)
                }
            }
        )

    return if (config.rimWidthDp > 0.05f && (disp > 0.05f || !isApi33Plus)) {
        base.border(
            width = config.rimWidthDp.dp.coerceAtMost(1.2.dp),
            brush = prismaticRimBrush,
            shape = shape()
        )
    } else {
        base
    }
}

/**
 * Floating compact Clear Liquid Glass circular icon button (44-48dp).
 */
@Composable
fun LiquidGlassIconCircleButton(
    @DrawableRes iconRes: Int,
    contentDescription: String,
    backdrop: Backdrop,
    config: GlassConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    sizeDp: Dp = 46.dp,
    iconSizeDp: Dp = 20.dp,
    isActive: Boolean = false,
    tintColor: Color? = null,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()

    val deform by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = if (reduceMotion) spring(stiffness = Spring.StiffnessHigh)
        else spring(dampingRatio = 0.56f, stiffness = 420f * config.animationSpeed),
        label = "circleDeform"
    )
    val scaleX = 1f + deform * 0.06f
    val scaleY = 1f - deform * 0.05f

    val activeTint = if (isActive) palette.accent.copy(alpha = 0.34f) else Color.Unspecified
    val resolvedIconTint = tintColor ?: if (isActive) palette.accent else Color.White

    Box(
        modifier = modifier
            .size(sizeDp.coerceAtLeast(44.dp))
            .liquidGlassSurface(
                backdrop = backdrop,
                config = config,
                shape = { CircleShape },
                colorAccurateMode = colorAccurateMode,
                scaleXDeform = scaleX,
                scaleYDeform = scaleY,
                extraSurfaceTint = activeTint
            )
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    CameraSoundEngine.playApertureDetent()
                    onClick()
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = contentDescription,
            colorFilter = ColorFilter.tint(resolvedIconTint),
            modifier = Modifier.size(iconSizeDp)
        )
    }
}

/**
 * Multi-action Clear Liquid Glass capsule bar matching PeekLUT's top-right action groups
 * ([+, Sort, Settings], [Grid, List, Settings], [Undo, Compare, Bookmark+, More]).
 */
data class CapsuleActionItem(
    @DrawableRes val iconRes: Int,
    val contentDescription: String,
    val isActive: Boolean = false,
    val enabled: Boolean = true,
    val onClick: () -> Unit
)

@Composable
fun LiquidGlassActionCapsule(
    actions: List<CapsuleActionItem>,
    backdrop: Backdrop,
    config: GlassConfig,
    modifier: Modifier = Modifier,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current

    Row(
        modifier = modifier
            .height(44.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                config = config,
                shape = { Capsule() },
                colorAccurateMode = colorAccurateMode
            )
            .padding(horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(1.dp)
    ) {
        actions.forEach { item ->
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val scale by animateFloatAsState(
                targetValue = if (pressed) 0.86f else 1f,
                animationSpec = if (reduceMotion) spring(stiffness = Spring.StiffnessHigh)
                else spring(dampingRatio = 0.58f, stiffness = 460f * config.animationSpeed),
                label = "capItemScale"
            )
            val tint = when {
                !item.enabled -> Color.White.copy(alpha = 0.30f)
                item.isActive -> palette.accent
                else -> Color.White.copy(alpha = 0.94f)
            }
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .graphicsLayer {
                        scaleX = scale
                        scaleY = scale
                    }
                    .clip(CircleShape)
                    .background(if (item.isActive) palette.accent.copy(alpha = 0.16f) else Color.Transparent)
                    .clickable(
                        interactionSource = interaction,
                        indication = null,
                        enabled = item.enabled,
                        role = Role.Button,
                        onClick = {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            CameraSoundEngine.playDialTick()
                            item.onClick()
                        }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(item.iconRes),
                    contentDescription = item.contentDescription,
                    colorFilter = ColorFilter.tint(tint),
                    modifier = Modifier.size(19.dp)
                )
            }
        }
    }
}

/**
 * Large circular Clear Glass action button with icon above label.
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
        val target = if (pressed) 0.94f else 1f
        if (reduceMotion) {
            scaleAnim.snapTo(target)
        } else {
            val stiffness = Spring.StiffnessMediumLow * config.animationSpeed
            val damping = (0.45f + config.springFlexibility * 0.45f).coerceIn(0.4f, 0.95f)
            scaleAnim.animateTo(target, spring(dampingRatio = damping, stiffness = stiffness))
        }
    }

    val accentTint = if (isAccent) LocalSeeLutColors.current.accent.copy(alpha = 0.45f) else Color.Unspecified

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
 * Capsule Liquid Glass CTA button with fluid squish spring.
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
    val scaleXAnim = remember { Animatable(1f) }
    val scaleYAnim = remember { Animatable(1f) }

    LaunchedEffect(pressed, reduceMotion, config.animationSpeed) {
        if (reduceMotion) {
            scaleXAnim.snapTo(if (pressed) 0.97f else 1f)
            scaleYAnim.snapTo(if (pressed) 0.97f else 1f)
        } else {
            val spec = spring<Float>(dampingRatio = 0.56f, stiffness = 420f * config.animationSpeed)
            launch { scaleXAnim.animateTo(if (pressed) 1.03f else 1f, spec) }
            launch { scaleYAnim.animateTo(if (pressed) 0.94f else 1f, spec) }
        }
    }

    val tint = when {
        isDestructive -> palette.destructive.copy(alpha = 0.52f)
        isPrimaryAccent -> palette.accent.copy(alpha = 0.72f)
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
                scaleXDeform = scaleXAnim.value,
                scaleYDeform = scaleYAnim.value,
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
            .padding(horizontal = 18.dp),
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
 * Super-Smooth Morphing Clear Liquid Glass bottom tab bar matching the reference video:
 * sliding refractive droplet indicator stretches horizontally proportionally to travel velocity
 * and rebounds with spring elasticity when tapped or horizontally swiped.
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
                val damping = (0.52f + config.springFlexibility * 0.25f).coerceIn(0.45f, 0.85f)
                val stiffness = Spring.StiffnessMediumLow * config.animationSpeed
                animatedIndex.animateTo(target, spring(dampingRatio = damping, stiffness = stiffness))
            }
        }
    }

    BoxWithConstraints(
        modifier = modifier.height(64.dp)
    ) {
        val count = tabs.size.coerceAtLeast(1)
        val density = LocalDensity.current
        val innerWidthDp = maxWidth - 8.dp
        val containerWidthPx = with(density) { innerWidthDp.toPx() }.coerceAtLeast(1f)
        val tabWidthDp = innerWidthDp / count
        val tabWidthPx = containerWidthPx / count

        val travelFrac = abs(animatedIndex.value - selectedIndex.toFloat()).coerceIn(0f, 1f)
        val stretchX = if (reduceMotion) 1f else (1f + travelFrac * 0.16f + (if (isDragging) 0.08f else 0f))
        val stretchY = if (reduceMotion) 1f else (1f + travelFrac * 0.05f)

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
            // Liquid Glass droplet lens indicator (shares external sibling backdrop; never self-nested)
            Box(
                Modifier
                    .offset { IntOffset(indicatorOffsetPx, 0) }
                    .width(tabWidthDp)
                    .fillMaxHeight()
                    .liquidGlassSurface(
                        backdrop = backdrop,
                        config = config.copy(
                            rimShine = (config.rimShine * 1.15f).coerceAtMost(1f),
                            chromaticDispersion = (config.chromaticDispersion * 1.25f).coerceAtMost(1f)
                        ),
                        shape = { Capsule() },
                        colorAccurateMode = colorAccurateMode,
                        scaleXDeform = stretchX,
                        scaleYDeform = stretchY,
                        extraSurfaceTint = Color.White.copy(alpha = if (colorAccurateMode) 0.14f else 0.10f),
                        surfaceVeilOverride = 0.05f
                    )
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
                                        animatedIndex.animateTo(snapped.toFloat(), spring(0.58f, 340f))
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
                    val palette = LocalSeeLutColors.current
                    val itemColor by animateColorAsState(
                        targetValue = if (isSelected) Color.White else Color.White.copy(alpha = 0.65f),
                        label = "tabColor"
                    )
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
                            colorFilter = ColorFilter.tint(if (isSelected) palette.accent else itemColor),
                            modifier = Modifier.size(20.dp)
                        )
                        BasicText(
                            text = tab.label,
                            style = TextStyle(
                                color = if (isSelected) palette.accent else itemColor,
                                fontSize = 10.5.sp,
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
 * Reusable Morphing Clear Liquid Glass Segmented Pill (Cube 33|64, Lift|Gamma|Gain|Offset, etc.)
 */
@Composable
fun LiquidGlassMorphSegmentedPill(
    labels: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    backdrop: Backdrop,
    config: GlassConfig,
    modifier: Modifier = Modifier,
    heightDp: Dp = 40.dp,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val animatedIdx = remember { Animatable(selectedIndex.toFloat()) }

    LaunchedEffect(selectedIndex, reduceMotion, config.animationSpeed) {
        if (reduceMotion) animatedIdx.snapTo(selectedIndex.toFloat())
        else animatedIdx.animateTo(
            selectedIndex.toFloat(),
            spring(dampingRatio = 0.62f, stiffness = 360f * config.animationSpeed)
        )
    }

    BoxWithConstraints(modifier = modifier.height(heightDp)) {
        val count = labels.size.coerceAtLeast(1)
        val density = LocalDensity.current
        val innerWidthDp = maxWidth - 6.dp
        val innerPx = with(density) { innerWidthDp.toPx() }.coerceAtLeast(1f)
        val segDp = innerWidthDp / count
        val segPx = innerPx / count
        val travel = abs(animatedIdx.value - selectedIndex.toFloat()).coerceIn(0f, 1f)

        Box(
            modifier = Modifier
                .fillMaxSize()
                .liquidGlassSurface(
                    backdrop = backdrop,
                    config = config,
                    shape = { Capsule() },
                    colorAccurateMode = colorAccurateMode
                )
                .padding(3.dp)
        ) {
            Box(
                Modifier
                    .offset { IntOffset((animatedIdx.value * segPx).roundToInt(), 0) }
                    .width(segDp)
                    .fillMaxHeight()
                    .graphicsLayer {
                        scaleX = 1f + travel * 0.14f
                        scaleY = 1f + travel * 0.04f
                    }
                    .clip(Capsule())
                    .background(
                        if (colorAccurateMode) palette.accent.copy(alpha = 0.25f)
                        else Color.White.copy(alpha = 0.16f)
                    )
                    .border(0.6.dp, Color.White.copy(alpha = 0.35f), Capsule())
            )
            Row(modifier = Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                labels.forEachIndexed { idx, label ->
                    val selected = idx == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(Capsule())
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    onSelect(idx)
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            text = label,
                            style = SeeLutType.Caption.copy(
                                color = if (selected) Color.White else palette.labelSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

/**
 * PeekLUT-style Clear Liquid Glass tool pill with active glowing cyan state & modified dot.
 */
@Composable
fun LiquidGlassToolChip(
    label: String,
    isSelected: Boolean,
    isModified: Boolean,
    backdrop: Backdrop,
    config: GlassConfig,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colorAccurateMode: Boolean = false,
    reduceMotion: Boolean = false
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.93f else 1f,
        animationSpec = if (reduceMotion) spring(stiffness = Spring.StiffnessHigh)
        else spring(dampingRatio = 0.58f, stiffness = 420f * config.animationSpeed),
        label = "chipScale"
    )

    val tint = if (isSelected) palette.accent.copy(alpha = 0.80f) else Color.White.copy(alpha = 0.09f)

    Box(
        modifier = modifier
            .height(36.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                config = config,
                shape = { Capsule() },
                colorAccurateMode = colorAccurateMode,
                pressScale = scale,
                extraSurfaceTint = tint,
                enableBackdropShader = false
            )
            .clickable(
                interactionSource = interaction,
                indication = null,
                role = Role.Button,
                onClick = {
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    CameraSoundEngine.playDialTick(1.06f)
                    onClick()
                }
            )
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            BasicText(
                text = label,
                style = SeeLutType.Caption.copy(
                    color = Color.White,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Medium
                ),
                maxLines = 1
            )
            if (isModified) {
                Box(
                    Modifier
                        .size(5.dp)
                        .clip(CircleShape)
                        .background(if (isSelected) Color.White else palette.accent)
                )
            }
        }
    }
}

/**
 * Slider with self-contained trackBackdrop (zero external backdrop recursion),
 * floating Clear Liquid Glass lens knob, PeekLUT right-aligned numeric label, and double-tap reset.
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
    val latestRange by rememberUpdatedState(valueRange)
    val latestDefault by rememberUpdatedState(defaultValue)
    val latestOnValueChange by rememberUpdatedState(onValueChange)
    var lastDetentBucket by remember { mutableIntStateOf(-1) }

    val span = (valueRange.endInclusive - valueRange.start).coerceAtLeast(1e-5f)
    val progress = ((value - valueRange.start) / span).coerceIn(0f, 1f)

    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText(
                text = label,
                style = SeeLutType.Caption.copy(color = Color.White.copy(alpha = 0.88f), fontWeight = FontWeight.Medium)
            )
            BasicText(
                text = valueFormatter(value),
                style = SeeLutType.Caption.copy(
                    color = if (isDragging) palette.accent else palette.labelSecondary,
                    fontWeight = FontWeight.SemiBold
                )
            )
        }

        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(34.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            val density = LocalDensity.current
            val trackWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val thumbSizeDp = if (isDragging) 24.dp else 20.dp
            val thumbSizePx = with(density) { thumbSizeDp.toPx() }
            val usablePx = (trackWidthPx - thumbSizePx).coerceAtLeast(1f)
            val thumbX = (usablePx * progress).roundToInt()

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(Capsule())
                    .background(Color.White.copy(alpha = 0.14f))
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val defProg = ((defaultValue - valueRange.start) / span).coerceIn(0f, 1f)
                    val startX = min(defProg, progress) * size.width
                    val endX = kotlin.math.max(defProg, progress) * size.width
                    val activeW = (endX - startX).coerceAtLeast(2f)
                    if (defProg <= 0.02f) {
                        drawRect(
                            brush = Brush.horizontalGradient(listOf(palette.accent, Color.White)),
                            size = size.copy(width = (progress * size.width).coerceAtLeast(2f))
                        )
                    } else {
                        drawRect(
                            color = palette.accent,
                            topLeft = Offset(startX, 0f),
                            size = size.copy(width = activeW)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.45f),
                            radius = 3.dp.toPx(),
                            center = Offset(defProg * size.width, size.height / 2f),
                            style = Fill
                        )
                    }
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectTapGestures(
                            onDoubleTap = {
                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                CameraSoundEngine.playApertureDetent()
                                latestOnValueChange(latestDefault)
                            },
                            onTap = { pos ->
                                val r = latestRange
                                val s = (r.endInclusive - r.start).coerceAtLeast(1e-5f)
                                val norm = ((pos.x - thumbSizePx * 0.5f) / usablePx).coerceIn(0f, 1f)
                                CameraSoundEngine.playDialTick()
                                latestOnValueChange(r.start + norm * s)
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(
                            onDragStart = {
                                isDragging = true
                                lastDetentBucket = -1
                            },
                            onDragEnd = { isDragging = false },
                            onDragCancel = { isDragging = false },
                            onHorizontalDrag = { change, dragAmount ->
                                change.consume()
                                val r = latestRange
                                val s = (r.endInclusive - r.start).coerceAtLeast(1e-5f)
                                val deltaVal = (dragAmount / usablePx) * s
                                val next = (currentVal + deltaVal).coerceIn(r.start, r.endInclusive)
                                currentVal = next
                                val bucket = (((next - r.start) / s) * 20f).roundToInt()
                                if (bucket != lastDetentBucket) {
                                    lastDetentBucket = bucket
                                    CameraSoundEngine.playDialTick(0.95f + (bucket / 20f) * 0.2f)
                                }
                                latestOnValueChange(next)
                            }
                        )
                    }
            )

            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbX, 0) }
                    .size(thumbSizeDp)
                    .graphicsLayer {
                        val s = if (isDragging) 1.12f else 1f
                        scaleX = s
                        scaleY = s
                    }
                    .clip(CircleShape)
                    .background(
                        Brush.radialGradient(
                            listOf(
                                Color.White,
                                Color(0xFFE5F6FF).copy(alpha = if (isDragging) 0.90f else 0.96f),
                                Color(0xFF8BD8FF).copy(alpha = 0.72f)
                            )
                        )
                    )
                    .border(
                        width = 0.9.dp,
                        color = if (isDragging) palette.accent else Color.White.copy(alpha = 0.85f),
                        shape = CircleShape
                    )
            )
        }
    }
}

/**
 * Clean fluid Clear Liquid Glass Toggle Switch (used in Masks & Batch Edit).
 */
@Composable
fun LiquidGlassSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val haptic = LocalHapticFeedback.current
    val thumbOffset by animateDpAsState(
        targetValue = if (checked) 20.dp else 2.dp,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 420f),
        label = "swOffset"
    )
    val trackColor by animateColorAsState(
        targetValue = if (checked) palette.accent else Color.White.copy(alpha = 0.18f),
        label = "swTrack"
    )
    Box(
        modifier = modifier
            .width(46.dp)
            .height(26.dp)
            .clip(Capsule())
            .background(trackColor)
            .border(0.7.dp, Color.White.copy(alpha = if (checked) 0.4f else 0.2f), Capsule())
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                role = Role.Switch
            ) {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onCheckedChange(!checked)
            },
        contentAlignment = Alignment.CenterStart
    ) {
        Box(
            modifier = Modifier
                .offset(x = thumbOffset)
                .size(22.dp)
                .clip(CircleShape)
                .background(Color.White)
        )
    }
}

/**
 * Clear Liquid Glass Panel/Card container for tool sheets, modals, and popovers.
 */
@Composable
fun StudioCard(
    modifier: Modifier = Modifier,
    backdrop: Backdrop? = null,
    config: GlassConfig = GlassConfig.Clear,
    cornerRadiusDp: Dp = 24.dp,
    colorAccurateMode: Boolean = false,
    extraTint: Color = Color.Unspecified,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalSeeLutColors.current
    val shape = remember(cornerRadiusDp) { RoundedCornerShape(cornerRadiusDp) }
    val cardMod = if (backdrop != null && !colorAccurateMode) {
        modifier.liquidGlassSurface(
            backdrop = backdrop,
            config = config.copy(cornerRadiusDp = cornerRadiusDp.value),
            shape = { shape },
            colorAccurateMode = false,
            extraSurfaceTint = extraTint,
            surfaceVeilOverride = (config.surfaceVeilAlpha() + 0.14f).coerceIn(0.16f, 0.88f)
        )
    } else {
        modifier
            .clip(shape)
            .background(palette.elevatedSurface)
            .border(0.6.dp, palette.hairline, shape)
    }
    Column(
        modifier = cardMod.padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        content = content
    )
}
