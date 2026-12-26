package com.seelut.app.ui.screens

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.kyant.backdrop.Backdrop
import com.kyant.shapes.Capsule
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.*
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.LiquidGlassSwitch
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.hypot
import kotlin.math.roundToInt

private const val NODE_CARD_W_DP = 132f
private const val NODE_CARD_H_DP = 76f

@Composable
fun ActiveNodeJumpBar(
    graph: ColorNodeGraph,
    onSelectNode: (String) -> Unit,
    onToggleBypass: (String) -> Unit,
    onOpenNodesTab: () -> Unit,
    modifier: Modifier = Modifier
) {
    if (!graph.enabled || graph.nodes.isEmpty()) return
    val palette = LocalSeeLutColors.current
    val editableNodes = remember(graph.nodes) { graph.nodes.filter { it.type.isEditableGrade } }
    if (editableNodes.isEmpty()) return

    val activeIdx = editableNodes.indexOfFirst { it.id == graph.selectedNodeId }.let { if (it >= 0) it else 0 }
    val active = editableNodes[activeIdx]

    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(Capsule())
            .background(Color.White.copy(alpha = 0.08f))
            .border(0.6.dp, palette.brassAmber.copy(alpha = 0.48f), Capsule())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
            NodeMiniPill("<") {
                val prev = editableNodes[(activeIdx - 1 + editableNodes.size) % editableNodes.size]
                CameraSoundEngine.playDialTick(0.95f)
                onSelectNode(prev.id)
            }
            Box(
                modifier = Modifier
                    .clip(Capsule())
                    .background(palette.brassAmber.copy(alpha = 0.22f))
                    .padding(horizontal = 7.dp, vertical = 2.dp)
            ) {
                BasicText(
                    "#${String.format(Locale.US, "%02d", active.indexNumber)} ${active.type.shortCode}",
                    style = SeeLutType.MonoTelemetry.copy(color = palette.brassAmber, fontSize = 10.sp)
                )
            }
            BasicText(
                active.label,
                style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
            NodeMiniPill(">") {
                val next = editableNodes[(activeIdx + 1) % editableNodes.size]
                CameraSoundEngine.playDialTick(1.08f)
                onSelectNode(next.id)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .clip(Capsule())
                    .background(if (active.bypassed) palette.destructive.copy(alpha = 0.25f) else Color.White.copy(alpha = 0.12f))
                    .clickable { onToggleBypass(active.id) }
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                BasicText(
                    if (active.bypassed) "OFF" else "ON",
                    style = SeeLutType.MonoTelemetry.copy(
                        color = if (active.bypassed) palette.destructive else palette.positive,
                        fontSize = 9.sp
                    )
                )
            }
            Box(
                modifier = Modifier
                    .clip(Capsule())
                    .background(palette.accent.copy(alpha = 0.22f))
                    .clickable(onClick = onOpenNodesTab)
                    .padding(horizontal = 8.dp, vertical = 3.dp)
            ) {
                BasicText("Graph", style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun NodeMiniPill(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 2.dp),
        contentAlignment = Alignment.Center
    ) {
        BasicText(text, style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.Bold))
    }
}

/**
 * Full DaVinci Resolve-style complex interactive Node Workflow Panel:
 * - Multi-type node graph (Serial, Parallel, Layer, Key Mixer, Outside, RGB/YCbCr Splitter/Combiner, CST, LUT, FilmFX, Compound)
 * - Pan, Zoom, Interactive Node Move, Live Wire Drag (Green RGB / Blue Key), Auto-Layout, Pro Templates
 * - Real GLES live preview thumbnails rendered at every node's output
 */
@Composable
fun NodeGraphEditorPanel(
    grade: ColorGradeParams,
    luts: List<Lut3D>,
    sourceThumb: Bitmap?,
    renderer: GlesColorRenderer,
    onGradeChange: (ColorGradeParams) -> Unit,
    onJumpToGradeDrawer: () -> Unit,
    onOpenAiMatch: () -> Unit = {},
    backdrop: Backdrop,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    val graph = remember(grade) { NodeGraphEngine.ensureInitialized(grade) }
    val selectedNode = graph.findNode(graph.selectedNodeId) ?: graph.nodes.firstOrNull { it.type.isEditableGrade }

    var panX by remember { mutableFloatStateOf(10f) }
    var panY by remember { mutableFloatStateOf(-30f) }
    var zoom by remember { mutableFloatStateOf(0.86f) }
    var tallWorkspace by remember { mutableStateOf(true) }
    var showTemplatesDialog by remember { mutableStateOf(false) }

    // Wire creation drag state (world coordinates)
    var wiringOrigin by remember { mutableStateOf<Pair<String, NodePinType>?>(null) }
    var wiringTargetWorld by remember { mutableStateOf<Offset?>(null) }

    val lutsMap = remember(luts) { luts.associateBy { it.id } }
    var nodeThumbnails by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    val graphSig = graph.structuralSignature()

    LaunchedEffect(graphSig, sourceThumb, grade.crop) {
        val src = sourceThumb ?: return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            val tiny = if (src.width == 96 && src.height == 64) src else Bitmap.createScaledBitmap(src, 96, 64, true)
            val rootCopy = grade.copy(nodeWorkflow = graph)
            renderer.renderNodeThumbnailsSync(tiny, rootCopy, lutsMap)
        }
        if (rendered.isNotEmpty()) nodeThumbnails = rendered
    }

    fun commitGraph(nextGraph: ColorNodeGraph) {
        onGradeChange(grade.copy(nodeWorkflow = nextGraph))
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = if (tallWorkspace) 390.dp else 252.dp)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Header Row: Node Title + Expand + Templates + Reset Graph
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column {
                BasicText(
                    "NODE WORKFLOW (${graph.nodes.size - 2} Nodes)",
                    style = SeeLutType.MonoTelemetry.copy(color = palette.brassAmber, fontSize = 11.sp)
                )
                BasicText(
                    selectedNode?.let { "#${String.format(Locale.US, "%02d", it.indexNumber)} ${it.label} (${it.type.label})" } ?: "Select node",
                    style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                SmallActionChip("AI Ref", accent = palette.brassAmber) { onOpenAiMatch() }
                SmallActionChip("Templates", accent = palette.accent) { showTemplatesDialog = true }
                SmallActionChip(if (tallWorkspace) "Compact" else "Expand") { tallWorkspace = !tallWorkspace }
                SmallActionChip("Fit") {
                    panX = 12f
                    panY = -20f
                    zoom = 0.85f
                    commitGraph(NodeGraphEngine.autoLayout(graph))
                }
            }
        }

        // DaVinci Action Bar (Serial, Before, Parallel, Layer, Outside, Splitters, KeyMixer, CST, LUT, Compound)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            val anchor = selectedNode?.id ?: NodeGraphEngine.NODE_SRC_ID
            NodeToolbarBtn("+ Serial", Color(0xFF4CD964)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addNodeAfter(graph, anchor, ColorNodeType.SERIAL))
            }
            NodeToolbarBtn("+ Before", Color(0xFF4CD964)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addSerialBefore(graph, anchor))
            }
            NodeToolbarBtn("+ Parallel", Color(0xFF64D2FF)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addMixerBranch(graph, anchor, isLayerMixer = false))
            }
            NodeToolbarBtn("+ Layer", Color(0xFFFF9F0A)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addMixerBranch(graph, anchor, isLayerMixer = true, blendMode = NodeBlendMode.OVERLAY))
            }
            NodeToolbarBtn("+ Outside", Color(0xFF32ADE6)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addOutsideNode(graph, anchor))
            }
            NodeToolbarBtn("+ Y/CbCr Split", Color(0xFFBF5AF2)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addSplitterCombinerAfter(graph, anchor, yCbCrMode = true))
            }
            NodeToolbarBtn("+ RGB Split", Color(0xFFFF375F)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addSplitterCombinerAfter(graph, anchor, yCbCrMode = false))
            }
            NodeToolbarBtn("+ KeyMix", Color(0xFF32ADE6)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addKeyMixer(graph, anchor))
            }
            NodeToolbarBtn("+ CST", palette.brassAmber) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addNodeAfter(graph, anchor, ColorNodeType.CST, "CST Space"))
            }
            NodeToolbarBtn("+ LUT", palette.brassAmber) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addNodeAfter(graph, anchor, ColorNodeType.LUT, "3D LUT Stage"))
            }
            NodeToolbarBtn("+ FilmFX", Color(0xFFFFB74D)) {
                CameraSoundEngine.playApertureDetent()
                commitGraph(NodeGraphEngine.addNodeAfter(graph, anchor, ColorNodeType.FILM_FX, "Film & FX"))
            }
            if (selectedNode?.type == ColorNodeType.COMPOUND) {
                NodeToolbarBtn("Unpack Grp", palette.accent) {
                    CameraSoundEngine.playApertureDetent()
                    commitGraph(NodeGraphEngine.unpackCompoundNode(graph, selectedNode.id))
                }
            } else if (selectedNode != null && selectedNode.id != NodeGraphEngine.NODE_SRC_ID && selectedNode.id != NodeGraphEngine.NODE_OUT_ID) {
                NodeToolbarBtn("Group", Color.White) {
                    CameraSoundEngine.playApertureDetent()
                    commitGraph(NodeGraphEngine.wrapNodeIntoCompound(graph, selectedNode.id))
                }
            }
        }

        // Interactive Pan & Zoom DaVinci Node Graph Viewport
        val density = LocalDensity.current
        val latestGraph by rememberUpdatedState(graph)
        val latestZoom by rememberUpdatedState(zoom)
        val latestPanX by rememberUpdatedState(panX)
        val latestPanY by rememberUpdatedState(panY)

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(if (tallWorkspace) 216.dp else 138.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color(0xFF0A0D12))
                .border(0.8.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(16.dp))
                .clipToBounds()
        ) {
            // Pan Gesture Layer on Canvas background + Wire Renderer
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .pointerInput(Unit) {
                        detectDragGestures(
                            onDrag = { change, drag ->
                                change.consume()
                                val z = latestZoom.coerceAtLeast(0.4f)
                                panX += (drag.x / density.density) / z
                                panY += (drag.y / density.density) / z
                            }
                        )
                    }
                    .pointerInput(Unit) {
                        detectTapGestures { tap ->
                            val g = latestGraph
                            val z = latestZoom
                            val wx = (tap.x / density.density) / z - latestPanX
                            val wy = (tap.y / density.density) / z - latestPanY
                            // Check if user tapped near midpoint of a wire -> offer quick disconnect of extra key/manual links
                            val hitLink = g.links.firstOrNull { l ->
                                val a = g.findNode(l.fromNodeId) ?: return@firstOrNull false
                                val b = g.findNode(l.toNodeId) ?: return@firstOrNull false
                                val pStart = outputPinWorldPos(a, l.pinType)
                                val pEnd = inputPinWorldPos(b, l.pinType, l.toSlot)
                                val mid = Offset((pStart.x + pEnd.x) * 0.5f, (pStart.y + pEnd.y) * 0.5f)
                                hypot(wx - mid.x, wy - mid.y) < 16f
                            }
                            if (hitLink != null && g.links.count { it.toNodeId == hitLink.toNodeId && it.pinType == hitLink.pinType } > 1) {
                                commitGraph(NodeGraphEngine.removeLink(g, hitLink.id))
                                CameraSoundEngine.playDialTick(0.8f)
                            }
                        }
                    }
            ) {
                val step = 22.dp.toPx() * zoom
                val offX = ((panX * density.density * zoom) % step + step) % step
                val offY = ((panY * density.density * zoom) % step + step) % step
                var gx = offX
                while (gx < size.width) {
                    var gy = offY
                    while (gy < size.height) {
                        drawCircle(Color.White.copy(alpha = 0.08f), radius = 1.dp.toPx(), center = Offset(gx, gy))
                        gy += step
                    }
                    gx += step
                }

                fun worldToPx(world: Offset): Offset = Offset(
                    (world.x + panX) * density.density * zoom,
                    (world.y + panY) * density.density * zoom
                )

                val keyDash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f), 0f)
                for (link in graph.links) {
                    val from = graph.findNode(link.fromNodeId) ?: continue
                    val to = graph.findNode(link.toNodeId) ?: continue
                    val p0 = worldToPx(outputPinWorldPos(from, link.pinType))
                    val p3 = worldToPx(inputPinWorldPos(to, link.pinType, link.toSlot))
                    val ctrlDx = maxOf(28f, kotlin.math.abs(p3.x - p0.x) * 0.45f)
                    val path = Path().apply {
                        moveTo(p0.x, p0.y)
                        cubicTo(p0.x + ctrlDx, p0.y, p3.x - ctrlDx, p3.y, p3.x, p3.y)
                    }
                    val activeWire = from.id == graph.selectedNodeId || to.id == graph.selectedNodeId
                    val wireColor = when (link.pinType) {
                        NodePinType.RGB -> if (activeWire) Color(0xFF5CE676) else Color(0xFF39A852)
                        NodePinType.KEY -> if (activeWire) Color(0xFF47C1FF) else Color(0xFF2884BA)
                    }
                    drawPath(
                        path = path,
                        color = wireColor,
                        style = Stroke(
                            width = (if (activeWire) 2.5f else 1.8f).dp.toPx(),
                            cap = StrokeCap.Round,
                            pathEffect = if (link.pinType == NodePinType.KEY) keyDash else null
                        )
                    )
                }

                val activeWireOrigin = wiringOrigin
                val targetWorld = wiringTargetWorld
                if (activeWireOrigin != null && targetWorld != null) {
                    val from = graph.findNode(activeWireOrigin.first)
                    if (from != null) {
                        val p0 = worldToPx(outputPinWorldPos(from, activeWireOrigin.second))
                        val p3 = worldToPx(targetWorld)
                        val ctrlDx = maxOf(24f, kotlin.math.abs(p3.x - p0.x) * 0.45f)
                        val dragPath = Path().apply {
                            moveTo(p0.x, p0.y)
                            cubicTo(p0.x + ctrlDx, p0.y, p3.x - ctrlDx, p3.y, p3.x, p3.y)
                        }
                        drawPath(
                            path = dragPath,
                            color = if (activeWireOrigin.second == NodePinType.RGB) Color(0xFF66FF88) else Color(0xFF55D6FF),
                            style = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                }
            }

            // Interactive Node Cards overlaid cleanly in world space
            graph.nodes.forEach { node ->
                val sxPx = ((node.posX + panX) * density.density * zoom).roundToInt()
                val syPx = ((node.posY + panY) * density.density * zoom).roundToInt()
                val cardW = (NODE_CARD_W_DP * zoom).dp
                val cardH = (NODE_CARD_H_DP * zoom).dp
                val isSelected = node.id == graph.selectedNodeId
                val thumbBmp = nodeThumbnails[node.id]

                val borderCol = when {
                    isSelected -> palette.brassAmber
                    node.bypassed -> palette.labelTertiary.copy(alpha = 0.45f)
                    node.type == ColorNodeType.OUTSIDE -> Color(0xFF32ADE6)
                    node.type == ColorNodeType.PARALLEL -> Color(0xFF64D2FF)
                    node.type == ColorNodeType.LAYER -> Color(0xFFFF9F0A)
                    node.type == ColorNodeType.KEY_MIXER -> Color(0xFF32ADE6)
                    else -> Color.White.copy(alpha = 0.24f)
                }

                Box(
                    modifier = Modifier
                        .offset { IntOffset(sxPx, syPx) }
                        .size(cardW, cardH)
                        .clip(RoundedCornerShape((11f * zoom).dp))
                        .background(
                            if (isSelected) Color(0xFF1A222E) else Color(0xFF12161E).copy(alpha = 0.94f)
                        )
                        .border(if (isSelected) 1.8.dp else 0.9.dp, borderCol, RoundedCornerShape((11f * zoom).dp))
                        .pointerInput(node.id) {
                            detectTapGestures {
                                CameraSoundEngine.playDialTick(1.1f)
                                commitGraph(latestGraph.copy(selectedNodeId = node.id))
                            }
                        }
                        .pointerInput(node.id) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                val z = latestZoom.coerceAtLeast(0.4f)
                                val dx = (drag.x / density.density) / z
                                val dy = (drag.y / density.density) / z
                                val cur = latestGraph
                                commitGraph(
                                    cur.copy(
                                        selectedNodeId = node.id,
                                        nodes = cur.nodes.map {
                                            if (it.id == node.id) it.copy(posX = it.posX + dx, posY = it.posY + dy) else it
                                        }
                                    )
                                )
                            }
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding((5f * zoom).dp),
                        verticalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(if (isSelected) palette.brassAmber else Color.White.copy(alpha = 0.16f))
                                        .padding(horizontal = (5f * zoom).dp, vertical = 1.dp)
                                ) {
                                    BasicText(
                                        if (node.type == ColorNodeType.SOURCE) "SRC" else if (node.type == ColorNodeType.OUTPUT) "OUT" else String.format(Locale.US, "%02d", node.indexNumber),
                                        style = SeeLutType.MonoTelemetry.copy(
                                            color = if (isSelected) Color.Black else Color.White,
                                            fontSize = (8.5f * zoom).sp
                                        )
                                    )
                                }
                                BasicText(
                                    node.type.shortCode,
                                    style = SeeLutType.MonoTelemetry.copy(
                                        color = if (node.bypassed) palette.destructive else Color.White.copy(alpha = 0.72f),
                                        fontSize = (8.5f * zoom).sp
                                    )
                                )
                            }
                            if (node.soloHighlight) {
                                Box(Modifier.size((6f * zoom).dp).clip(CircleShape).background(palette.accent))
                            }
                        }

                        // Live rendered Node Output Preview + Title
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f)
                                .padding(vertical = (2f * zoom).dp)
                                .clip(RoundedCornerShape((5f * zoom).dp))
                                .background(Color.Black.copy(alpha = 0.45f))
                        ) {
                            if (thumbBmp != null && !thumbBmp.isRecycled) {
                                Image(
                                    bitmap = thumbBmp.asImageBitmap(),
                                    contentDescription = node.label,
                                    contentScale = ContentScale.Crop,
                                    alpha = if (node.bypassed) 0.45f else 1f,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }

                        BasicText(
                            text = if (node.bypassed) "[BYP] ${node.label}" else node.label,
                            style = SeeLutType.Caption.copy(
                                color = if (node.bypassed) palette.labelTertiary else Color.White,
                                fontSize = (9f * zoom).sp,
                                fontWeight = FontWeight.Medium
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Right Output Pin(s) supporting Touch Wire Drag!
                    if (node.type != ColorNodeType.OUTPUT) {
                        // Green RGB Output Pin (Drag to connect RGB!)
                        PinHandle(
                            color = Color(0xFF4CD964),
                            isKey = false,
                            zoom = zoom,
                            modifier = Modifier.align(Alignment.CenterEnd).offset(x = 3.dp, y = (-8 * zoom).dp),
                            onDragStart = {
                                wiringOrigin = node.id to NodePinType.RGB
                                wiringTargetWorld = outputPinWorldPos(node, NodePinType.RGB)
                            },
                            onDragDelta = { dragPx ->
                                val z = latestZoom.coerceAtLeast(0.4f)
                                val cur = wiringTargetWorld ?: outputPinWorldPos(node, NodePinType.RGB)
                                wiringTargetWorld = Offset(
                                    cur.x + (dragPx.x / density.density) / z,
                                    cur.y + (dragPx.y / density.density) / z
                                )
                            },
                            onDragEnd = {
                                val drop = wiringTargetWorld
                                val g = latestGraph
                                if (drop != null) {
                                    val target = findClosestInputNode(g, drop, NodePinType.RGB, excludeId = node.id)
                                    if (target != null) {
                                        val nextSlot = if (target.type in setOf(ColorNodeType.PARALLEL, ColorNodeType.LAYER, ColorNodeType.COMBINER)) {
                                            val used = g.links.filter { it.toNodeId == target.id && it.pinType == NodePinType.RGB }.map { it.toSlot }
                                            (0..3).firstOrNull { it !in used } ?: 1
                                        } else 0
                                        commitGraph(NodeGraphEngine.connectPins(g, node.id, target.id, NodePinType.RGB, nextSlot))
                                        CameraSoundEngine.playApertureDetent()
                                    }
                                }
                                wiringOrigin = null
                                wiringTargetWorld = null
                            }
                        )

                        // Blue Key Matte Output Pin (Drag to connect Key Matte!)
                        if (node.type != ColorNodeType.SOURCE) {
                            PinHandle(
                                color = Color(0xFF32ADE6),
                                isKey = true,
                                zoom = zoom,
                                modifier = Modifier.align(Alignment.CenterEnd).offset(x = 3.dp, y = (12 * zoom).dp),
                                onDragStart = {
                                    wiringOrigin = node.id to NodePinType.KEY
                                    wiringTargetWorld = outputPinWorldPos(node, NodePinType.KEY)
                                },
                                onDragDelta = { dragPx ->
                                    val z = latestZoom.coerceAtLeast(0.4f)
                                    val cur = wiringTargetWorld ?: outputPinWorldPos(node, NodePinType.KEY)
                                    wiringTargetWorld = Offset(
                                        cur.x + (dragPx.x / density.density) / z,
                                        cur.y + (dragPx.y / density.density) / z
                                    )
                                },
                                onDragEnd = {
                                    val drop = wiringTargetWorld
                                    val g = latestGraph
                                    if (drop != null) {
                                        val target = findClosestInputNode(g, drop, NodePinType.KEY, excludeId = node.id)
                                        if (target != null) {
                                            val nextSlot = if (target.type == ColorNodeType.KEY_MIXER) {
                                                val used = g.links.filter { it.toNodeId == target.id && it.pinType == NodePinType.KEY }.map { it.toSlot }
                                                (0..3).firstOrNull { it !in used } ?: 1
                                            } else 0
                                            commitGraph(NodeGraphEngine.connectPins(g, node.id, target.id, NodePinType.KEY, nextSlot))
                                            CameraSoundEngine.playApertureDetent()
                                        }
                                    }
                                    wiringOrigin = null
                                    wiringTargetWorld = null
                                }
                            )
                        }
                    }

                    // Left Input Pin Indicators
                    if (node.type != ColorNodeType.SOURCE) {
                        Box(
                            modifier = Modifier
                                .align(Alignment.CenterStart)
                                .offset(x = (-3).dp, y = (-8 * zoom).dp)
                                .size((8f * zoom).dp)
                                .background(Color(0xFF4CD964), RoundedCornerShape(2.dp))
                        )
                        if (node.type != ColorNodeType.OUTPUT) {
                            Box(
                                modifier = Modifier
                                    .align(Alignment.CenterStart)
                                    .offset(x = (-3).dp, y = (12 * zoom).dp)
                                    .size((8f * zoom).dp)
                                    .clip(CircleShape)
                                    .background(Color(0xFF32ADE6))
                            )
                        }
                    }
                }
            }

            // Floating Zoom HUD at bottom-right of canvas
            Row(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(6.dp)
                    .clip(Capsule())
                    .background(Color.Black.copy(alpha = 0.72f))
                    .border(0.5.dp, Color.White.copy(alpha = 0.16f), Capsule())
                    .padding(horizontal = 6.dp, vertical = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText("-", style = SeeLutType.Callout.copy(color = Color.White), modifier = Modifier.clickable { zoom = (zoom - 0.14f).coerceIn(0.52f, 1.45f) }.padding(horizontal = 5.dp))
                BasicText("${(zoom * 100).roundToInt()}%", style = SeeLutType.MonoTelemetry.copy(color = palette.brassAmber, fontSize = 9.sp))
                BasicText("+", style = SeeLutType.Callout.copy(color = Color.White), modifier = Modifier.clickable { zoom = (zoom + 0.14f).coerceIn(0.52f, 1.45f) }.padding(horizontal = 5.dp))
            }
        }

        // Selected Node Controls & Inspector (Key Gain, Invert, Bypass, BlendMode, KeyMixer, Delete)
        if (selectedNode != null && selectedNode.id != NodeGraphEngine.NODE_SRC_ID && selectedNode.id != NodeGraphEngine.NODE_OUT_ID) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SmallActionChip(
                    if (selectedNode.bypassed) "Enable" else "Bypass",
                    accent = if (selectedNode.bypassed) palette.positive else palette.destructive
                ) {
                    commitGraph(
                        graph.copy(nodes = graph.nodes.map {
                            if (it.id == selectedNode.id) it.copy(bypassed = !it.bypassed) else it
                        })
                    )
                }
                if (selectedNode.type.isEditableGrade) {
                    SmallActionChip(
                        if (selectedNode.soloHighlight) "Highlight: ON" else "Matte Highlight",
                        accent = if (selectedNode.soloHighlight) palette.accent else Color.White
                    ) {
                        commitGraph(
                            graph.copy(nodes = graph.nodes.map {
                                if (it.id == selectedNode.id) it.copy(soloHighlight = !it.soloHighlight) else it.copy(soloHighlight = false)
                            })
                        )
                    }
                    SmallActionChip("Edit Wheels / FX ->", accent = palette.brassAmber) {
                        onJumpToGradeDrawer()
                    }
                }
                SmallActionChip("Delete Node", accent = palette.destructive) {
                    commitGraph(NodeGraphEngine.deleteNode(graph, selectedNode.id))
                }
            }

            if (selectedNode.type == ColorNodeType.LAYER) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    NodeBlendMode.entries.forEach { bm ->
                        val active = selectedNode.blendMode == bm
                        SmallActionChip(bm.label, accent = if (active) Color(0xFFFF9F0A) else Color.White.copy(alpha = 0.72f)) {
                            commitGraph(
                                graph.copy(nodes = graph.nodes.map {
                                    if (it.id == selectedNode.id) it.copy(blendMode = bm, label = "Layer (${bm.label})") else it
                                })
                            )
                        }
                    }
                }
            }

            if (selectedNode.type == ColorNodeType.KEY_MIXER) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    KeyMixOp.entries.forEach { op ->
                        val active = selectedNode.keyMixOp == op
                        SmallActionChip(op.label, accent = if (active) Color(0xFF32ADE6) else Color.White.copy(alpha = 0.72f)) {
                            commitGraph(
                                graph.copy(nodes = graph.nodes.map {
                                    if (it.id == selectedNode.id) it.copy(keyMixOp = op) else it
                                })
                            )
                        }
                    }
                }
            }

            if (selectedNode.type.isEditableGrade || selectedNode.type == ColorNodeType.LAYER || selectedNode.type == ColorNodeType.KEY_MIXER) {
                LiquidGlassSlider(
                    label = "Key Output Opacity",
                    value = selectedNode.nodeOpacity,
                    defaultValue = 1f,
                    valueRange = 0f..1f,
                    onValueChange = { nextOp ->
                        commitGraph(
                            graph.copy(nodes = graph.nodes.map {
                                if (it.id == selectedNode.id) it.copy(nodeOpacity = nextOp) else it
                            })
                        )
                    },
                    backdrop = backdrop,
                    config = glassConfig,
                    valueFormatter = { "${(it * 100).roundToInt()}%" },
                    colorAccurateMode = colorAccurateMode
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText("Invert Node Key Matte (Outside)", style = SeeLutType.Caption.copy(color = Color.White))
                    LiquidGlassSwitch(
                        checked = selectedNode.keyInvert,
                        onCheckedChange = { inv ->
                            commitGraph(
                                graph.copy(nodes = graph.nodes.map {
                                    if (it.id == selectedNode.id) it.copy(keyInvert = inv) else it
                                })
                            )
                        }
                    )
                }
            }
        }
    }

    if (showTemplatesDialog) {
        Dialog(onDismissRequest = { showTemplatesDialog = false }) {
            StudioCard(cornerRadiusDp = 24.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
                BasicText("DaVinci Workflow Templates", style = SeeLutType.Title.copy(color = Color.White))
                BasicText(
                    "Instant multi-node color science graphs executed live in GLES 3.0 & Rust LUT baker.",
                    style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                )
                NodeWorkflowTemplate.entries.forEach { tpl ->
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.08f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                            .clickable {
                                CameraSoundEngine.playApertureDetent()
                                commitGraph(NodeGraphEngine.buildTemplate(tpl, grade.crop))
                                showTemplatesDialog = false
                            }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        BasicText(tpl.title, style = SeeLutType.Callout.copy(color = palette.brassAmber, fontWeight = FontWeight.SemiBold))
                        BasicText(tpl.subtitle, style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    }
                }
            }
        }
    }
}

