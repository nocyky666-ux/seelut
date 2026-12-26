package com.seelut.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.seelut.app.ai.AiColorMatchOptions
import com.seelut.app.ai.AiColorMatchResult
import com.seelut.app.ai.LocalColorMatchAi
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.*
import com.seelut.app.mcp.McpConfig
import com.seelut.app.mcp.McpServerService
import com.seelut.app.mcp.McpSyncBus
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.SavedProject
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassSlider
import com.seelut.app.ui.glass.LiquidGlassSwitch
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import com.seelut.app.video.VideoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.security.SecureRandom
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Local Reference Color AI Dialog:
 * Samples a reference project (or external reference photo) + current target footage
 * using Rust 68-dim tone/LGG/HSL/optics fingerprinting and generates a matching
 * color grade AND multi-node DaVinci Resolve workflow.
 */
@Composable
fun AiReferenceMatchDialog(
    targetProject: SavedProject?,
    targetSourceThumb: Bitmap?,
    candidateProjects: List<SavedProject>,
    availableLuts: List<Lut3D>,
    renderer: GlesColorRenderer,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onApplyMatchedGrade: (ColorGradeParams, String) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    val backdrop = rememberLayerBackdrop()
    val lutsMap = remember(availableLuts) { availableLuts.associateBy { it.id } }

    val otherProjects = remember(candidateProjects, targetProject?.id) {
        candidateProjects.filter { it.id != targetProject?.id }
    }
    var selectedRefProject by remember { mutableStateOf(otherProjects.firstOrNull()) }
    var externalRefUri by remember { mutableStateOf<Uri?>(null) }
    var externalRefName by remember { mutableStateOf<String?>(null) }
    var refThumbBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var matchedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }

    var options by remember { mutableStateOf(AiColorMatchOptions()) }
    var matchResult by remember { mutableStateOf<AiColorMatchResult?>(null) }
    var isComputing by remember { mutableStateOf(false) }

    val refPhotoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            selectedRefProject = null
            externalRefUri = uri
            externalRefName = "Gallery Reference"
        }
    }

    // Load & grade reference frame whenever selected reference source changes
    LaunchedEffect(selectedRefProject?.id, externalRefUri) {
        refThumbBitmap = withContext(Dispatchers.Default) {
            val rp = selectedRefProject
            if (rp != null) {
                val uri = rp.photoUriString?.let { Uri.parse(it) } ?: return@withContext null
                val raw = if (rp.isVideo) VideoEngine.extractFrame(context, uri, 0L, exact = true, maxDim = 280)
                else MediaExporter.loadUserBitmap(context, uri, maxDim = 280)
                if (raw != null) {
                    val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
                    NativeColorBridge.gradeBitmap(
                        raw, out, rp.grade,
                        lutsMap[rp.grade.lutId],
                        if (rp.grade.lutStackEnabled) lutsMap[rp.grade.lut2Id] else null,
                        false, lutsMap
                    )
                    if (raw !== out) raw.recycle()
                    out
                } else null
            } else {
                val uri = externalRefUri ?: return@withContext null
                MediaExporter.loadUserBitmap(context, uri, maxDim = 280)
            }
        }
    }

    // Recompute Local AI Color Match & live preview cleanly when ref or options change
    LaunchedEffect(refThumbBitmap, targetSourceThumb, options) {
        val refBmp = refThumbBitmap ?: return@LaunchedEffect
        val tgtBmp = targetSourceThumb ?: return@LaunchedEffect
        isComputing = true
        val (computed, preview) = withContext(Dispatchers.Default) {
            val refProj = selectedRefProject
            val label = refProj?.name ?: externalRefName ?: "Reference"
            val res = LocalColorMatchAi.matchFromBitmaps(
                targetBitmap = tgtBmp,
                referenceBitmap = refBmp,
                referenceLabel = label,
                luts = availableLuts,
                referenceProject = refProj,
                options = options
            )
            val gradedPreview = renderer.renderSync(
                source = tgtBmp,
                params = res.matchedGrade,
                lut = res.matchedGrade.lutId?.let { lutsMap[it] },
                lut2 = if (res.matchedGrade.lutStackEnabled) res.matchedGrade.lut2Id?.let { lutsMap[it] } else null,
                lutsMap = lutsMap
            )
            res to gradedPreview
        }
        matchResult = computed
        matchedPreviewBitmap = preview
        isComputing = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.62f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.fillMaxWidth().height(100.dp).layerBackdrop(backdrop))
            StudioCard(
                backdrop = backdrop,
                config = glassConfig,
                cornerRadiusDp = 26.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.88f)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .navigationBarsPadding()
                    .clickable(enabled = false) {}
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        BasicText("Local Reference AI Match", style = SeeLutType.Title.copy(color = Color.White))
                        BasicText(
                            "On-device Rust Color Transfer + DaVinci Node Synthesis",
                            style = SeeLutType.Caption.copy(color = palette.brassAmber)
                        )
                    }
                    BasicText(
                        "Close",
                        style = SeeLutType.Caption.copy(color = palette.labelSecondary),
                        modifier = Modifier
                            .clip(Capsule())
                            .clickable(onClick = onDismiss)
                            .padding(8.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    // 1. Live Comparison Strip (Reference vs AI Matched Result)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            BasicText("Reference Look", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(108.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.5f))
                                    .border(0.7.dp, Color.White.copy(alpha = 0.18f), RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                val rb = refThumbBitmap
                                if (rb != null && !rb.isRecycled) {
                                    Image(rb.asImageBitmap(), "Reference", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                } else {
                                    BasicText("Pick a Ref", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                                }
                            }
                        }

                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            BasicText(
                                if (isComputing) "Analyzing..." else "Target After AI",
                                style = SeeLutType.Caption.copy(color = palette.accent)
                            )
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(108.dp)
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(Color.Black.copy(alpha = 0.5f))
                                    .border(1.dp, palette.accent.copy(alpha = 0.6f), RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center
                            ) {
                                val mb = matchedPreviewBitmap ?: targetSourceThumb
                                if (mb != null && !mb.isRecycled) {
                                    Image(mb.asImageBitmap(), "Matched Preview", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                                }
                            }
                        }
                    }

                    // 2. Reference Picker: From Saved Projects OR External Gallery Photo
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText("Select Reference Source", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                        Box(
                            Modifier
                                .clip(Capsule())
                                .background(palette.accent.copy(alpha = 0.22f))
                                .border(0.6.dp, palette.accent, Capsule())
                                .clickable { refPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            BasicText("+ Pick Photo", style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.SemiBold))
                        }
                    }

                    if (otherProjects.isEmpty()) {
                        BasicText(
                            "No other projects in library yet — use '+ Pick Photo' above to match any photo or film still.",
                            style = SeeLutType.Caption.copy(color = palette.labelTertiary)
                        )
                    } else {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            otherProjects.forEach { proj ->
                                val selected = selectedRefProject?.id == proj.id
                                Column(
                                    modifier = Modifier
                                        .width(96.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(if (selected) palette.accent.copy(alpha = 0.24f) else Color.White.copy(alpha = 0.06f))
                                        .border(
                                            width = if (selected) 1.5.dp else 0.6.dp,
                                            color = if (selected) palette.accent else Color.White.copy(alpha = 0.16f),
                                            shape = RoundedCornerShape(12.dp)
                                        )
                                        .clickable {
                                            selectedRefProject = proj
                                            externalRefUri = null
                                        }
                                        .padding(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    BasicText(
                                        proj.name,
                                        style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    BasicText(
                                        if (proj.grade.nodeWorkflow.enabled) "${proj.grade.nodeWorkflow.nodes.size - 2} Nodes" else (proj.grade.lutName ?: "Graded"),
                                        style = SeeLutType.MonoTelemetry.copy(color = palette.brassAmber, fontSize = 9.sp),
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // 3. Match Tuning Options
                    LiquidGlassSlider(
                        label = "AI Match Strength",
                        value = options.strength * 100f,
                        defaultValue = 85f,
                        valueRange = 0f..125f,
                        onValueChange = { options = options.copy(strength = it / 100f) },
                        backdrop = backdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.roundToInt()}%" },
                        colorAccurateMode = colorAccurateMode
                    )

                    AiToggleRow("Copy & Generate DaVinci Node Workflow", options.generateNodeWorkflow) {
                        options = options.copy(generateNodeWorkflow = it)
                    }
                    AiToggleRow("Inherit Ref Project Nodes & LUTs", options.inheritReferenceNodesAndLuts) {
                        options = options.copy(inheritReferenceNodesAndLuts = it)
                    }
                    AiToggleRow("Match Tone, Contrast & Fade Curve", options.matchToneAndCurves) {
                        options = options.copy(matchToneAndCurves = it)
                    }
                    AiToggleRow("Match WB & 3-Zone L/G/G Wheels", options.matchWheelsAndBalance) {
                        options = options.copy(matchWheelsAndBalance = it)
                    }
                    AiToggleRow("Match 8-Band HSL Color Palette", options.matchHslAndPalette) {
                        options = options.copy(matchHslAndPalette = it)
                    }
                    AiToggleRow("Match Vignette & Film Texture", options.matchOpticsAndTexture) {
                        options = options.copy(matchOpticsAndTexture = it)
                    }

                    // 4. Measured Color Transfer Summary
                    matchResult?.let { res ->
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.05f))
                                .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(14.dp))
                                .padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            BasicText(res.summaryTitle, style = SeeLutType.Callout.copy(color = palette.positive, fontWeight = FontWeight.SemiBold))
                            res.summaryLines.forEach { line ->
                                BasicText("• $line", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                            }
                        }
                    }
                }

                // Apply CTA
                val ready = matchResult != null && !isComputing
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(Capsule())
                        .background(if (ready) palette.accent else Color.White.copy(alpha = 0.14f))
                        .clickable(enabled = ready) {
                            val r = matchResult ?: return@clickable
                            CameraSoundEngine.playShutterSnap()
                            onApplyMatchedGrade(r.matchedGrade, r.summaryTitle)
                            onDismiss()
                        }
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText(
                        if (options.generateNodeWorkflow) "Apply AI Color Match + Node Graph" else "Apply AI Color Match",
                        style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.Bold)
                    )
                }
            }
        }
    }
}

