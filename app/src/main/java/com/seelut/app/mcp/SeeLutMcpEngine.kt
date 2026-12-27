package com.seelut.app.mcp

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import com.seelut.app.ai.AiColorMatchOptions
import com.seelut.app.ai.LocalColorMatchAi
import com.seelut.app.color.*
import com.seelut.app.compliance.PlayLicenseCompliance
import com.seelut.app.project.*
import com.seelut.app.render.RenderJobStatus
import com.seelut.app.render.RenderQueueManager
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.GlassPreset
import com.seelut.app.video.VideoEngine
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.SecureRandom
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class McpConfig(
    val enabled: Boolean = false,
    val port: Int = 47821,
    val allowLan: Boolean = false,
    val bearerToken: String = ""
)

data class McpLogEntry(
    val timestamp: String,
    val method: String,
    val detail: String,
    val ok: Boolean
)

/**
 * Live UI synchronization bus bridging external MCP AI tool calls directly into
 * MainActivity's active Compose/OpenGL editor state in real time.
 */
object McpSyncBus {
    private val _projectUpdates = MutableSharedFlow<SavedProject>(extraBufferCapacity = 32)
    val projectUpdates = _projectUpdates.asSharedFlow()

    private val _glassUpdates = MutableSharedFlow<Pair<GlassConfig, Boolean>>(extraBufferCapacity = 16)
    val glassUpdates = _glassUpdates.asSharedFlow()

    private val _serverRunning = MutableStateFlow(false)
    val serverRunning = _serverRunning.asStateFlow()

    private val _boundAddress = MutableStateFlow("127.0.0.1:47821")
    val boundAddress = _boundAddress.asStateFlow()

    private val _logs = MutableStateFlow<List<McpLogEntry>>(emptyList())
    val logs = _logs.asStateFlow()

    fun emitProjectUpdate(project: SavedProject) {
        _projectUpdates.tryEmit(project)
    }

    fun emitGlassUpdate(glass: GlassConfig, sfxEnabled: Boolean) {
        _glassUpdates.tryEmit(glass to sfxEnabled)
    }

    fun setServerState(running: Boolean, address: String) {
        _serverRunning.value = running
        _boundAddress.value = address
    }

    fun recordLog(method: String, detail: String, ok: Boolean = true) {
        val ts = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
        val entry = McpLogEntry(ts, method, detail, ok)
        _logs.value = (listOf(entry) + _logs.value).take(50)
    }

    fun loadOrCreateConfig(context: Context): McpConfig {
        val file = File(File(context.filesDir, "seelut_data").apply { mkdirs() }, "mcp_config.json")
        if (file.exists()) {
            runCatching {
                val o = JSONObject(file.readText())
                val tok = o.optString("token")
                if (tok.length >= 16) {
                    return McpConfig(
                        enabled = o.optBoolean("enabled", false),
                        port = o.optInt("port", 47821).coerceIn(1025, 65535),
                        allowLan = o.optBoolean("allowLan", false),
                        bearerToken = tok
                    )
                }
            }
        }
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        val freshToken = bytes.joinToString("") { String.format(Locale.US, "%02x", it) }
        return McpConfig(enabled = false, port = 47821, allowLan = false, bearerToken = freshToken).also {
            saveConfig(context, it)
        }
    }

    fun saveConfig(context: Context, cfg: McpConfig) {
        val file = File(File(context.filesDir, "seelut_data").apply { mkdirs() }, "mcp_config.json")
        val o = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("port", cfg.port)
            put("allowLan", cfg.allowLan)
            put("token", cfg.bearerToken)
        }
        file.writeText(o.toString(2))
    }
}

/**
 * Pure JSON-RPC 2.0 Model Context Protocol (MCP) handler exposing full SeeLUT control
 * (Projects, Grade, DaVinci Node Graph, Reference Color AI, Background Render Queue, Glass UI)
 * to external AI agents (Antigravity, Claude, Cursor, Termux agents).
 */
class SeeLutMcpEngine(private val context: Context) {

    private val repo = ProjectRepository(context)