@Composable
private fun PinHandle(
    color: Color,
    isKey: Boolean,
    zoom: Float,
    modifier: Modifier = Modifier,
    onDragStart: () -> Unit,
    onDragDelta: (Offset) -> Unit,
    onDragEnd: () -> Unit
) {
    val latestStart by rememberUpdatedState(onDragStart)
    val latestDelta by rememberUpdatedState(onDragDelta)
    val latestEnd by rememberUpdatedState(onDragEnd)
    Box(
        modifier = modifier
            .size((18f * zoom).dp)
            .pointerInput(isKey) {
                detectDragGestures(
                    onDragStart = { latestStart() },
                    onDragEnd = { latestEnd() },
                    onDragCancel = { latestEnd() },
                    onDrag = { change, drag ->
                        change.consume()
                        latestDelta(drag)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        Box(
            modifier = Modifier
                .size((9f * zoom).dp)
                .background(color, if (isKey) CircleShape else RoundedCornerShape(2.dp))
                .border(0.8.dp, Color.Black, if (isKey) CircleShape else RoundedCornerShape(2.dp))
        )
    }
}

@Composable
private fun SmallActionChip(text: String, accent: Color = Color.White, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(Capsule())
            .background(accent.copy(alpha = 0.16f))
            .border(0.6.dp, accent.copy(alpha = 0.45f), Capsule())
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp)
    ) {
        BasicText(text, style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
    }
}

@Composable
private fun NodeToolbarBtn(label: String, tint: Color, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(Capsule())
            .background(tint.copy(alpha = 0.16f))
            .border(0.7.dp, tint.copy(alpha = 0.55f), Capsule())
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        BasicText(label, style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
    }
}

private fun outputPinWorldPos(node: ColorWorkflowNode, pinType: NodePinType): Offset {
    val yOff = if (pinType == NodePinType.RGB) -8f else 12f
    return Offset(node.posX + NODE_CARD_W_DP, node.posY + NODE_CARD_H_DP * 0.5f + yOff)
}

private fun inputPinWorldPos(node: ColorWorkflowNode, pinType: NodePinType, toSlot: Int): Offset {
    val slotShift = if (toSlot > 0) (toSlot - 1) * 8f else 0f
    val yOff = if (pinType == NodePinType.RGB) (-8f + slotShift) else 12f
    return Offset(node.posX, node.posY + NODE_CARD_H_DP * 0.5f + yOff)
}

private fun findClosestInputNode(
    graph: ColorNodeGraph,
    dropWorld: Offset,
    pinType: NodePinType,
    excludeId: String
): ColorWorkflowNode? {
    return graph.nodes
        .filter { it.id != excludeId && it.id != NodeGraphEngine.NODE_SRC_ID }
        .filter { !(pinType == NodePinType.KEY && it.id == NodeGraphEngine.NODE_OUT_ID) }
        .minByOrNull { node ->
            val p = inputPinWorldPos(node, pinType, 0)
            val center = Offset(node.posX + NODE_CARD_W_DP * 0.5f, node.posY + NODE_CARD_H_DP * 0.5f)
            minOf(hypot(dropWorld.x - p.x, dropWorld.y - p.y), hypot(dropWorld.x - center.x, dropWorld.y - center.y))
        }?.takeIf { node ->
            val p = inputPinWorldPos(node, pinType, 0)
            val center = Offset(node.posX + NODE_CARD_W_DP * 0.5f, node.posY + NODE_CARD_H_DP * 0.5f)
            minOf(hypot(dropWorld.x - p.x, dropWorld.y - p.y), hypot(dropWorld.x - center.x, dropWorld.y - center.y)) < 85f
        }
}
