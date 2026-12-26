package com.seelut.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.*
import com.seelut.app.project.ExportImageFormat
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.SavedPreset
import com.seelut.app.render.RenderJobRecord
import com.seelut.app.ui.glass.*
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

@Composable
fun EditorScreen(
    isVideo: Boolean,
    stageController: GlMediaStageController,
    mediaAspect: Float,
    sourceThumb: Bitmap?,
    scopes: ScopesData,
    scopeMode: ScopeMode,
    onCycleScopeMode: () -> Unit,
    grade: ColorGradeParams,
    onGradeChange: (ColorGradeParams) -> Unit,
    canUndo: Boolean,
    canRedo: Boolean,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onResetAll: () -> Unit,
    renderer: GlesColorRenderer,
    renderJobs: List<RenderJobRecord> = emptyList(),
    onOpenRenderQueue: () -> Unit = {},
    onEnqueueBackgroundVideo: () -> Unit = {},
    onEnqueueBackgroundImage: (ExportImageFormat) -> Unit = {},
    onOpenAiMatch: () -> Unit = {},
    onOpenMcpHub: () -> Unit = {},
    luts: List<Lut3D>,
    presets: List<SavedPreset>,
    keepColorSpaceOnPresets: Boolean,
    onToggleKeepColorSpaceOnPresets: () -> Unit,
    onSavePreset: (String) -> Unit,
    onApplyPreset: (SavedPreset) -> Unit,
    onDeletePreset: (SavedPreset) -> Unit,
    onImportLut: () -> Unit,
    onExportCube: (Int) -> Unit,
    onExportImage: (ExportImageFormat) -> Unit,
    onExportVideo: () -> Unit,
    onExportVideoStill: () -> Unit,
    exportProgress: Float?,
    splitEnabled: Boolean,
    splitAxis: Int,
    splitPosition: Float,
    onToggleSplit: () -> Unit,
    onSplitAxisChange: (Int) -> Unit,
    onSplitPositionChange: (Float) -> Unit,
    // Video controls
    videoDurationMs: Long,
    videoPositionMs: Long,
    isPlaying: Boolean,
    isMuted: Boolean,
    onTogglePlay: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onToggleMute: () -> Unit,
    // Navigation & Modals
    onBack: () -> Unit,
    onChangeMedia: () -> Unit,
    onOpenSettings: () -> Unit,
    showMaskOverlayTint: Boolean,
    onToggleMaskOverlayTint: () -> Unit,
    statusMessage: String?,
    showTour: Boolean,
    onDismissTour: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean
) {
    val palette = LocalSeeLutColors.current
    val stageBackdrop = rememberLayerBackdrop()

    var activeCategory by remember { mutableStateOf(EditorCategory.COLOR_TONE) }
    var activeColorTool by remember { mutableStateOf(ColorToneTool.BALANCE) }
    var activeFilmTool by remember { mutableStateOf(FilmTool.FILM_LOOK) }
    var activeEffectTool by remember { mutableStateOf(EffectTool.BLOOM) }
    var drawerExpanded by remember { mutableStateOf(true) }

    var showMorePopover by remember { mutableStateOf(false) }
    var showExportDialog by remember { mutableStateOf(false) }
    var showSavePresetPrompt by remember { mutableStateOf(false) }
    var infoDialogContent by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Node-aware editing projection: all tool drawers edit either flat grade or selected DaVinci node
    val editingGrade = remember(grade) { grade.activeEditingGrade() }
    val onNodeGradeEdit: (ColorGradeParams) -> Unit = { next ->
        onGradeChange(grade.withEditedNodeParams(next))
    }

    LaunchedEffect(activeCategory) {
        if (activeCategory == EditorCategory.NODES && !grade.nodeWorkflow.enabled) {
            onGradeChange(grade.copy(nodeWorkflow = NodeGraphEngine.ensureInitialized(grade)))
        }
    }

    // Mask Editing State (scoped cleanly to active editing node)
    val maskLayers = editingGrade.effectiveMaskLayers()
    var selectedMaskId by remember { mutableStateOf<String?>(null) }
    var showMaskAdjustments by remember { mutableStateOf(false) }
    var brushEraseMode by remember { mutableStateOf(false) }
    var brushSize by remember { mutableFloatStateOf(0.06f) }
    val selectedMask = maskLayers.firstOrNull { it.id == selectedMaskId } ?: maskLayers.firstOrNull()

    val density = LocalDensity.current
    var topOverlayHeightPx by remember { mutableIntStateOf(0) }
    var bottomOverlayHeightPx by remember { mutableIntStateOf(0) }
    val measuredTopDp = with(density) { topOverlayHeightPx.toDp() }
    val measuredBottomDp = with(density) { bottomOverlayHeightPx.toDp() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.baseBackground)
    ) {
        // LAYER 1 (captured by sibling Clear Liquid Glass overlays): Cinema Viewfinder + Media Stage
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(stageBackdrop)
        ) {
            if (!colorAccurateMode) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(palette.accent.copy(alpha = 0.08f), Color.Transparent)
                            )
                        )
                )
            }

            // Centered Preview Media Stage strictly fitted inside measured top..bottom safe bounds (0 overlap)
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding()
                    .padding(
                        top = measuredTopDp + 4.dp,
                        bottom = measuredBottomDp + 6.dp,
                        start = 6.dp,
                        end = 6.dp
                    ),
                contentAlignment = Alignment.Center
            ) {
                val safeAspect = mediaAspect.coerceIn(0.45f, 2.4f)
                val availAspect = (maxWidth.value / maxHeight.value.coerceAtLeast(1f)).coerceIn(0.2f, 5f)
                val stageSizeModifier = if (safeAspect >= availAspect) {
                    Modifier.fillMaxWidth().aspectRatio(safeAspect)
                } else {
                    Modifier.fillMaxHeight().aspectRatio(safeAspect, matchHeightConstraintsFirst = true)
                }
                Box(modifier = stageSizeModifier) {
                    GlMediaStageSurface(
                        controller = stageController,
                        modifier = Modifier.fillMaxSize()
                    )

                    // Subtle tactile Leica / Cinema camera viewfinder reticle corner brackets
                    ViewfinderCornerBrackets(
                        accentColor = if (isPlaying) palette.cinemaRed else palette.brassAmber.copy(alpha = 0.72f),
                        modifier = Modifier.fillMaxSize()
                    )

                    // Interactive Mask Canvas Overlay (Linear / Radial / Draw / Rect)
                    if (activeCategory == EditorCategory.MASKS && selectedMask != null && selectedMask.enabled) {
                        InteractiveMaskOverlay(
                            layer = selectedMask,
                            brushSize = brushSize,
                            brushEraseMode = brushEraseMode,
                            onUpdateLayer = { updated ->
                                val next = maskLayers.map { if (it.id == updated.id) updated else it }
                                onNodeGradeEdit(editingGrade.copy(maskLayers = next))
                            }
                        )
                    }

                    // Interactive Crop Frame Overlay
                    if (activeCategory == EditorCategory.CROP) {
                        InteractiveCropOverlay(crop = grade.crop) { nextCrop ->
                            onGradeChange(grade.copy(crop = nextCrop))
                        }
                    }

                    // Split Compare Overlay (Vertical or Horizontal)
                    if (splitEnabled) {
                        SplitCompareOverlay(
                            splitAxis = splitAxis,
                            splitPosition = splitPosition,
                            onPositionChange = onSplitPositionChange
                        )
                    }
                }
            }
        }

        // LAYER 2: Top Floating Clear Liquid Glass Toolbar (`<-` left + `[Undo, Compare, Save, More]` + `Export` right)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .onSizeChanged { topOverlayHeightPx = it.height }
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                LiquidGlassIconCircleButton(
                    iconRes = R.drawable.ic_back,
                    contentDescription = "Back to Projects",
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    sizeDp = 44.dp,
                    iconSizeDp = 19.dp,
                    onClick = onBack,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion
                )

                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    LiquidGlassActionCapsule(
                        actions = listOf(
                            CapsuleActionItem(R.drawable.ic_undo, "Undo", enabled = canUndo) { onUndo() },
                            CapsuleActionItem(R.drawable.ic_compare, "Before / After Split", isActive = splitEnabled) { onToggleSplit() },
                            CapsuleActionItem(R.drawable.ic_bookmark_add, "Save Preset") { showSavePresetPrompt = true },
                            CapsuleActionItem(R.drawable.ic_more, "More Options", isActive = showMorePopover) { showMorePopover = !showMorePopover }
                        ),
                        backdrop = stageBackdrop,
                        config = glassConfig,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )

                    LiquidGlassIconCircleButton(
                        iconRes = R.drawable.ic_export,
                        contentDescription = "Export Media",
                        backdrop = stageBackdrop,
                        config = glassConfig,
                        sizeDp = 44.dp,
                        iconSizeDp = 19.dp,
                        onClick = { showExportDialog = true },
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )
                }
            }

            // Non-overlapping Scope + Retro Camera Lens Telemetry + Status Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                    Row(
                        modifier = Modifier
                            .clip(Capsule())
                            .background(Color.Black.copy(alpha = 0.52f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), Capsule())
                            .padding(horizontal = 9.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            Modifier
                                .size(6.dp)
                                .clip(CircleShape)
                                .background(if (isPlaying) palette.cinemaRed else palette.brassAmber)
                        )
                        BasicText(
                            text = if (isVideo) {
                                "CINE ${if (isPlaying) "REC" else "STBY"} • ${editingGrade.lutName ?: "LOG"}"
                            } else {
                                "35MM • ${editingGrade.lutName ?: "RAW"}"
                            },
                            style = SeeLutType.MonoTelemetry.copy(color = Color.White.copy(alpha = 0.90f))
                        )
                    }
                    FloatingRenderQueueHud(
                        jobs = renderJobs,
                        onClick = onOpenRenderQueue
                    )
                    if (statusMessage != null) {
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(Color.Black.copy(alpha = 0.78f))
                                .border(0.6.dp, palette.accent.copy(alpha = 0.65f), Capsule())
                                .padding(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            BasicText(statusMessage, style = SeeLutType.Caption.copy(color = Color.White))
                        }
                    }
                }

                FloatingScopeWidget(
                    scopes = scopes,
                    mode = scopeMode,
                    onCycleMode = onCycleScopeMode
                )
            }

            if (showTour) {
                StudioCard(
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    cornerRadiusDp = 18.dp,
                    colorAccurateMode = colorAccurateMode
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText("Quick Guide", style = SeeLutType.Callout.copy(color = palette.accent, fontWeight = FontWeight.Bold))
                        BasicText("Dismiss", style = SeeLutType.Caption.copy(color = Color.White), modifier = Modifier.clickable(onClick = onDismissTour))
                    }
                    BasicText(
                        "• Tap top Scope to cycle Histogram, Parade, Waveform & Vectorscope.\n" +
                            "• Spin the 3D roller beside the Color Wheel for tactile Luma stops.\n" +
                            "• Tap category icons below: Color & Tone, Film, Effects, Presets, Masks, Crop & 3D LUT.",
                        style = SeeLutType.Caption.copy(color = Color.White)
                    )
                }
            }
        }

        // LAYER 3: Bottom Playback Bar + Floating Mask Circles + Expandable Tool Drawer + 2-Row Dock
        Column(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .onSizeChanged { bottomOverlayHeightPx = it.height }
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Video Playback Pill Bar (matching screenshot 205607)
            if (isVideo) {
                VideoPlaybackGlassBar(
                    durationMs = videoDurationMs,
                    positionMs = videoPositionMs,
                    isPlaying = isPlaying,
                    isMuted = isMuted,
                    onTogglePlay = onTogglePlay,
                    onSeekMs = onSeekMs,
                    onToggleMute = onToggleMute,
                    backdrop = stageBackdrop,
                    glassConfig = glassConfig,
                    colorAccurateMode = colorAccurateMode
                )
            }

            // Floating Quick Mask Action Circles (Target, Diamond Overlay, Sliders Adjustments - matching 205707/205709)
            if (activeCategory == EditorCategory.MASKS) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 6.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (selectedMask != null) {
                            LiquidGlassIconCircleButton(
                                iconRes = R.drawable.ic_target,
                                contentDescription = "Center Mask",
                                backdrop = stageBackdrop,
                                config = glassConfig,
                                sizeDp = 42.dp,
                                iconSizeDp = 18.dp,
                                onClick = {
                                    val next = maskLayers.map {
                                        if (it.id == selectedMask.id) it.copy(centerX = 0.5f, centerY = 0.5f, angleDeg = 0f, radiusX = 0.34f, radiusY = 0.34f)
                                        else it
                                    }
                                    onNodeGradeEdit(editingGrade.copy(maskLayers = next))
                                },
                                colorAccurateMode = colorAccurateMode,
                                reduceMotion = reduceMotion
                            )
                        }
                        LiquidGlassIconCircleButton(
                            iconRes = R.drawable.ic_diamond,
                            contentDescription = "Toggle Mask Red Tint",
                            backdrop = stageBackdrop,
                            config = glassConfig,
                            sizeDp = 42.dp,
                            iconSizeDp = 18.dp,
                            isActive = showMaskOverlayTint,
                            onClick = onToggleMaskOverlayTint,
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                        LiquidGlassIconCircleButton(
                            iconRes = R.drawable.ic_sliders,
                            contentDescription = "Mask Adjustments",
                            backdrop = stageBackdrop,
                            config = glassConfig,
                            sizeDp = 42.dp,
                            iconSizeDp = 18.dp,
                            isActive = showMaskAdjustments,
                            onClick = {
                                drawerExpanded = true
                                showMaskAdjustments = !showMaskAdjustments
                            },
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                    }
                }
            }

            // Expandable Clear Liquid Glass Tool Sheet
            AnimatedVisibility(
                visible = drawerExpanded,
                enter = expandVertically(spring(0.75f, 380f)) + fadeIn(),
                exit = shrinkVertically(spring(0.85f, 440f)) + fadeOut()
            ) {
                StudioCard(
                    backdrop = stageBackdrop,
                    config = glassConfig,
                    cornerRadiusDp = 24.dp,
                    colorAccurateMode = colorAccurateMode,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (activeCategory != EditorCategory.NODES && grade.nodeWorkflow.enabled) {
                        ActiveNodeJumpBar(
                            graph = grade.nodeWorkflow,
                            onSelectNode = { id ->
                                onGradeChange(grade.copy(nodeWorkflow = grade.nodeWorkflow.copy(selectedNodeId = id)))
                            },
                            onToggleBypass = { id ->
                                val nxtNodes = grade.nodeWorkflow.nodes.map {
                                    if (it.id == id) it.copy(bypassed = !it.bypassed) else it
                                }
                                onGradeChange(grade.copy(nodeWorkflow = grade.nodeWorkflow.copy(nodes = nxtNodes)))
                            },
                            onOpenNodesTab = {
                                activeCategory = EditorCategory.NODES
                                drawerExpanded = true
                            }
                        )
                    }
                    when (activeCategory) {
                        EditorCategory.COLOR_TONE -> ColorToneDrawerContent(
                            tool = activeColorTool,
                            grade = editingGrade,
                            luts = luts,
                            sourceThumb = sourceThumb,
                            scopes = scopes,
                            onGradeChange = onNodeGradeEdit,
                            onImportLut = onImportLut,
                            onShowInfo = { t, b -> infoDialogContent = t to b },
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                        EditorCategory.FILM -> FilmEmulationDrawerContent(
                            tool = activeFilmTool,
                            grade = editingGrade,
                            onGradeChange = onNodeGradeEdit,
                            onShowInfo = { t, b -> infoDialogContent = t to b },
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                        EditorCategory.EFFECTS -> OpticalEffectsDrawerContent(
                            tool = activeEffectTool,
                            grade = editingGrade,
                            onGradeChange = onNodeGradeEdit,
                            onShowInfo = { t, b -> infoDialogContent = t to b },
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                        EditorCategory.NODES -> NodeGraphEditorPanel(
                            grade = grade,
                            luts = luts,
                            sourceThumb = sourceThumb,
                            renderer = renderer,
                            onGradeChange = onGradeChange,
                            onJumpToGradeDrawer = {
                                activeCategory = EditorCategory.COLOR_TONE
                                drawerExpanded = true
                            },
                            onOpenAiMatch = onOpenAiMatch,
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                        EditorCategory.PRESETS -> PresetsDrawerContent(
                            presets = presets,
                            sourceThumb = sourceThumb,
                            onSaveCurrentLook = { showSavePresetPrompt = true },
                            onApplyPreset = onApplyPreset,
                            onDeletePreset = onDeletePreset,
                            onShowInfo = { t, b -> infoDialogContent = t to b }
                        )
                        EditorCategory.MASKS -> PeekLutMasksAndLayersPanel(
                            grade = editingGrade,
                            selectedMaskId = selectedMask?.id,
                            onSelectMask = { id -> selectedMaskId = id },
                            onGradeChange = onNodeGradeEdit,
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode,
                            showMaskAdjustments = showMaskAdjustments,
                            onShowMaskAdjustmentsChange = { showMaskAdjustments = it },
                            brushEraseMode = brushEraseMode,
                            onBrushEraseModeChange = { brushEraseMode = it },
                            brushSize = brushSize,
                            onBrushSizeChange = { brushSize = it }
                        )
                        EditorCategory.CROP -> CropGeometryDrawerContent(
                            grade = grade,
                            onGradeChange = onGradeChange,
                            onShowInfo = { t, b -> infoDialogContent = t to b },
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                        EditorCategory.CUBE_EXPORT -> ExportLutDrawerContent(
                            previewBitmap = sourceThumb,
                            onExportCube = onExportCube,
                            backdrop = stageBackdrop,
                            glassConfig = glassConfig,
                            colorAccurateMode = colorAccurateMode
                        )
                    }
                }
            }

            // Bottom 2-Row Clear Liquid Glass Dock (Tool Chips + 7 Category Icons matching 205607..205727)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .liquidGlassSurface(
                        backdrop = stageBackdrop,
                        config = glassConfig.copy(cornerRadiusDp = 24f),
                        shape = { RoundedCornerShape(24.dp) },
                        colorAccurateMode = colorAccurateMode
                    )
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                // Row 2: Context Tool Chips (when in Color/Tone, Film, or Effects)
                if (activeCategory in setOf(EditorCategory.COLOR_TONE, EditorCategory.FILM, EditorCategory.EFFECTS)) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        when (activeCategory) {
                            EditorCategory.COLOR_TONE -> ColorToneTool.entries.forEach { t ->
                                val selected = drawerExpanded && activeColorTool == t
                                LiquidGlassToolChip(
                                    label = t.label,
                                    isSelected = selected,
                                    isModified = t.isModified(editingGrade),
                                    backdrop = stageBackdrop,
                                    config = glassConfig,
                                    onClick = {
                                        if (activeColorTool == t) drawerExpanded = !drawerExpanded
                                        else {
                                            activeColorTool = t
                                            drawerExpanded = true
                                        }
                                    },
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion
                                )
                            }
                            EditorCategory.FILM -> FilmTool.entries.forEach { t ->
                                val selected = drawerExpanded && activeFilmTool == t
                                LiquidGlassToolChip(
                                    label = t.label,
                                    isSelected = selected,
                                    isModified = t.isModified(editingGrade),
                                    backdrop = stageBackdrop,
                                    config = glassConfig,
                                    onClick = {
                                        if (activeFilmTool == t) drawerExpanded = !drawerExpanded
                                        else {
                                            activeFilmTool = t
                                            drawerExpanded = true
                                        }
                                    },
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion
                                )
                            }
                            EditorCategory.EFFECTS -> EffectTool.entries.forEach { t ->
                                val selected = drawerExpanded && activeEffectTool == t
                                LiquidGlassToolChip(
                                    label = t.label,
                                    isSelected = selected,
                                    isModified = t.isModified(editingGrade),
                                    backdrop = stageBackdrop,
                                    config = glassConfig,
                                    onClick = {
                                        if (activeEffectTool == t) drawerExpanded = !drawerExpanded
                                        else {
                                            activeEffectTool = t
                                            drawerExpanded = true
                                        }
                                    },
                                    colorAccurateMode = colorAccurateMode,
                                    reduceMotion = reduceMotion
                                )
                            }
                            else -> Unit
                        }
                    }
                }

                // Row 1: 8 Category Icons (including DaVinci Nodes Workflow)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    EditorCategory.entries.forEach { cat ->
                        val selected = cat == activeCategory
                        val catTint = when {
                            selected && cat == EditorCategory.COLOR_TONE -> Color.White
                            selected -> palette.accent
                            cat == EditorCategory.NODES -> palette.brassAmber
                            cat == EditorCategory.FILM -> Color(0xFFFFB74D).copy(alpha = 0.85f)
                            cat == EditorCategory.EFFECTS -> Color(0xFF7BE8FF).copy(alpha = 0.85f)
                            cat == EditorCategory.CUBE_EXPORT -> Color(0xFF8CFF9B).copy(alpha = 0.85f)
                            else -> Color.White.copy(alpha = 0.72f)
                        }
                        Box(
                            modifier = Modifier
                                .size(36.dp)
                                .clip(CircleShape)
                                .background(if (selected) palette.accent.copy(alpha = 0.24f) else Color.Transparent)
                                .border(
                                    width = if (selected) 1.dp else 0.dp,
                                    color = if (selected) palette.accent else Color.Transparent,
                                    shape = CircleShape
                                )
                                .clickable {
                                    if (activeCategory == cat) {
                                        drawerExpanded = !drawerExpanded
                                    } else {
                                        activeCategory = cat
                                        drawerExpanded = true
                                    }
                                },
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(cat.iconRes),
                                contentDescription = cat.label,
                                colorFilter = ColorFilter.tint(catTint),
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Floating 'More ...' Clear Liquid Glass Popover (matching screenshot 205754)
        AnimatedVisibility(
            visible = showMorePopover,
            enter = fadeIn() + scaleIn(initialScale = 0.92f),
            exit = fadeOut() + scaleOut(targetScale = 0.94f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 64.dp, end = 66.dp)
        ) {
            StudioCard(
                backdrop = stageBackdrop,
                config = glassConfig,
                cornerRadiusDp = 20.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier.width(248.dp)
            ) {
                PopoverCheckRow("Vertical comparison", splitAxis == 0) {
                    onSplitAxisChange(0)
                    showMorePopover = false
                }
                PopoverCheckRow("Horizontal comparison", splitAxis == 1) {
                    onSplitAxisChange(1)
                    showMorePopover = false
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
                PopoverCheckRow("Keep Color Space on Presets", keepColorSpaceOnPresets) {
                    onToggleKeepColorSpaceOnPresets()
                    showMorePopover = false
                }
                PopoverActionRow("Scope: ${scopeMode.label} (Tap)") {
                    onCycleScopeMode()
                }
                if (canRedo) {
                    PopoverActionRow("Redo Last Step") {
                        onRedo()
                        showMorePopover = false
                    }
                }
                PopoverActionRow("Reset All Adjustments", color = palette.destructive) {
                    onResetAll()
                    showMorePopover = false
                }
                Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.12f)))
                PopoverActionRow("AI Match from Reference...", color = palette.brassAmber) {
                    showMorePopover = false
                    onOpenAiMatch()
                }
                PopoverActionRow("AI MCP Server & Tools", color = palette.accent) {
                    showMorePopover = false
                    onOpenMcpHub()
                }
                PopoverActionRow("Settings") {
                    showMorePopover = false
                    onOpenSettings()
                }
                PopoverActionRow("Change media") {
                    showMorePopover = false
                    onChangeMedia()
                }
            }
        }
    }

    // Export Modal Bottom Sheet matching screenshot 205758 + Background Cloud Render Queue
    if (showExportDialog) {
        ExportModalSheet(
            isVideo = isVideo,
            exportProgress = exportProgress,
            onEnqueueBackgroundVideo = {
                CameraSoundEngine.playShutterSnap()
                showExportDialog = false
                onEnqueueBackgroundVideo()
            },
            onEnqueueBackgroundImage = { fmt ->
                CameraSoundEngine.playShutterSnap()
                showExportDialog = false
                onEnqueueBackgroundImage(fmt)
            },
            onExportVideo = {
                CameraSoundEngine.playShutterSnap()
                onExportVideo()
            },
            onExportVideoStill = {
                CameraSoundEngine.playShutterSnap()
                showExportDialog = false
                onExportVideoStill()
            },
            onExportImage = { fmt ->
                CameraSoundEngine.playShutterSnap()
                showExportDialog = false
                onExportImage(fmt)
            },
            onExportCube33 = {
                CameraSoundEngine.playShutterSnap()
                showExportDialog = false
                onExportCube(33)
            },
            onDismiss = { showExportDialog = false },
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode
        )
    }

    if (showSavePresetPrompt) {
        TextPromptDialog(
            title = "Save Preset Look",
            initialValue = grade.lutName ?: "Custom Look",
            confirmLabel = "Save",
            onDismiss = { showSavePresetPrompt = false },
            onConfirm = { name ->
                onSavePreset(name)
                showSavePresetPrompt = false
            }
        )
    }

    infoDialogContent?.let { (title, body) ->
        Dialog(onDismissRequest = { infoDialogContent = null }) {
            StudioCard(cornerRadiusDp = 22.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
                BasicText(title, style = SeeLutType.Title.copy(color = Color.White))
                BasicText(body, style = SeeLutType.Body.copy(color = palette.labelSecondary))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(Capsule())
                        .background(palette.accent)
                        .clickable { infoDialogContent = null }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { BasicText("OK", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
            }
        }
    }
}

@Composable
private fun VideoPlaybackGlassBar(
    durationMs: Long,
    positionMs: Long,
    isPlaying: Boolean,
    isMuted: Boolean,
    onTogglePlay: () -> Unit,
    onSeekMs: (Long) -> Unit,
    onToggleMute: () -> Unit,
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .height(44.dp)
            .liquidGlassSurface(
                backdrop = backdrop,
                config = glassConfig.copy(cornerRadiusDp = 22f),
                shape = { Capsule() },
                colorAccurateMode = colorAccurateMode
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Image(
            painter = painterResource(if (isPlaying) R.drawable.ic_pause else R.drawable.ic_play),
            contentDescription = if (isPlaying) "Pause" else "Play",
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier
                .size(22.dp)
                .clickable(onClick = onTogglePlay)
        )

        val total = durationMs.coerceAtLeast(1L).toFloat()
        val frac = (positionMs / total).coerceIn(0f, 1f)
        val latestDurationMs by rememberUpdatedState(durationMs)
        val latestOnSeekMs by rememberUpdatedState(onSeekMs)
        Box(
            modifier = Modifier
                .weight(1f)
                .height(26.dp)
                .pointerInput(Unit) {
                    detectTapGestures { pos ->
                        val f = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestOnSeekMs((f * latestDurationMs).toLong())
                    }
                }
                .pointerInput(Unit) {
                    detectHorizontalDragGestures { change, _ ->
                        change.consume()
                        val f = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                        latestOnSeekMs((f * latestDurationMs).toLong())
                    }
                },
            contentAlignment = Alignment.CenterStart
        ) {
            Canvas(Modifier.fillMaxWidth().height(20.dp)) {
                val midY = size.height * 0.5f
                drawLine(Color.White.copy(alpha = 0.25f), Offset(0f, midY), Offset(size.width, midY), strokeWidth = 3.dp.toPx())
                val fillW = frac * size.width
                drawLine(Color.White, Offset(0f, midY), Offset(fillW, midY), strokeWidth = 3.dp.toPx())
                drawCircle(Color.White, radius = 7.dp.toPx(), center = Offset(fillW, midY))
            }
        }

        BasicText(
            text = "${formatMmSs(positionMs)} / ${formatMmSs(durationMs)}",
            style = androidx.compose.ui.text.TextStyle(color = Color.White.copy(alpha = 0.85f), fontSize = 11.sp, fontWeight = FontWeight.Medium)
        )

        Image(
            painter = painterResource(if (isMuted) R.drawable.ic_volume_off else R.drawable.ic_volume_on),
            contentDescription = if (isMuted) "Unmute" else "Mute",
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier
                .size(20.dp)
                .clickable(onClick = onToggleMute)
        )
    }
}

private fun formatMmSs(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val mins = totalSec / 60L
    val secs = totalSec % 60L
    return String.format(Locale.US, "%d:%02d", mins, secs)
}

@Composable
private fun ViewfinderCornerBrackets(accentColor: Color, modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val len = 14.dp.toPx()
        val pad = 6.dp.toPx()
        val strokeW = 1.3.dp.toPx()
        val c = Color.White.copy(alpha = 0.52f)
        val w = size.width
        val h = size.height
        // Top-left & Top-right
        drawLine(c, Offset(pad, pad), Offset(pad + len, pad), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(c, Offset(pad, pad), Offset(pad, pad + len), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(accentColor, Offset(w - pad, pad), Offset(w - pad - len, pad), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(accentColor, Offset(w - pad, pad), Offset(w - pad, pad + len), strokeWidth = strokeW, cap = StrokeCap.Round)
        // Bottom-left & Bottom-right
        drawLine(c, Offset(pad, h - pad), Offset(pad + len, h - pad), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(c, Offset(pad, h - pad), Offset(pad, h - pad - len), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(c, Offset(w - pad, h - pad), Offset(w - pad - len, h - pad), strokeWidth = strokeW, cap = StrokeCap.Round)
        drawLine(c, Offset(w - pad, h - pad), Offset(w - pad, h - pad - len), strokeWidth = strokeW, cap = StrokeCap.Round)
    }
}

@Composable
private fun InteractiveMaskOverlay(
    layer: MaskLayer,
    brushSize: Float,
    brushEraseMode: Boolean,
    onUpdateLayer: (MaskLayer) -> Unit
) {
    val palette = LocalSeeLutColors.current
    var dragMode by remember { mutableIntStateOf(0) } // 0=center move, 1=rim resize/rotate
    var liveBrushNorm by remember { mutableStateOf<Offset?>(null) }

    val latestLayer by rememberUpdatedState(layer)
    val latestBrushSize by rememberUpdatedState(brushSize)
    val latestBrushErase by rememberUpdatedState(brushEraseMode)
    val latestOnUpdate by rememberUpdatedState(onUpdateLayer)

    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(layer.id, layer.type) {
                var isFirstSeg = true
                detectDragGestures(
                    onDragStart = { start ->
                        isFirstSeg = true
                        val cur = latestLayer
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        if (cur.type == MaskShapeType.DRAW) {
                            val nx = (start.x / w).coerceIn(0f, 1f)
                            val ny = (start.y / h).coerceIn(0f, 1f)
                            liveBrushNorm = Offset(nx, ny)
                            val pt = MaskStrokePoint(
                                x = nx,
                                y = ny,
                                radius = latestBrushSize,
                                erase = latestBrushErase,
                                newStroke = true
                            )
                            latestOnUpdate(cur.copy(drawStrokes = (cur.drawStrokes + pt).takeLast(450)))
                            isFirstSeg = false
                        } else if (cur.type == MaskShapeType.LINEAR || cur.type == MaskShapeType.CIRCLE || cur.type == MaskShapeType.RECT) {
                            val distFromCenter = hypot((start.x / w - cur.centerX), (start.y / h - cur.centerY))
                            dragMode = if (distFromCenter > 0.14f) 1 else 0
                        }
                    },
                    onDragEnd = { liveBrushNorm = null },
                    onDragCancel = { liveBrushNorm = null },
                    onDrag = { change, drag ->
                        change.consume()
                        val cur = latestLayer
                        val w = size.width.coerceAtLeast(1).toFloat()
                        val h = size.height.coerceAtLeast(1).toFloat()
                        if (cur.type == MaskShapeType.DRAW) {
                            val nx = (change.position.x / w).coerceIn(0f, 1f)
                            val ny = (change.position.y / h).coerceIn(0f, 1f)
                            liveBrushNorm = Offset(nx, ny)
                            val pt = MaskStrokePoint(
                                x = nx,
                                y = ny,
                                radius = latestBrushSize,
                                erase = latestBrushErase,
                                newStroke = isFirstSeg
                            )
                            isFirstSeg = false
                            latestOnUpdate(cur.copy(drawStrokes = (cur.drawStrokes + pt).takeLast(450)))
                        } else if (dragMode == 1 && cur.type == MaskShapeType.LINEAR) {
                            val cx = cur.centerX * w
                            val cy = cur.centerY * h
                            val angDeg = Math.toDegrees(atan2((change.position.y - cy).toDouble(), (change.position.x - cx).toDouble())).toFloat()
                            val feather = (hypot(change.position.x - cx, change.position.y - cy) / (h * 0.45f)).coerceIn(0.04f, 0.85f)
                            latestOnUpdate(cur.copy(angleDeg = angDeg - 90f, feather = feather))
                        } else if (dragMode == 1 && (cur.type == MaskShapeType.CIRCLE || cur.type == MaskShapeType.RECT)) {
                            val nextRx = kotlin.math.abs(change.position.x / w - cur.centerX).coerceIn(0.06f, 0.85f)
                            val nextRy = kotlin.math.abs(change.position.y / h - cur.centerY).coerceIn(0.06f, 0.85f)
                            latestOnUpdate(cur.copy(radiusX = nextRx, radiusY = nextRy))
                        } else {
                            val nx = (cur.centerX + drag.x / w).coerceIn(0f, 1f)
                            val ny = (cur.centerY + drag.y / h).coerceIn(0f, 1f)
                            latestOnUpdate(cur.copy(centerX = nx, centerY = ny))
                        }
                    }
                )
            }
            .pointerInput(layer.id, layer.type) {
                if (layer.type == MaskShapeType.DRAW) {
                    detectTapGestures { pos ->
                        val cur = latestLayer
                        val pt = MaskStrokePoint(
                            x = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f),
                            y = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f),
                            radius = latestBrushSize,
                            erase = latestBrushErase,
                            newStroke = true
                        )
                        latestOnUpdate(cur.copy(drawStrokes = (cur.drawStrokes + pt).takeLast(450)))
                    }
                }
            }
    ) {
        val w = size.width
        val h = size.height
        val cx = layer.centerX * w
        val cy = layer.centerY * h
        val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 6f), 0f)
        when (layer.type) {
            MaskShapeType.LINEAR -> {
                val rad = Math.toRadians(layer.angleDeg.toDouble())
                val dir = Offset(cos(rad).toFloat(), sin(rad).toFloat())
                val perp = Offset(-dir.y, dir.x)
                val fLen = layer.feather * h * 0.45f
                drawLine(Color.White.copy(alpha = 0.82f), Offset(cx - dir.x * w, cy - dir.y * w), Offset(cx + dir.x * w, cy + dir.y * w), strokeWidth = 1.5.dp.toPx())
                drawLine(
                    Color.White.copy(alpha = 0.42f),
                    Offset(cx - perp.x * fLen - dir.x * w, cy - perp.y * fLen - dir.y * w),
                    Offset(cx - perp.x * fLen + dir.x * w, cy - perp.y * fLen + dir.y * w),
                    strokeWidth = 1.dp.toPx(),
                    pathEffect = dash
                )
                drawLine(Color.White, Offset(cx - perp.x * fLen, cy - perp.y * fLen), Offset(cx + perp.x * fLen, cy + perp.y * fLen), strokeWidth = 1.6.dp.toPx())
                drawCircle(Color.White, radius = 6.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(palette.accent, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(cx + perp.x * fLen, cy + perp.y * fLen))
            }
            MaskShapeType.CIRCLE, MaskShapeType.RECT -> {
                val rx = layer.radiusX * w
                val ry = layer.radiusY * h
                val innerScale = (1f - layer.feather).coerceIn(0.15f, 0.94f)
                rotate(degrees = layer.angleDeg, pivot = Offset(cx, cy)) {
                    if (layer.type == MaskShapeType.CIRCLE) {
                        drawOval(
                            color = Color.White.copy(alpha = 0.88f),
                            topLeft = Offset(cx - rx, cy - ry),
                            size = Size(rx * 2f, ry * 2f),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        drawOval(
                            color = Color.White.copy(alpha = 0.42f),
                            topLeft = Offset(cx - rx * innerScale, cy - ry * innerScale),
                            size = Size(rx * 2f * innerScale, ry * 2f * innerScale),
                            style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                        )
                    } else {
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.88f),
                            topLeft = Offset(cx - rx, cy - ry),
                            size = Size(rx * 2f, ry * 2f),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(6.dp.toPx()),
                            style = Stroke(width = 1.5.dp.toPx())
                        )
                        drawRoundRect(
                            color = Color.White.copy(alpha = 0.42f),
                            topLeft = Offset(cx - rx * innerScale, cy - ry * innerScale),
                            size = Size(rx * 2f * innerScale, ry * 2f * innerScale),
                            cornerRadius = androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()),
                            style = Stroke(width = 1.dp.toPx(), pathEffect = dash)
                        )
                    }
                }
                drawCircle(Color.White, radius = 6.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(palette.accent, radius = 3.5.dp.toPx(), center = Offset(cx, cy))
                drawCircle(Color.White, radius = 5.dp.toPx(), center = Offset(cx + rx, cy))
            }
            MaskShapeType.DRAW -> {
                liveBrushNorm?.let { p ->
                    val brushPx = brushSize * minOf(w, h)
                    val featherPx = (brushPx * (1f - layer.feather * 0.65f)).coerceAtLeast(2f)
                    drawCircle(
                        color = if (brushEraseMode) palette.destructive else Color.White.copy(alpha = 0.85f),
                        radius = brushPx,
                        center = Offset(p.x * w, p.y * h),
                        style = Stroke(width = 1.5.dp.toPx())
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.45f),
                        radius = featherPx,
                        center = Offset(p.x * w, p.y * h),
                        style = Stroke(width = 0.9.dp.toPx(), pathEffect = dash)
                    )
                }
            }
            else -> Unit
        }
    }
}