@Composable
private fun AiToggleRow(label: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 12.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(label, style = SeeLutType.Caption.copy(color = Color.White), modifier = Modifier.weight(1f).padding(end = 8.dp))
        LiquidGlassSwitch(checked = checked, onCheckedChange = onToggle)
    }
}

/**
 * Embedded Model Context Protocol (MCP) Server Control Hub & Live Log Console.
 */
@Composable
fun McpServerHubDialog(
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onRequestNotificationPerm: () -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val backdrop = rememberLayerBackdrop()

    var mcpConfig by remember { mutableStateOf(McpSyncBus.loadOrCreateConfig(context)) }
    val isRunning by McpSyncBus.serverRunning.collectAsState()
    val boundAddr by McpSyncBus.boundAddress.collectAsState()
    val logs by McpSyncBus.logs.collectAsState()

    val effectiveUrl = "http://${if (mcpConfig.allowLan) "PHONE_LAN_IP" else "127.0.0.1"}:${mcpConfig.port}/mcp"
    val clientSnippet = remember(mcpConfig) {
        """
        {
          "mcpServers": {
            "seelut": {
              "type": "http",
              "url": "$effectiveUrl",
              "headers": {
                "Authorization": "Bearer ${mcpConfig.bearerToken}"
              }
            }
          }
        }
        """.trimIndent()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.60f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.fillMaxWidth().height(100.dp).layerBackdrop(backdrop))
            StudioCard(
                backdrop = backdrop,
                config = glassConfig,
                cornerRadiusDp = 26.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(0.86f)
                    .padding(horizontal = 10.dp, vertical = 10.dp)
                    .navigationBarsPadding()
                    .clickable(enabled = false) {}
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        BasicText("AI MCP Server", style = SeeLutType.Title.copy(color = Color.White))
                        BasicText(
                            if (isRunning) "ONLINE • $boundAddr" else "STOPPED • Ready on :${mcpConfig.port}",
                            style = SeeLutType.MonoTelemetry.copy(color = if (isRunning) palette.positive else palette.labelTertiary)
                        )
                    }
                    BasicText(
                        "Done",
                        style = SeeLutType.Callout.copy(color = palette.accent, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier.clickable(onClick = onDismiss).padding(8.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    AiToggleRow("Run Embedded MCP Server (HTTP + SSE)", isRunning) { enable ->
                        val next = mcpConfig.copy(enabled = enable)
                        mcpConfig = next
                        McpSyncBus.saveConfig(context, next)
                        if (enable) {
                            onRequestNotificationPerm()
                            McpServerService.start(context)
                        } else {
                            McpServerService.stop(context)
                        }
                    }

                    AiToggleRow("Allow LAN Wi-Fi Binding (Default 127.0.0.1)", mcpConfig.allowLan) { lan ->
                        val next = mcpConfig.copy(allowLan = lan)
                        mcpConfig = next
                        McpSyncBus.saveConfig(context, next)
                        if (isRunning) McpServerService.start(context)
                    }

                    // Endpoints & Token Card
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .border(0.6.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(14.dp))
                            .padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        BasicText("Streamable HTTP: /mcp • Legacy SSE: /sse", style = SeeLutType.Caption.copy(color = palette.brassAmber, fontWeight = FontWeight.SemiBold))
                        BasicText("Bearer Token: ${mcpConfig.bearerToken}", style = SeeLutType.MonoTelemetry.copy(color = Color.White, fontSize = 10.sp))
                        BasicText("USB Tunnel: adb forward tcp:${mcpConfig.port} tcp:${mcpConfig.port}", style = SeeLutType.MonoTelemetry.copy(color = palette.labelSecondary, fontSize = 10.sp))

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(Capsule())
                                    .background(palette.accent.copy(alpha = 0.22f))
                                    .border(0.6.dp, palette.accent, Capsule())
                                    .clickable {
                                        clipboard.setText(AnnotatedString(clientSnippet))
                                        Toast.makeText(context, "Copied MCP JSON config", Toast.LENGTH_SHORT).show()
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText("Copy MCP JSON", style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                            }
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(Capsule())
                                    .background(Color.White.copy(alpha = 0.10f))
                                    .clickable {
                                        val bytes = ByteArray(16)
                                        SecureRandom().nextBytes(bytes)
                                        val tok = bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
                                        val next = mcpConfig.copy(bearerToken = tok)
                                        mcpConfig = next
                                        McpSyncBus.saveConfig(context, next)
                                        if (isRunning) McpServerService.start(context)
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText("Rotate Token", style = SeeLutType.Caption.copy(color = Color.White))
                            }
                        }
                    }

                    // Tools Catalog overview
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.05f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(3.dp)
                    ) {
                        BasicText("Exposed MCP Tools (21) & Resources (4)", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                        BasicText(
                            "Projects & LUTs: list_projects, get_project_grade, update_grade, apply_lut, list_luts, list_presets, apply_preset, save_preset, bake_cube_lut\n" +
                                "DaVinci Node Graph: get_node_graph, apply_node_template, add_workflow_node, edit_node_meta, connect_node_pins, delete_workflow_node, auto_layout_nodes\n" +
                                "AI & Render Engine: match_color_from_reference, enqueue_background_render, list_render_jobs, manage_render_job, manage_glass_and_diagnostics",
                            style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                        )
                    }

                    // Live MCP Event Console
                    BasicText("Live AI Request Log", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                    if (logs.isEmpty()) {
                        BasicText("Waiting for AI client connection...", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    } else {
                        logs.take(15).forEach { log ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color.White.copy(alpha = 0.04f))
                                    .padding(horizontal = 8.dp, vertical = 5.dp),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Box(Modifier.size(6.dp).clip(CircleShape).background(if (log.ok) palette.positive else palette.destructive))
                                BasicText("${log.timestamp} ${log.method}", style = SeeLutType.MonoTelemetry.copy(color = Color.White, fontSize = 10.sp))
                                BasicText(log.detail, style = SeeLutType.Caption.copy(color = palette.labelSecondary), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