    fun handleJsonRpc(rawBody: String): JSONObject? {
        val req = runCatching { JSONObject(rawBody) }.getOrElse {
            return jsonRpcError(JSONObject.NULL, -32700, "Invalid JSON payload")
        }
        val id = if (req.has("id")) req.get("id") else JSONObject.NULL
        val method = req.optString("method")
        val params = req.optJSONObject("params") ?: JSONObject()

        // JSON-RPC Notifications (no id) require no response envelope unless error
        if (method.startsWith("notifications/")) {
            McpSyncBus.recordLog(method, "ack", true)
            return null
        }

        return try {
            when (method) {
                "initialize" -> {
                    McpSyncBus.recordLog("initialize", params.optJSONObject("clientInfo")?.optString("name").orEmpty().ifBlank { "AI Client" })
                    jsonRpcResult(id, JSONObject().apply {
                        put("protocolVersion", "2024-11-05")
                        put("capabilities", JSONObject().apply {
                            put("tools", JSONObject().put("listChanged", true))
                            put("resources", JSONObject().put("listChanged", true))
                            put("prompts", JSONObject().put("listChanged", false))
                        })
                        put("serverInfo", JSONObject().apply {
                            put("name", "seelut-mcp")
                            put("version", "2.3.0")
                        })
                        put("instructions", "SeeLUT Studio MCP Server. Inspect projects, edit primary/wheel/curve/HSL/film/FX grading, construct complex DaVinci Node Workflows (Serial, Parallel, Layer, Outside, Splitter/Combiner, Compound), run Local Reference Color AI matching, bake .cube 3D LUTs, and queue persistent background video/photo renders.")
                    })
                }
                "ping" -> jsonRpcResult(id, JSONObject())
                "tools/list" -> jsonRpcResult(id, JSONObject().put("tools", buildToolSchemas()))
                "tools/call" -> {
                    val toolName = params.optString("name")
                    val args = params.optJSONObject("arguments") ?: JSONObject()
                    val resultText = executeTool(toolName, args)
                    McpSyncBus.recordLog("tools/call:$toolName", "ok", true)
                    jsonRpcResult(id, JSONObject().apply {
                        put("content", JSONArray().put(JSONObject().apply {
                            put("type", "text")
                            put("text", resultText)
                        }))
                        put("isError", false)
                    })
                }
                "resources/list" -> jsonRpcResult(id, JSONObject().put("resources", buildResourceList()))
                "resources/read" -> {
                    val uri = params.optString("uri")
                    val text = readResource(uri)
                    McpSyncBus.recordLog("resources/read", uri, true)
                    jsonRpcResult(id, JSONObject().put("contents", JSONArray().put(JSONObject().apply {
                        put("uri", uri)
                        put("mimeType", "application/json")
                        put("text", text)
                    })))
                }
                "prompts/list" -> jsonRpcResult(id, JSONObject().put("prompts", buildPromptList()))
                "prompts/get" -> {
                    val name = params.optString("name")
                    jsonRpcResult(id, buildPromptGet(name))
                }
                else -> jsonRpcError(id, -32601, "Method not found: $method")
            }
        } catch (t: Throwable) {
            McpSyncBus.recordLog(method, t.message ?: "error", false)
            if (method == "tools/call") {
                jsonRpcResult(id, JSONObject().apply {
                    put("content", JSONArray().put(JSONObject().apply {
                        put("type", "text")
                        put("text", "Error: ${t.message}")
                    }))
                    put("isError", true)
                })
            } else {
                jsonRpcError(id, -32603, t.message ?: "Internal MCP error")
            }
        }
    }

    private fun resolveProject(projectId: String?): SavedProject {
        val list = repo.loadProjects()
        if (list.isEmpty()) error("No projects exist in SeeLUT yet. Import a photo or video in SeeLUT first.")
        if (projectId.isNullOrBlank()) return list.first()
        return list.firstOrNull { it.id == projectId || it.name.equals(projectId, ignoreCase = true) }
            ?: error("Project '$projectId' not found")
    }

    private fun saveAndBroadcast(project: SavedProject): SavedProject {
        val updated = project.copy(updatedAtMillis = System.currentTimeMillis())
        repo.saveProject(updated)
        ThumbnailCache.invalidatePrefix("proj_${updated.id}_")
        McpSyncBus.emitProjectUpdate(updated)
        return updated
    }