@Composable
private fun InteractiveCropOverlay(
    crop: CropTransformParams,
    onCropChange: (CropTransformParams) -> Unit
) {
    val latestCrop by rememberUpdatedState(crop)
    val latestOnCropChange by rememberUpdatedState(onCropChange)
    Canvas(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectDragGestures { change, drag ->
                    change.consume()
                    val c = latestCrop
                    val dw = drag.x / size.width.coerceAtLeast(1)
                    val dh = drag.y / size.height.coerceAtLeast(1)
                    val nl = (c.left + dw * 0.5f).coerceIn(0f, c.right - 0.15f)
                    val nr = (c.right + dw * 0.5f).coerceIn(nl + 0.15f, 1f)
                    val nt = (c.top + dh * 0.5f).coerceIn(0f, c.bottom - 0.15f)
                    val nb = (c.bottom + dh * 0.5f).coerceIn(nt + 0.15f, 1f)
                    latestOnCropChange(c.copy(left = nl, top = nt, right = nr, bottom = nb))
                }
            }
    ) {
        val x0 = crop.left * size.width
        val y0 = crop.top * size.height
        val cw = (crop.right - crop.left) * size.width
        val ch = (crop.bottom - crop.top) * size.height
        drawRect(Color.White, topLeft = Offset(x0, y0), size = Size(cw, ch), style = Stroke(width = 1.8.dp.toPx()))
        for (i in 1..2) {
            drawLine(Color.White.copy(alpha = 0.4f), Offset(x0 + cw * i / 3f, y0), Offset(x0 + cw * i / 3f, y0 + ch), strokeWidth = 0.8.dp.toPx())
            drawLine(Color.White.copy(alpha = 0.4f), Offset(x0, y0 + ch * i / 3f), Offset(x0 + cw, y0 + ch * i / 3f), strokeWidth = 0.8.dp.toPx())
        }
    }
}

@Composable
private fun SplitCompareOverlay(
    splitAxis: Int,
    splitPosition: Float,
    onPositionChange: (Float) -> Unit
) {
    val latestSplitPos by rememberUpdatedState(splitPosition)
    val latestOnPositionChange by rememberUpdatedState(onPositionChange)
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val density = LocalDensity.current
        val wPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
        val hPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

        Canvas(modifier = Modifier.fillMaxSize()) {
            if (splitAxis == 0) {
                val x = splitPosition * size.width
                drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), strokeWidth = 1.8.dp.toPx())
                drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(x, size.height * 0.5f))
            } else {
                val y = splitPosition * size.height
                drawLine(Color.White, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.8.dp.toPx())
                drawCircle(Color.White, radius = 9.dp.toPx(), center = Offset(size.width * 0.5f, y))
            }
        }

        if (splitAxis == 0) {
            val offsetX = with(density) { (splitPosition * wPx - 22.dp.toPx()).toInt() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(offsetX, 0) }
                    .width(44.dp)
                    .fillMaxHeight()
                    .pointerInput(splitAxis, wPx) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            latestOnPositionChange((latestSplitPos + drag.x / wPx).coerceIn(0.04f, 0.96f))
                        }
                    }
            )
        } else {
            val offsetY = with(density) { (splitPosition * hPx - 22.dp.toPx()).toInt() }
            Box(
                modifier = Modifier
                    .offset { IntOffset(0, offsetY) }
                    .fillMaxWidth()
                    .height(44.dp)
                    .pointerInput(splitAxis, hPx) {
                        detectDragGestures { change, drag ->
                            change.consume()
                            latestOnPositionChange((latestSplitPos + drag.y / hPx).coerceIn(0.04f, 0.96f))
                        }
                    }
            )
        }
    }
}