    private fun executeTool(name: String, args: JSONObject): String = when (name) {
        "list_projects" -> {
            val projects = repo.loadProjects()
            val arr = JSONArray()
            projects.forEach { p ->
                arr.put(JSONObject().apply {
                    put("id", p.id)
                    put("name", p.name)
                    put("isVideo", p.isVideo)
                    put("durationMs", p.durationMs)
                    put("aspectRatio", p.aspectRatio)
                    put("lutId", p.grade.lutId)
                    put("lutName", p.grade.lutName)
                    put("nodeWorkflowEnabled", p.grade.nodeWorkflow.enabled)
                    put("nodeCount", p.grade.nodeWorkflow.nodes.size)
                })
            }
            JSONObject().put("count", projects.size).put("projects", arr).toString(2)
        }

        "get_project_grade" -> {
            val p = resolveProject(args.optString("projectId"))
            JSONObject().apply {
                put("projectId", p.id)
                put("name", p.name)
                put("isVideo", p.isVideo)
                put("grade", repo.gradeToJson(p.grade))
            }.toString(2)
        }

        "update_grade" -> {
            val proj = resolveProject(args.optString("projectId"))
            val nodeId = args.optString("nodeId").takeIf { it.isNotBlank() }
            var root = proj.grade
            if (nodeId != null && !root.nodeWorkflow.enabled) {
                root = root.copy(nodeWorkflow = NodeGraphEngine.ensureInitialized(root))
            }
            val targetGrade = if (nodeId != null) {
                root.nodeWorkflow.findNode(nodeId)?.params ?: error("Node '$nodeId' not found")
            } else {
                root.activeEditingGrade()
            }

            val patched = patchGradeFromJson(targetGrade, args)
            val finalRoot = if (nodeId != null) {
                val updatedNodes = root.nodeWorkflow.nodes.map {
                    if (it.id == nodeId) it.copy(params = patched.copy(crop = CropTransformParams(), nodeWorkflow = ColorNodeGraph())) else it
                }
                root.copy(nodeWorkflow = root.nodeWorkflow.copy(nodes = updatedNodes, selectedNodeId = nodeId))
            } else {
                root.withEditedNodeParams(patched)
            }
            val saved = saveAndBroadcast(proj.copy(grade = finalRoot))
            JSONObject().put("status", "updated").put("projectId", saved.id).put("nodeCount", saved.grade.nodeWorkflow.nodes.size).toString(2)
        }

        "apply_lut" -> {
            val proj = resolveProject(args.optString("projectId"))
            val luts = BuiltInLuts.all + repo.loadCustomLuts()
            val lutId = args.optString("lutId")
            val lut = if (lutId.isBlank() || lutId == "none") null else luts.firstOrNull { it.id == lutId || it.title.equals(lutId, true) }
                ?: error("LUT '$lutId' not found")
            val intensity = args.optDouble("intensity", 1.0).toFloat().coerceIn(0f, 1f)
            val lut2Id = args.optString("lut2Id").takeIf { it.isNotBlank() }
            val lut2 = lut2Id?.let { id -> luts.firstOrNull { it.id == id || it.title.equals(id, true) } }
            val lut2Int = args.optDouble("lut2Intensity", 0.65).toFloat().coerceIn(0f, 1f)

            val cur = proj.grade.activeEditingGrade()
            val edited = cur.copy(
                lutId = lut?.id,
                lutName = lut?.title,
                lutIntensity = if (lut == null) 1f else intensity,
                lutStackEnabled = lut2 != null,
                lut2Id = lut2?.id,
                lut2Name = lut2?.title,
                lut2Intensity = lut2Int
            )
            saveAndBroadcast(proj.copy(grade = proj.grade.withEditedNodeParams(edited)))
            JSONObject().put("status", "applied").put("lut", lut?.title ?: "None").put("lut2", lut2?.title ?: "None").toString(2)
        }

        "list_luts" -> {
            val luts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
            val arr = JSONArray()
            luts.forEach {
                arr.put(JSONObject().put("id", it.id).put("title", it.title).put("category", it.category).put("size", it.size))
            }
            JSONObject().put("count", luts.size).put("luts", arr).toString(2)
        }

        "list_presets" -> {
            val list = repo.loadPresets()
            val arr = JSONArray()
            list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("builtIn", it.isBuiltIn)) }
            JSONObject().put("presets", arr).toString(2)
        }

        "apply_preset" -> {
            val proj = resolveProject(args.optString("projectId"))
            val pid = args.optString("presetId")
            val preset = repo.loadPresets().firstOrNull { it.id == pid || it.name.equals(pid, true) }
                ?: error("Preset '$pid' not found")
            saveAndBroadcast(proj.copy(grade = preset.grade.copy(crop = proj.grade.crop)))
            JSONObject().put("status", "applied").put("preset", preset.name).toString(2)
        }

        "save_preset" -> {
            val proj = resolveProject(args.optString("projectId"))
            val name = args.optString("name").ifBlank { "${proj.name} AI Look" }
            repo.saveCustomPreset(name, proj.grade)
            JSONObject().put("status", "saved").put("presetName", name).toString(2)
        }

        "bake_cube_lut" -> {
            val proj = resolveProject(args.optString("projectId"))
            val size = args.optInt("size", 33).let { if (it in setOf(17, 33, 64, 65)) it else 33 }
            val title = args.optString("title").ifBlank { "${proj.name}_AI_$size" }
            val allLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
            val lutsMap = allLuts.associateBy { it.id }
            val baseLut = lutsMap[proj.grade.lutId]
            val lut2 = if (proj.grade.lutStackEnabled) lutsMap[proj.grade.lut2Id] else null
            val baked = NativeColorBridge.bakeToLut3D(proj.grade, baseLut, size, title, lut2, lutsMap)
            repo.saveCustomLut(baked)
            JSONObject().put("status", "baked").put("lutId", baked.id).put("title", baked.title).put("size", baked.size).toString(2)
        }

        "get_node_graph" -> {
            val proj = resolveProject(args.optString("projectId"))
            val g = NodeGraphEngine.ensureInitialized(proj.grade)
            repo.gradeToJson(proj.grade.copy(nodeWorkflow = g)).getJSONObject("nodeWorkflow").toString(2)
        }

        "apply_node_template" -> {
            val proj = resolveProject(args.optString("projectId"))
            val tplName = args.optString("template", NodeWorkflowTemplate.CINEMA_CST_PARALLEL.name)
            val tpl = runCatching { NodeWorkflowTemplate.valueOf(tplName) }
                .getOrElse { error("Unknown template '$tplName'") }
            val nextGraph = NodeGraphEngine.buildTemplate(tpl, proj.grade.crop)
            val saved = saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = nextGraph)))
            JSONObject().put("status", "applied").put("template", tpl.title).put("nodes", saved.grade.nodeWorkflow.nodes.size).toString(2)
        }

        "add_workflow_node" -> {
            val proj = resolveProject(args.optString("projectId"))
            var graph = NodeGraphEngine.ensureInitialized(proj.grade)
            val target = args.optString("afterNodeId").ifBlank { graph.selectedNodeId }
            val action = args.optString("action", "SERIAL").uppercase(Locale.US)
            val label = args.optString("label").takeIf { it.isNotBlank() }
            val bm = runCatching { NodeBlendMode.valueOf(args.optString("blendMode", "OVERLAY")) }.getOrDefault(NodeBlendMode.OVERLAY)
            graph = when (action) {
                "BEFORE" -> NodeGraphEngine.addSerialBefore(graph, target)
                "PARALLEL" -> NodeGraphEngine.addMixerBranch(graph, target, isLayerMixer = false)
                "LAYER" -> NodeGraphEngine.addMixerBranch(graph, target, isLayerMixer = true, blendMode = bm)
                "OUTSIDE" -> NodeGraphEngine.addOutsideNode(graph, target)
                "SPLIT_YCBCR" -> NodeGraphEngine.addSplitterCombinerAfter(graph, target, yCbCrMode = true)
                "SPLIT_RGB" -> NodeGraphEngine.addSplitterCombinerAfter(graph, target, yCbCrMode = false)
                "KEY_MIXER" -> NodeGraphEngine.addKeyMixer(graph, target)
                "CST" -> NodeGraphEngine.addNodeAfter(graph, target, ColorNodeType.CST, label)
                "LUT" -> NodeGraphEngine.addNodeAfter(graph, target, ColorNodeType.LUT, label)
                "FILM_FX" -> NodeGraphEngine.addNodeAfter(graph, target, ColorNodeType.FILM_FX, label)
                "GROUP_COMPOUND" -> NodeGraphEngine.wrapNodeIntoCompound(graph, target)
                "UNPACK_COMPOUND" -> NodeGraphEngine.unpackCompoundNode(graph, target)
                else -> NodeGraphEngine.addNodeAfter(graph, target, ColorNodeType.SERIAL, label)
            }
            if (label != null && action !in setOf("CST", "LUT", "FILM_FX", "SERIAL")) {
                graph = graph.copy(nodes = graph.nodes.map { if (it.id == graph.selectedNodeId) it.copy(label = label) else it })
            }
            saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = graph)))
            JSONObject().put("status", "added").put("selectedNodeId", graph.selectedNodeId).put("nodeCount", graph.nodes.size).toString(2)
        }

        "edit_node_meta" -> {
            val proj = resolveProject(args.optString("projectId"))
            val graph = NodeGraphEngine.ensureInitialized(proj.grade)
            val nodeId = args.optString("nodeId").ifBlank { graph.selectedNodeId }
            val updated = graph.nodes.map { n ->
                if (n.id != nodeId) n else n.copy(
                    label = args.optString("label").takeIf { it.isNotBlank() } ?: n.label,
                    bypassed = if (args.has("bypassed")) args.getBoolean("bypassed") else n.bypassed,
                    soloHighlight = if (args.has("soloHighlight")) args.getBoolean("soloHighlight") else n.soloHighlight,
                    nodeOpacity = if (args.has("nodeOpacity")) args.getDouble("nodeOpacity").toFloat().coerceIn(0f, 1f) else n.nodeOpacity,
                    keyGain = if (args.has("keyGain")) args.getDouble("keyGain").toFloat().coerceIn(0f, 3f) else n.keyGain,
                    keyInvert = if (args.has("keyInvert")) args.getBoolean("keyInvert") else n.keyInvert,
                    blendMode = args.optString("blendMode").takeIf { it.isNotBlank() }
                        ?.let { runCatching { NodeBlendMode.valueOf(it) }.getOrNull() } ?: n.blendMode,
                    keyMixOp = args.optString("keyMixOp").takeIf { it.isNotBlank() }
                        ?.let { runCatching { KeyMixOp.valueOf(it) }.getOrNull() } ?: n.keyMixOp
                )
            }
            saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = graph.copy(nodes = updated, selectedNodeId = nodeId))))
            JSONObject().put("status", "updated").put("nodeId", nodeId).toString(2)
        }

        "connect_node_pins" -> {
            val proj = resolveProject(args.optString("projectId"))
            val graph = NodeGraphEngine.ensureInitialized(proj.grade)
            val fromId = args.optString("fromNodeId")
            val toId = args.optString("toNodeId")
            val pin = runCatching { NodePinType.valueOf(args.optString("pinType", "RGB")) }.getOrDefault(NodePinType.RGB)
            val slot = args.optInt("toSlot", 0).coerceIn(0, 3)
            val next = NodeGraphEngine.connectPins(graph, fromId, toId, pin, slot)
            saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = next)))
            JSONObject().put("status", "connected").put("links", next.links.size).toString(2)
        }

        "delete_workflow_node" -> {
            val proj = resolveProject(args.optString("projectId"))
            val graph = NodeGraphEngine.ensureInitialized(proj.grade)
            val next = NodeGraphEngine.deleteNode(graph, args.optString("nodeId"))
            saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = next)))
            JSONObject().put("status", "deleted").put("nodeCount", next.nodes.size).toString(2)
        }

        "auto_layout_nodes" -> {
            val proj = resolveProject(args.optString("projectId"))
            val graph = NodeGraphEngine.autoLayout(NodeGraphEngine.ensureInitialized(proj.grade))
            saveAndBroadcast(proj.copy(grade = proj.grade.copy(nodeWorkflow = graph)))
            JSONObject().put("status", "laid_out").put("nodeCount", graph.nodes.size).toString(2)
        }

        "match_color_from_reference" -> {
            val target = resolveProject(args.optString("targetProjectId"))
            val ref = resolveProject(args.optString("referenceProjectId"))
            if (target.id == ref.id) error("Reference project must be different from target project")
            val tgtUri = target.photoUriString?.let { Uri.parse(it) } ?: error("Target media unavailable")
            val refUri = ref.photoUriString?.let { Uri.parse(it) } ?: error("Reference media unavailable")

            val tgtBmp = loadProjectFrame(target, tgtUri) ?: error("Could not decode target media")
            val rawRefBmp = loadProjectFrame(ref, refUri) ?: error("Could not decode reference media")
            val allLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
            val lutsMap = allLuts.associateBy { it.id }

            // Render reference project with its existing grade/nodes first so AI copies the graded look!
            val gradedRef = Bitmap.createBitmap(rawRefBmp.width, rawRefBmp.height, Bitmap.Config.ARGB_8888)
            NativeColorBridge.gradeBitmap(
                rawRefBmp, gradedRef, ref.grade,
                lutsMap[ref.grade.lutId],
                if (ref.grade.lutStackEnabled) lutsMap[ref.grade.lut2Id] else null,
                false, lutsMap
            )

            val opts = AiColorMatchOptions(
                strength = args.optDouble("strength", 0.85).toFloat().coerceIn(0f, 1.25f),
                matchToneAndCurves = args.optBoolean("matchTone", true),
                matchWheelsAndBalance = args.optBoolean("matchWheels", true),
                matchHslAndPalette = args.optBoolean("matchHsl", true),
                matchOpticsAndTexture = args.optBoolean("matchOptics", true),
                generateNodeWorkflow = args.optBoolean("generateNodes", true),
                inheritReferenceNodesAndLuts = args.optBoolean("inheritRefNodes", true)
            )
            val result = LocalColorMatchAi.matchFromBitmaps(
                targetBitmap = tgtBmp,
                referenceBitmap = gradedRef,
                referenceLabel = ref.name,
                luts = allLuts,
                referenceProject = ref,
                options = opts
            )
            tgtBmp.recycle(); rawRefBmp.recycle(); gradedRef.recycle()

            val appliedGrade = result.matchedGrade.copy(crop = target.grade.crop)
            saveAndBroadcast(target.copy(grade = appliedGrade))
            JSONObject().apply {
                put("status", "matched")
                put("targetProject", target.name)
                put("referenceProject", ref.name)
                put("title", result.summaryTitle)
                put("summary", JSONArray(result.summaryLines))
                put("nodeCount", appliedGrade.nodeWorkflow.nodes.size)
            }.toString(2)
        }

        "enqueue_background_render" -> {
            val proj = resolveProject(args.optString("projectId"))
            val uri = proj.photoUriString?.let { Uri.parse(it) } ?: error("Project media URI missing")
            val fmtStr = args.optString("format", if (proj.isVideo) "MP4" else "JPG").uppercase(Locale.US)
            val record = if (fmtStr == "MP4" && proj.isVideo) {
                RenderQueueManager.enqueueVideoRender(context, proj.name, uri, proj.grade)
            } else {
                val imgFmt = when (fmtStr) {
                    "PNG" -> ExportImageFormat.PNG
                    "WEBP" -> ExportImageFormat.WEBP
                    else -> ExportImageFormat.JPG
                }
                RenderQueueManager.enqueueImageRender(context, proj.name, uri, imgFmt, proj.grade)
            }
            JSONObject().put("jobId", record.id).put("status", record.status.name).put("kind", record.kind.label).toString(2)
        }

        "list_render_jobs" -> {
            RenderQueueManager.ensureLoaded(context)
            val jobs = RenderQueueManager.jobs.value
            val arr = JSONArray()
            jobs.forEach { j ->
                arr.put(JSONObject().apply {
                    put("id", j.id)
                    put("project", j.projectName)
                    put("kind", j.kind.name)
                    put("status", j.status.name)
                    put("progress", j.progress)
                    put("detail", j.detail)
                    put("outputPath", j.outputPath ?: "")
                })
            }
            JSONObject().put("jobs", arr).toString(2)
        }

        "manage_render_job" -> {
            val jobId = args.optString("jobId")
            when (args.optString("action", "CANCEL").uppercase(Locale.US)) {
                "CANCEL" -> RenderQueueManager.requestCancel(context, jobId)
                "RETRY" -> RenderQueueManager.retryJob(context, jobId)
                "CLEAR_DONE" -> RenderQueueManager.clearCompleted(context)
            }
            JSONObject().put("status", "ok").toString(2)
        }

        "manage_glass_and_diagnostics" -> {
            val action = args.optString("action", "GET").uppercase(Locale.US)
            if (action == "SET") {
                var cfg = repo.loadGlassConfig()
                args.optString("preset").takeIf { it.isNotBlank() }?.let { pName ->
                    runCatching { GlassPreset.valueOf(pName.uppercase(Locale.US)) }.getOrNull()?.let {
                        cfg = GlassConfig.fromPreset(it)
                    }
                }
                if (args.has("transparency")) cfg = cfg.copy(preset = GlassPreset.CUSTOM, transparency = args.getDouble("transparency").toFloat().coerceIn(0.2f, 0.98f))
                if (args.has("blurDp")) cfg = cfg.copy(preset = GlassPreset.CUSTOM, blurDp = args.getDouble("blurDp").toFloat().coerceIn(0f, 36f))
                if (args.has("refraction")) cfg = cfg.copy(preset = GlassPreset.CUSTOM, refraction = args.getDouble("refraction").toFloat().coerceIn(0f, 100f))
                repo.saveGlassConfig(cfg)
                var prefs = repo.loadAppPrefs()
                if (args.has("sfxEnabled")) {
                    prefs = prefs.copy(sfxEnabled = args.getBoolean("sfxEnabled"))
                    repo.saveAppPrefs(prefs)
                }
                McpSyncBus.emitGlassUpdate(cfg, prefs.sfxEnabled)
            }
            val glass = repo.loadGlassConfig()
            val prefs = repo.loadAppPrefs()
            val compliance = PlayLicenseCompliance.inspect(context)
            JSONObject().apply {
                put("glassPreset", glass.preset.name)
                put("transparency", glass.transparency)
                put("blurDp", glass.blurDp)
                put("refraction", glass.refraction)
                put("sfxEnabled", prefs.sfxEnabled)
                put("rustNativeLoaded", NativeColorBridge.isNativeLoaded)
                put("buildMode", if (compliance.isReleaseBuild) "RELEASE" else "DEBUG")
                put("signingScheme", compliance.signingSchemeSummary)
            }.toString(2)
        }

        else -> error("Unknown tool: $name")
    }

    private fun loadProjectFrame(project: SavedProject, uri: Uri): Bitmap? {
        return if (project.isVideo) {
            VideoEngine.extractFrame(context, uri, 0L, exact = true, maxDim = 320)
        } else {
            MediaExporter.loadUserBitmap(context, uri, maxDim = 320)
        }
    }

    private fun patchGradeFromJson(base: ColorGradeParams, args: JSONObject): ColorGradeParams {
        fun f(key: String, cur: Float, minV: Float, maxV: Float): Float =
            if (args.has(key)) args.getDouble(key).toFloat().coerceIn(minV, maxV) else cur

        fun wheel(key: String, cur: ColorWheelValue): ColorWheelValue {
            val w = args.optJSONObject(key) ?: return cur
            return ColorWheelValue(
                r = w.optDouble("r", cur.r.toDouble()).toFloat().coerceIn(-1f, 1f),
                g = w.optDouble("g", cur.g.toDouble()).toFloat().coerceIn(-1f, 1f),
                b = w.optDouble("b", cur.b.toDouble()).toFloat().coerceIn(-1f, 1f),
                luma = w.optDouble("luma", cur.luma.toDouble()).toFloat().coerceIn(-1f, 1f)
            )
        }

        val nextMaskLayers = if (args.has("maskLayers")) {
            repo.gradeFromJson(JSONObject().put("maskLayers", args.getJSONArray("maskLayers"))).maskLayers
        } else base.maskLayers

        val fxArg = args.optJSONObject("effects")
        val nextEffects = if (fxArg != null) base.effects.copy(
            grainAmount = fxArg.optDouble("grainAmount", base.effects.grainAmount.toDouble()).toFloat().coerceIn(0f, 1f),
            halationAmount = fxArg.optDouble("halationAmount", base.effects.halationAmount.toDouble()).toFloat().coerceIn(0f, 1f),
            diffusionAmount = fxArg.optDouble("diffusionAmount", base.effects.diffusionAmount.toDouble()).toFloat().coerceIn(0f, 1f),
            bloomIntensity = fxArg.optDouble("bloomIntensity", base.effects.bloomIntensity.toDouble()).toFloat().coerceIn(0f, 1f),
            vignetteAmount = fxArg.optDouble("vignetteAmount", base.effects.vignetteAmount.toDouble()).toFloat().coerceIn(-1f, 1f),
            chromaticAberration = fxArg.optDouble("chromaticAberration", base.effects.chromaticAberration.toDouble()).toFloat().coerceIn(0f, 1f)
        ) else base.effects

        val flArg = args.optJSONObject("filmLook")
        val nextFilm = if (flArg != null) base.filmLook.copy(
            blend = flArg.optDouble("blend", base.filmLook.blend.toDouble()).toFloat().coerceIn(0f, 1f),
            stockIndex = flArg.optInt("stockIndex", base.filmLook.stockIndex).coerceIn(0, 5),
            warmth = flArg.optDouble("warmth", base.filmLook.warmth.toDouble()).toFloat().coerceIn(-1f, 1f),
            printContrast = flArg.optDouble("printContrast", base.filmLook.printContrast.toDouble()).toFloat().coerceIn(-1f, 1f)
        ) else base.filmLook

        val cstArg = args.optJSONObject("cst")
        val nextCst = if (cstArg != null) base.cst.copy(
            inputSpace = cstArg.optString("inputSpace").takeIf { it.isNotBlank() }?.let { runCatching { ColorSpaceOption.valueOf(it) }.getOrNull() } ?: base.cst.inputSpace,
            outputSpace = cstArg.optString("outputSpace").takeIf { it.isNotBlank() }?.let { runCatching { OutputColorSpaceOption.valueOf(it) }.getOrNull() } ?: base.cst.outputSpace,
            toneMap = cstArg.optString("toneMap").takeIf { it.isNotBlank() }?.let { runCatching { ToneMapOption.valueOf(it) }.getOrNull() } ?: base.cst.toneMap
        ) else base.cst

        return base.copy(
            exposure = f("exposure", base.exposure, -3f, 3f),
            brightness = f("brightness", base.brightness, -1f, 1f),
            contrast = f("contrast", base.contrast, -1f, 1f),
            highlights = f("highlights", base.highlights, -1f, 1f),
            shadows = f("shadows", base.shadows, -1f, 1f),
            whites = f("whites", base.whites, -1f, 1f),
            blacks = f("blacks", base.blacks, -1f, 1f),
            temperature = f("temperature", base.temperature, -1f, 1f),
            tint = f("tint", base.tint, -1f, 1f),
            saturation = f("saturation", base.saturation, -1f, 1f),
            vibrance = f("vibrance", base.vibrance, -1f, 1f),
            fade = f("fade", base.fade, 0f, 1f),
            liftWheel = wheel("liftWheel", base.liftWheel),
            gammaWheel = wheel("gammaWheel", base.gammaWheel),
            gainWheel = wheel("gainWheel", base.gainWheel),
            offsetWheel = wheel("offsetWheel", base.offsetWheel),
            cst = nextCst,
            filmLook = nextFilm,
            effects = nextEffects,
            maskLayers = nextMaskLayers
        )
    }

    private fun readResource(uri: String): String = when (uri) {
        "seelut://projects" -> executeTool("list_projects", JSONObject())
        "seelut://luts" -> executeTool("list_luts", JSONObject())
        "seelut://render-queue" -> executeTool("list_render_jobs", JSONObject())
        "seelut://compliance" -> PlayLicenseCompliance.inspect(context).toShareableSummary()
        else -> error("Unknown resource URI: $uri")
    }

    private fun buildResourceList(): JSONArray = JSONArray().apply {
        listOf(
            Triple("seelut://projects", "Projects Library", "All imported photo/video projects & active node counts"),
            Triple("seelut://luts", "3D LUT Catalog", "Built-in and imported/baked .cube 3D LUTs"),
            Triple("seelut://render-queue", "Local Cloud Render Queue", "Background ForegroundService export status & progress"),
            Triple("seelut://compliance", "APK License & Integrity Report", "APK signing, permissions audit & Play Protect readiness")
        ).forEach { (uri, name, desc) ->
            put(JSONObject().put("uri", uri).put("name", name).put("description", desc).put("mimeType", "application/json"))
        }
    }

    private fun buildPromptList(): JSONArray = JSONArray().apply {
        put(JSONObject().put("name", "cinematic_teal_orange").put("description", "Construct a 6-node DaVinci Resolve CST + Parallel + Halation teal/orange look"))
        put(JSONObject().put("name", "clone_reference_mood").put("description", "Analyze a reference project and synthesize matching nodes on target footage"))
    }

    private fun buildPromptGet(name: String): JSONObject {
        val text = when (name) {
            "clone_reference_mood" -> "Call list_projects to pick targetProjectId and referenceProjectId, then invoke match_color_from_reference with generateNodes=true and inheritRefNodes=true, inspect the resulting node graph with get_node_graph, and queue export via enqueue_background_render."
            else -> "Call list_projects, apply_node_template(template='CINEMA_CST_PARALLEL'), refine nodes with update_grade and edit_node_meta, then enqueue_background_render."
        }
        return JSONObject().put("description", name).put("messages", JSONArray().put(JSONObject().apply {
            put("role", "user")
            put("content", JSONObject().put("type", "text").put("text", text))
        }))
    }

    private fun buildToolSchemas(): JSONArray = JSONArray().apply {
        fun schema(vararg props: Pair<String, String>, required: List<String> = emptyList()): JSONObject {
            val pObj = JSONObject()
            props.forEach { (k, desc) ->
                pObj.put(k, JSONObject().put("type", if (k in setOf("intensity", "lut2Intensity", "exposure", "contrast", "strength", "nodeOpacity", "keyGain", "transparency", "blurDp", "refraction")) "number"
                else if (k in setOf("bypassed", "soloHighlight", "keyInvert", "generateNodes", "inheritRefNodes", "matchTone", "matchWheels", "matchHsl", "matchOptics", "sfxEnabled")) "boolean"
                else if (k in setOf("size", "toSlot")) "integer"
                else if (k in setOf("liftWheel", "gammaWheel", "gainWheel", "offsetWheel", "cst", "filmLook", "effects")) "object"
                else if (k == "maskLayers") "array"
                else "string").put("description", desc))
            }
            return JSONObject().apply {
                put("type", "object")
                put("properties", pObj)
                if (required.isNotEmpty()) put("required", JSONArray(required))
            }
        }
        fun tool(name: String, desc: String, schemaObj: JSONObject, requiredKeys: List<String> = emptyList()): JSONObject {
            if (requiredKeys.isNotEmpty() && !schemaObj.has("required")) {
                schemaObj.put("required", JSONArray(requiredKeys))
            }
            return JSONObject().put("name", name).put("description", desc).put("inputSchema", schemaObj)
        }

        put(tool("list_projects", "List all video & photo projects in SeeLUT", schema()))
        put(tool("get_project_grade", "Inspect full color grade & DaVinci node tree of a project", schema("projectId" to "Target project ID (default latest)")))
        put(tool("update_grade", "Modify exposure, contrast, balance, lift/gamma/gain wheels, CST, filmLook, effects, or maskLayers on a project or specific node",
            schema("projectId" to "Target project ID", "nodeId" to "Optional node ID inside nodeWorkflow", "exposure" to "-3..3", "contrast" to "-1..1", "highlights" to "-1..1", "shadows" to "-1..1", "temperature" to "-1..1", "tint" to "-1..1", "saturation" to "-1..1", "vibrance" to "-1..1", "fade" to "0..1", "liftWheel" to "{r,g,b,luma}", "gammaWheel" to "{r,g,b,luma}", "gainWheel" to "{r,g,b,luma}", "offsetWheel" to "{r,g,b,luma}", "cst" to "{inputSpace,outputSpace,toneMap}", "filmLook" to "{blend,stockIndex,warmth,printContrast}", "effects" to "{grainAmount,halationAmount,diffusionAmount,bloomIntensity,vignetteAmount}", "maskLayers" to "MaskLayer JSON array")))
        put(tool("apply_lut", "Apply primary and optional stacked secondary 3D LUT", schema("projectId" to "Project ID", "lutId" to "LUT ID or title ('none' clears)", "intensity" to "0..1", "lut2Id" to "Optional 2nd LUT", "lut2Intensity" to "0..1"), listOf("lutId")))
        put(tool("list_luts", "List all built-in and imported/baked 3D LUTs", schema()))
        put(tool("list_presets", "List saved & built-in presets", schema()))
        put(tool("apply_preset", "Apply a saved preset onto a project", schema("projectId" to "Project ID", "presetId" to "Preset ID or name"), listOf("presetId")))
        put(tool("save_preset", "Save a project grade + node tree as a reusable preset", schema("projectId" to "Project ID", "name" to "Preset name"), listOf("name")))
        put(tool("bake_cube_lut", "Bake current grade / complex node graph into a .cube 3D LUT in My LUTs", schema("projectId" to "Project ID", "size" to "17, 33, or 64", "title" to "LUT title")))
        put(tool("get_node_graph", "Inspect the DaVinci Resolve node graph DAG of a project", schema("projectId" to "Project ID")))
        put(tool("apply_node_template", "Replace node workflow with a DaVinci Resolve pro template (THREE_NODE_STANDARD, CINEMA_CST_PARALLEL, PORTRAIT_INSIDE_OUTSIDE, YCBCR_SPLIT_COMBINE, RGB_CHANNEL_SPLIT)", schema("projectId" to "Project ID", "template" to "Template enum name"), listOf("template")))
        put(tool("add_workflow_node", "Add Serial, Before, Parallel Mixer, Layer Mixer, Outside (Inverted Key), Splitter/Combiner, KeyMixer, CST, LUT, FilmFX, or Compound node", schema("projectId" to "Project ID", "afterNodeId" to "Anchor node ID", "action" to "SERIAL|BEFORE|PARALLEL|LAYER|OUTSIDE|SPLIT_YCBCR|SPLIT_RGB|KEY_MIXER|CST|LUT|FILM_FX|GROUP_COMPOUND|UNPACK_COMPOUND", "label" to "Optional node label", "blendMode" to "Blend mode for LAYER"), listOf("action")))
        put(tool("edit_node_meta", "Update node label, bypass state, key invert (Outside), node opacity, keyGain, blendMode, or keyMixOp", schema("projectId" to "Project ID", "nodeId" to "Node ID", "label" to "Node title", "bypassed" to "Bypass node", "soloHighlight" to "B&W matte highlight", "nodeOpacity" to "0..1", "keyGain" to "0..3", "keyInvert" to "Invert Key Out matte", "blendMode" to "NORMAL|MULTIPLY|SCREEN|OVERLAY|SOFT_LIGHT|HARD_LIGHT|ADD|COLOR_DODGE|DIFFERENCE", "keyMixOp" to "ADD|SUBTRACT|INTERSECT|XOR")))
        put(tool("connect_node_pins", "Wire an RGB (green) or KEY (blue) output pin to a downstream node input slot without cycles", schema("projectId" to "Project ID", "fromNodeId" to "Source node ID", "toNodeId" to "Target node ID", "pinType" to "RGB|KEY", "toSlot" to "0..3"), listOf("fromNodeId", "toNodeId")))
        put(tool("delete_workflow_node", "Delete a node and automatically bridge upstream -> downstream RGB flow", schema("projectId" to "Project ID", "nodeId" to "Node ID to remove"), listOf("nodeId")))
        put(tool("auto_layout_nodes", "Recompute clean hierarchical left-to-right column positions for all nodes", schema("projectId" to "Project ID")))
        put(tool("match_color_from_reference", "Local Color Transfer AI: analyze a reference project/frame via Rust color signatures and copy tone, 3-zone LGG wheels, 8-band HSL, optics & full DaVinci Node Workflow onto target project", schema("targetProjectId" to "Project to grade", "referenceProjectId" to "Reference project to clone look & nodes from", "strength" to "0..1.25", "generateNodes" to "Generate DaVinci Node Graph", "inheritRefNodes" to "Inherit Reference LUT & Node Tree", "matchTone" to "Match exposure/contrast/CDF curve", "matchWheels" to "Match WB & L/G/G wheels", "matchHsl" to "Match 8-band HSL palette", "matchOptics" to "Match vignette/grain/diffusion"), listOf("referenceProjectId")))
        put(tool("enqueue_background_render", "Start persistent local ForegroundService render (MP4 Video or Full-Res Photo) that continues even if Recent Apps is cleared", schema("projectId" to "Project ID", "format" to "MP4|JPG|PNG|WEBP")))
        put(tool("list_render_jobs", "Inspect queued, active, and completed local background renders", schema()))
        put(tool("manage_render_job", "Cancel, retry, or clear completed background render jobs", schema("jobId" to "Render job ID", "action" to "CANCEL|RETRY|CLEAR_DONE"), listOf("action")))
        put(tool("manage_glass_and_diagnostics", "Get or set Clear Liquid Glass UI & Camera SFX settings and inspect APK release/Rust status", schema("action" to "GET|SET", "preset" to "CLEAR|FROSTED|BLUR", "transparency" to "0.2..0.98", "blurDp" to "0..36", "refraction" to "0..100", "sfxEnabled" to "Enable dial/shutter SFX")))
    }

    private fun jsonRpcResult(id: Any, result: JSONObject): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("result", result)
    }

    private fun jsonRpcError(id: Any, code: Int, message: String): JSONObject = JSONObject().apply {
        put("jsonrpc", "2.0")
        put("id", id)
        put("error", JSONObject().apply {
            put("code", code)
            put("message", message)
        })
    }
}