@Composable
private fun PopoverCheckRow(label: String, checked: Boolean, onClick: () -> Unit) {
    val palette = LocalSeeLutColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(label, style = SeeLutType.Body.copy(color = Color.White))
        if (checked) {
            Image(
                painter = painterResource(R.drawable.ic_check),
                contentDescription = "Selected",
                colorFilter = ColorFilter.tint(palette.accent),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun PopoverActionRow(label: String, color: Color = Color.White, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 4.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(label, style = SeeLutType.Body.copy(color = color))
    }
}

@Composable
private fun ExportModalSheet(
    isVideo: Boolean,
    exportProgress: Float?,
    onEnqueueBackgroundVideo: () -> Unit,
    onEnqueueBackgroundImage: (ExportImageFormat) -> Unit,
    onExportVideo: () -> Unit,
    onExportVideoStill: () -> Unit,
    onExportImage: (ExportImageFormat) -> Unit,
    onExportCube33: () -> Unit,
    onDismiss: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    val sheetBackdrop = rememberLayerBackdrop()
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clickable(enabled = exportProgress == null, onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.fillMaxWidth().layerBackdrop(sheetBackdrop).background(Color.Black.copy(alpha = 0.42f)))
            StudioCard(
                backdrop = sheetBackdrop,
                config = glassConfig,
                cornerRadiusDp = 28.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 12.dp)
                    .navigationBarsPadding()
                    .clickable(enabled = false) {}
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText("Export", style = SeeLutType.Title.copy(color = Color.White))
                    if (exportProgress == null) {
                        BasicText(
                            "×",
                            style = SeeLutType.Title.copy(color = palette.labelSecondary),
                            modifier = Modifier.clickable(onClick = onDismiss).padding(6.dp)
                        )
                    }
                }

                if (exportProgress != null) {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        BasicText(
                            "Rendering Video MP4... ${(exportProgress * 100).toInt()}%",
                            style = SeeLutType.Callout.copy(color = palette.accent, fontWeight = FontWeight.SemiBold)
                        )
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .height(8.dp)
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.14f))
                        ) {
                            Box(
                                Modifier
                                    .fillMaxHeight()
                                    .fillMaxWidth(exportProgress.coerceIn(0.02f, 1f))
                                    .clip(Capsule())
                                    .background(palette.accent)
                            )
                        }
                    }
                } else if (isVideo) {
                    ExportOptionCard(
                        iconRes = R.drawable.ic_export,
                        title = "Background Cloud Render (MP4)",
                        subtitle = "Renders locally with live notification — keeps running even if Recent Apps is cleared",
                        borderColor = palette.brassAmber,
                        fillColor = palette.brassAmber.copy(alpha = 0.16f),
                        onClick = onEnqueueBackgroundVideo
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_video,
                        title = "Export Video Now (In Editor)",
                        subtitle = "Export MP4 directly while watching progress bar",
                        borderColor = palette.accent,
                        fillColor = palette.accent.copy(alpha = 0.14f),
                        onClick = onExportVideo
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_photo,
                        title = "Export As Still",
                        subtitle = "Export current playhead as a still photo",
                        borderColor = palette.coralAccent,
                        fillColor = palette.coralAccent.copy(alpha = 0.14f),
                        onClick = onExportVideoStill
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_cube,
                        title = "Export Grade As 3D LUT (.cube)",
                        subtitle = "Bake entire grade / node tree into 33x33x33 .cube file",
                        borderColor = Color.White.copy(alpha = 0.25f),
                        fillColor = Color.White.copy(alpha = 0.06f),
                        onClick = onExportCube33
                    )
                } else {
                    ExportOptionCard(
                        iconRes = R.drawable.ic_export,
                        title = "Background Cloud Render (Full-Res)",
                        subtitle = "Queues lossless render in local service with notification",
                        borderColor = palette.brassAmber,
                        fillColor = palette.brassAmber.copy(alpha = 0.16f),
                        onClick = { onEnqueueBackgroundImage(ExportImageFormat.JPG) }
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_photo,
                        title = "Export High-Res JPEG",
                        subtitle = "Full-resolution color-graded photo (95% quality)",
                        borderColor = palette.accent,
                        fillColor = palette.accent.copy(alpha = 0.14f),
                        onClick = { onExportImage(ExportImageFormat.JPG) }
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_photo,
                        title = "Export Lossless PNG",
                        subtitle = "Uncompressed 8-bit PNG archival still",
                        borderColor = palette.coralAccent,
                        fillColor = palette.coralAccent.copy(alpha = 0.14f),
                        onClick = { onExportImage(ExportImageFormat.PNG) }
                    )
                    ExportOptionCard(
                        iconRes = R.drawable.ic_cube,
                        title = "Export Grade As 3D LUT (.cube)",
                        subtitle = "Bake entire grade / node tree into 33x33x33 .cube file",
                        borderColor = Color.White.copy(alpha = 0.25f),
                        fillColor = Color.White.copy(alpha = 0.06f),
                        onClick = onExportCube33
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportOptionCard(
    iconRes: Int,
    title: String,
    subtitle: String,
    borderColor: Color,
    fillColor: Color,
    onClick: () -> Unit
) {
    val palette = LocalSeeLutColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(fillColor)
            .border(1.4.dp, borderColor, RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Image(
            painter = painterResource(iconRes),
            contentDescription = title,
            colorFilter = ColorFilter.tint(Color.White),
            modifier = Modifier.size(24.dp)
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            BasicText(title, style = SeeLutType.Headline.copy(color = Color.White))
            BasicText(subtitle, style = SeeLutType.Caption.copy(color = palette.labelSecondary))
        }
    }
}
