package com.seelut.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.seelut.app.R
import com.seelut.app.audio.CameraSoundEngine
import com.seelut.app.color.*
import com.seelut.app.mcp.McpServerService
import com.seelut.app.mcp.McpSyncBus
import com.seelut.app.project.*
import com.seelut.app.render.RenderQueueManager
import com.seelut.app.ui.glass.LiquidGlassTabBar
import com.seelut.app.ui.glass.LiquidTabItem
import com.seelut.app.ui.screens.AiReferenceMatchDialog
import com.seelut.app.ui.screens.EditorScreen
import com.seelut.app.ui.screens.LutsLibraryScreen
import com.seelut.app.ui.screens.McpServerHubDialog
import com.seelut.app.ui.screens.ProjectsScreen
import com.seelut.app.ui.screens.RenderQueueModalSheet
import com.seelut.app.ui.screens.SettingsModalDialog
import com.seelut.app.ui.theme.SeeLutTheme
import com.seelut.app.video.VideoEngine
import com.seelut.app.video.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SeeLutRootApp()
        }
    }
}

@Composable
private fun SeeLutRootApp() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val repo = remember(context) { ProjectRepository(context) }
    val renderer = remember(context) { GlesColorRenderer(context) }
    val stageController = remember(context) { GlMediaStageController(context) }

    DisposableEffect(renderer, stageController) {
        onDispose {
            stageController.release()
            renderer.release()
        }
    }

    val reduceMotion = remember(context) {
        runCatching {
            Settings.Global.getFloat(context.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) == 0f
        }.getOrDefault(false)
    }
    val powerSave = remember(context) {
        runCatching {
            (context.getSystemService(Context.POWER_SERVICE) as? PowerManager)?.isPowerSaveMode == true
        }.getOrDefault(false)
    }

    var rootTab by remember { mutableIntStateOf(0) } // 0 = Projects, 1 = LUTs
    var glassConfig by remember { mutableStateOf(repo.loadGlassConfig()) }
    var appPrefs by remember { mutableStateOf(repo.loadAppPrefs()) }
    CameraSoundEngine.enabled = appPrefs.sfxEnabled
    var colorAccurateMode by remember { mutableStateOf(false) }
    var showSettingsModal by remember { mutableStateOf(false) }
    var showInteractiveTour by remember { mutableStateOf(false) }
    var showRenderQueueModal by remember { mutableStateOf(false) }
    var showAiMatchDialog by remember { mutableStateOf(false) }
    var showMcpHubDialog by remember { mutableStateOf(false) }

    LaunchedEffect(context) {
        RenderQueueManager.ensureLoaded(context)
        val mcpCfg = McpSyncBus.loadOrCreateConfig(context)
        if (mcpCfg.enabled) McpServerService.start(context)
    }
    val renderJobs by RenderQueueManager.jobs.collectAsState()
    val notificationPermLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    // 100% real user library (zero built-in dummy/sample projects)
    var projects by remember { mutableStateOf(repo.loadProjects()) }
    var sortOrder by remember { mutableStateOf(ProjectSortOrder.RECENTLY_EDITED) }
    var batchEditMode by remember { mutableStateOf(false) }
    var selectedBatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var copiedGrade by remember { mutableStateOf<ColorGradeParams?>(null) }

    var availableLuts by remember { mutableStateOf((BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }) }
    var linkedFolders by remember { mutableStateOf(repo.loadLinkedFolders()) }
    var presets by remember { mutableStateOf(repo.loadPresets()) }
    var librarySelectedLutId by remember { mutableStateOf<String?>("deep_cine") }
    var pendingLutForNextImport by remember { mutableStateOf<Lut3D?>(null) }

    // Active Editor Session State
    var isEditorOpen by remember { mutableStateOf(false) }
    var activeProject by remember { mutableStateOf<SavedProject?>(null) }
    var grade by remember { mutableStateOf(ColorGradeParams()) }
    var undoStack by remember { mutableStateOf<List<ColorGradeParams>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<ColorGradeParams>>(emptyList()) }
    var undoAnchorGrade by remember { mutableStateOf<ColorGradeParams?>(null) }

    var mediaAspect by remember { mutableFloatStateOf(1.333f) }
    var sourceThumb by remember { mutableStateOf<Bitmap?>(null) }
    var scopes by remember { mutableStateOf(ScopesData()) }
    var splitEnabled by remember { mutableStateOf(false) }
    var splitPosition by remember { mutableFloatStateOf(0.5f) }
    var showMaskOverlayTint by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pendingBakedCube by remember { mutableStateOf<Lut3D?>(null) }

    // Auto-sync live edits performed by external MCP AI clients directly into UI & GLES viewport
    LaunchedEffect(Unit) {
        McpSyncBus.projectUpdates.collect { updatedProj ->
            projects = withContext(Dispatchers.IO) { repo.loadProjects() }
            if (activeProject?.id == updatedProj.id) {
                activeProject = updatedProj
                grade = updatedProj.grade
            }
            availableLuts = (BuiltInLuts.all + withContext(Dispatchers.IO) { repo.loadCustomLuts() }).distinctBy { it.id }
            presets = withContext(Dispatchers.IO) { repo.loadPresets() }
            statusMessage = "AI MCP updated ${updatedProj.name}"
        }
    }

    LaunchedEffect(Unit) {
        McpSyncBus.glassUpdates.collect { (nextGlass, nextSfx) ->
            glassConfig = nextGlass
            appPrefs = appPrefs.copy(sfxEnabled = nextSfx)
            CameraSoundEngine.enabled = nextSfx
        }
    }

    // Hardware Video Editor state
    var videoMeta by remember { mutableStateOf(VideoMetadata(0L, 1280, 720, 0, 30)) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var isVideoPlaying by remember { mutableStateOf(false) }
    var isVideoMuted by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<Float?>(null) }

    // Gesture-grouped Undo history: collapses continuous slider drags into clean undo steps
    fun onGradeEdit(next: ColorGradeParams) {
        if (next == grade) return
        if (undoAnchorGrade == null) undoAnchorGrade = grade
        redoStack = emptyList()
        grade = next
    }

    LaunchedEffect(grade) {
        val anchor = undoAnchorGrade ?: return@LaunchedEffect
        delay(450L)
        if (anchor != grade) {
            undoStack = (undoStack + anchor).takeLast(40)
        }
        undoAnchorGrade = null
    }

    fun persistCurrentProject() {
        val proj = activeProject ?: return
        val updatedProj = proj.copy(grade = grade, updatedAtMillis = System.currentTimeMillis())
        activeProject = updatedProj
        ThumbnailCache.invalidatePrefix("proj_${proj.id}_")
        scope.launch {
            val nextList = withContext(Dispatchers.IO) {
                repo.saveProject(updatedProj)
                repo.loadProjects()
            }
            projects = nextList
        }
    }

    fun openProjectInEditor(proj: SavedProject) {
        activeProject = proj
        grade = proj.grade
        undoStack = emptyList()
        redoStack = emptyList()
        undoAnchorGrade = null
        videoPositionMs = 0L
        isVideoPlaying = false
        splitEnabled = false
        mediaAspect = proj.aspectRatio.coerceIn(0.45f, 2.4f)
        isEditorOpen = true
    }

    fun closeEditorAndSave() {
        stageController.pause()
        isVideoPlaying = false
        persistCurrentProject()
        isEditorOpen = false
    }

    BackHandler(enabled = isEditorOpen) {
        closeEditorAndSave()
    }

    val editingGrade = remember(grade) { grade.activeEditingGrade() }
    val lutsMap = remember(availableLuts) { availableLuts.associateBy { it.id } }
    val selectedLut1 = remember(editingGrade.lutId, availableLuts) {
        availableLuts.firstOrNull { it.id == editingGrade.lutId }
    }
    val selectedLut2 = remember(editingGrade.lut2Id, editingGrade.lutStackEnabled, availableLuts) {
        if (editingGrade.lutStackEnabled) availableLuts.firstOrNull { it.id == editingGrade.lut2Id } else null
    }

    // Attach callbacks from hardware stage controller cleanly
    LaunchedEffect(stageController) {
        stageController.onScopesUpdated = { s -> scopes = s }
        stageController.onPlayStateChanged = { playing -> isVideoPlaying = playing }
        stageController.onVideoMetadataReady = { dur, aspect ->
            videoMeta = videoMeta.copy(durationMs = dur)
            if (aspect > 0.1f) mediaAspect = aspect
        }
        stageController.onVideoPlaybackError = { err -> statusMessage = err }
    }

    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(2800L)
            statusMessage = null
        }
    }

    val activeUri = remember(activeProject?.photoUriString) {
        activeProject?.photoUriString?.let { Uri.parse(it) }
    }
    val isActiveVideo = activeProject?.isVideo == true

    // Load Photo bitmap OR bind Hardware Video SurfaceTexture cleanly when editor opens / switches media
    LaunchedEffect(isEditorOpen, activeProject?.id, activeUri, isActiveVideo) {
        if (!isEditorOpen) {
            stageController.pause()
            return@LaunchedEffect
        }
        val uri = activeUri
        if (uri == null) {
            statusMessage = "Media file unavailable. Pick a photo or video."
            return@LaunchedEffect
        }

        if (isActiveVideo) {
            val (meta, poster) = withContext(Dispatchers.IO) {
                val m = VideoEngine.readMetadata(context, uri)
                val p = VideoEngine.extractFrame(context, uri, 0L, exact = true, maxDim = 960)
                m to p
            }
            videoMeta = meta
            val uw = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.height else meta.width
            val uh = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.width else meta.height
            mediaAspect = (uw.toFloat() / uh.coerceAtLeast(1)).coerceIn(0.45f, 2.4f)
            sourceThumb = poster?.let {
                Bitmap.createScaledBitmap(it, 180, (180f * it.height / it.width.coerceAtLeast(1)).toInt().coerceAtLeast(90), true)
            }
            stageController.setMuted(isVideoMuted)
            stageController.setVideo(uri = uri, posterFrame = poster, autoPlay = false)
        } else {
            val photo = withContext(Dispatchers.IO) {
                MediaExporter.loadUserBitmap(context, uri, maxDim = 1440)
            }
            if (photo == null) {
                statusMessage = "Could not load image file."
                return@LaunchedEffect
            }
            mediaAspect = (photo.width.toFloat() / photo.height.coerceAtLeast(1)).coerceIn(0.45f, 2.4f)
            sourceThumb = Bitmap.createScaledBitmap(photo, 180, (180f * photo.height / photo.width.coerceAtLeast(1)).toInt().coerceAtLeast(90), true)
            stageController.setPhoto(photo)
        }
    }

    // Update GPU shader uniforms on stageController instantly (< 1ms per frame, 0 Bitmap allocs)
    LaunchedEffect(
        isEditorOpen, grade, selectedLut1, selectedLut2, lutsMap,
        splitEnabled, appPrefs.splitAxis, splitPosition, showMaskOverlayTint, appPrefs.scopeMode
    ) {
        if (!isEditorOpen) return@LaunchedEffect
        val activeMaskCount = editingGrade.effectiveMaskLayers().size
        val highlightBw = grade.nodeWorkflow.enabled &&
            grade.nodeWorkflow.activeEditableNode()?.soloHighlight == true
        stageController.updateRenderParams(
            nextGrade = grade,
            nextLut1 = selectedLut1,
            nextLut2 = selectedLut2,
            nextSplitPos = if (splitEnabled) splitPosition else -1f,
            nextSplitAxis = appPrefs.splitAxis,
            nextShowOverlay = showMaskOverlayTint && activeMaskCount > 0 && !splitEnabled,
            nextScopeEnabled = appPrefs.scopeMode != ScopeMode.HIDDEN,
            nextLutsMap = lutsMap,
            nextHighlightMatteBw = highlightBw
        )
    }

    // Lightweight seekbar ticker during hardware video playback (zero frame decoding!)
    LaunchedEffect(isEditorOpen, isActiveVideo, isVideoPlaying) {
        if (isEditorOpen && isActiveVideo && isVideoPlaying) {
            while (isVideoPlaying) {
                videoPositionMs = stageController.currentPositionMs()
                delay(75L)
            }
        }
    }

    fun persistReadPerm(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    var replacingMediaInEditor by remember { mutableStateOf(false) }

    suspend fun createOrUpdateMediaProject(uri: Uri, forceIsVideo: Boolean? = null) {
        val displayName = queryDisplayName(context, uri) ?: "Media"
        val isVid = withContext(Dispatchers.IO) {
            forceIsVideo ?: MediaExporter.detectIsVideoMedia(context, uri, displayName)
        }
        val starterGrade = pendingLutForNextImport?.let { lut ->
            pendingLutForNextImport = null
            ColorGradeParams(lutId = lut.id, lutName = lut.title, lutIntensity = 1f)
        }

        val newProj = withContext(Dispatchers.IO) {
            if (isVid) {
                val meta = VideoEngine.readMetadata(context, uri)
                val uw = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.height else meta.width
                val uh = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.width else meta.height
                val ratio = (uw.toFloat() / uh.coerceAtLeast(1)).coerceIn(0.6f, 1.85f)
                if (replacingMediaInEditor && activeProject != null) {
                    activeProject!!.copy(photoUriString = uri.toString(), isVideo = true, durationMs = meta.durationMs, aspectRatio = ratio, updatedAtMillis = System.currentTimeMillis())
                } else {
                    SavedProject("vid_${UUID.randomUUID()}", displayName, uri.toString(), isVideo = true, durationMs = meta.durationMs, aspectRatio = ratio, grade = starterGrade ?: ColorGradeParams())
                }
            } else {
                val bmp = MediaExporter.loadUserBitmap(context, uri, maxDim = 400)
                val ratio = if (bmp != null) (bmp.width.toFloat() / bmp.height.coerceAtLeast(1)).coerceIn(0.6f, 1.85f) else 1.333f
                bmp?.recycle()
                if (replacingMediaInEditor && activeProject != null) {
                    activeProject!!.copy(photoUriString = uri.toString(), isVideo = false, durationMs = 0L, aspectRatio = ratio, updatedAtMillis = System.currentTimeMillis())
                } else {
                    SavedProject("img_${UUID.randomUUID()}", displayName, uri.toString(), isVideo = false, durationMs = 0L, aspectRatio = ratio, grade = starterGrade ?: ColorGradeParams())
                }
            }
        }
        replacingMediaInEditor = false
        withContext(Dispatchers.IO) { repo.saveProject(newProj) }
        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
        openProjectInEditor(newProj)
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        scope.launch { createOrUpdateMediaProject(uri, forceIsVideo = false) }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        scope.launch { createOrUpdateMediaProject(uri, forceIsVideo = true) }
    }

    val previewImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            persistReadPerm(uri)
            ThumbnailCache.invalidatePrefix("lib_")
            val nextPrefs = appPrefs.copy(previewImageUriString = uri.toString())
            appPrefs = nextPrefs
            repo.saveAppPrefs(nextPrefs)
        }
    }

    val lutOrMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        val name = queryDisplayName(context, uri) ?: "Imported_File"
        val lower = name.lowercase(Locale.US)
        scope.launch {
            val isLutText = lower.endsWith(".cube") || lower.endsWith(".3dl") || lower.endsWith(".look")
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase(Locale.US)
            val isVideo = if (isLutText) false else withContext(Dispatchers.IO) { MediaExporter.detectIsVideoMedia(context, uri, name) }
            val isImage = !isLutText && !isVideo && (mime.startsWith("image/") || lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".webp") || lower.endsWith(".heic"))

            if (isVideo || isImage) {
                createOrUpdateMediaProject(uri, forceIsVideo = isVideo)
            } else {
                // Treat as 3D LUT file (.cube, .3dl, .look, or Hald PNG)
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        if (lower.endsWith(".png")) {
                            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                                ?: error("Cannot decode PNG")
                            val pixels = IntArray(bmp.width * bmp.height)
                            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                            LutParser.parseHaldPng(pixels, bmp.width, bmp.height, name.substringBeforeLast('.'))
                        } else {
                            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                                ?: error("Cannot read LUT file")
                            LutParser.parseByExtension(name, text)
                        }
                    }
                }
                imported.onSuccess { lut ->
                    withContext(Dispatchers.IO) { repo.saveCustomLut(lut) }
                    availableLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
                    librarySelectedLutId = lut.id
                    if (isEditorOpen) onGradeEdit(grade.copy(lutId = lut.id, lutName = lut.title, lutIntensity = 1f))
                    statusMessage = "LUT imported: ${lut.title} (${lut.size}³)"
                }.onFailure { err ->
                    statusMessage = "Unsupported file: ${err.message ?: "invalid LUT/media"}"
                }
            }
        }
    }

    val folderTreePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri ->
        if (treeUri != null) {
            persistReadPerm(treeUri)
            scope.launch {
                linkedFolders = withContext(Dispatchers.IO) { repo.addLinkedFolder(treeUri) }
                availableLuts = withContext(Dispatchers.IO) { (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id } }
            }
        }
    }

    val cubeSaver = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
        val lutToWrite = pendingBakedCube ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(LutParser.exportCube(lutToWrite))
                        } ?: error("Output stream unavailable")
                    }
                }
                statusMessage = res.fold(
                    onSuccess = {
                        CameraSoundEngine.playShutterSnap()
                        "Exported ${lutToWrite.size}³ .cube + added to My LUTs"
                    },
                    onFailure = { "Cube save failed: ${it.message}" }
                )
            }
        }
    }

    val effectiveGlass = glassConfig.effectiveForEnvironment(reduceMotion, powerSave)
    val rootBackdrop = rememberLayerBackdrop()
    val tabs = remember {
        listOf(
            LiquidTabItem("projects", "Projects", R.drawable.ic_home),
            LiquidTabItem("luts", "LUTs", R.drawable.ic_cube)
        )
    }

    SeeLutTheme(colorAccurateMode = colorAccurateMode) {
        if (isEditorOpen && activeProject != null) {
            EditorScreen(
                isVideo = isActiveVideo,
                stageController = stageController,
                mediaAspect = mediaAspect,
                sourceThumb = sourceThumb,
                scopes = scopes,
                scopeMode = appPrefs.scopeMode,
                onCycleScopeMode = {
                    val modes = ScopeMode.entries
                    val nextMode = modes[(appPrefs.scopeMode.ordinal + 1) % modes.size]
                    val nextPrefs = appPrefs.copy(scopeMode = nextMode)
                    appPrefs = nextPrefs
                    repo.saveAppPrefs(nextPrefs)
                },
                grade = grade,
                onGradeChange = ::onGradeEdit,
                canUndo = undoStack.isNotEmpty() || undoAnchorGrade != null,
                canRedo = redoStack.isNotEmpty(),
                onUndo = {
                    val pendingAnchor = undoAnchorGrade
                    if (pendingAnchor != null) {
                        redoStack = redoStack + grade
                        grade = pendingAnchor
                        undoAnchorGrade = null
                    } else if (undoStack.isNotEmpty()) {
                        val prev = undoStack.last()
                        redoStack = redoStack + grade
                        undoStack = undoStack.dropLast(1)
                        grade = prev
                    }
                },
                onRedo = {
                    if (redoStack.isNotEmpty()) {
                        val nxt = redoStack.last()
                        undoStack = undoStack + grade
                        redoStack = redoStack.dropLast(1)
                        grade = nxt
                    }
                },
                onResetAll = { onGradeEdit(ColorGradeParams()) },
                luts = availableLuts,
                renderer = renderer,
                renderJobs = renderJobs,
                onOpenRenderQueue = { showRenderQueueModal = true },
                onEnqueueBackgroundVideo = {
                    val uri = activeUri
                    if (uri == null) {
                        statusMessage = "Media file unavailable"
                    } else {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        RenderQueueManager.enqueueVideoRender(
                            context = context,
                            projectName = activeProject?.name ?: "SeeLUT Video",
                            mediaUri = uri,
                            grade = grade
                        )
                        showRenderQueueModal = true
                        statusMessage = "Background render started — safe to clear Recent Apps"
                    }
                },
                onEnqueueBackgroundImage = { fmt ->
                    val uri = activeUri
                    if (uri == null) {
                        statusMessage = "Media file unavailable"
                    } else {
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                        ) {
                            notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        }
                        RenderQueueManager.enqueueImageRender(
                            context = context,
                            projectName = activeProject?.name ?: "SeeLUT Photo",
                            mediaUri = uri,
                            format = fmt,
                            grade = grade
                        )
                        showRenderQueueModal = true
                        statusMessage = "Background image render queued"
                    }
                },
                onOpenAiMatch = { showAiMatchDialog = true },
                onOpenMcpHub = { showMcpHubDialog = true },
                presets = presets,
                keepColorSpaceOnPresets = appPrefs.keepColorSpaceOnPresets,
                onToggleKeepColorSpaceOnPresets = {
                    val nextPrefs = appPrefs.copy(keepColorSpaceOnPresets = !appPrefs.keepColorSpaceOnPresets)
                    appPrefs = nextPrefs
                    repo.saveAppPrefs(nextPrefs)
                },
                onSavePreset = { name ->
                    scope.launch {
                        withContext(Dispatchers.IO) { repo.saveCustomPreset(name, grade) }
                        presets = withContext(Dispatchers.IO) { repo.loadPresets() }
                        statusMessage = "Preset saved: $name"
                    }
                },
                onApplyPreset = { preset ->
                    val next = if (appPrefs.keepColorSpaceOnPresets) {
                        preset.grade.copy(cst = grade.cst)
                    } else preset.grade
                    onGradeEdit(next)
                    statusMessage = "Applied ${preset.name}"
                },
                onDeletePreset = { preset ->
                    scope.launch {
                        withContext(Dispatchers.IO) { repo.deletePreset(preset.id) }
                        presets = withContext(Dispatchers.IO) { repo.loadPresets() }
                    }
                },
                onImportLut = { lutOrMediaPicker.launch(arrayOf("*/*")) },
                onExportCube = { cubeSize ->
                    scope.launch {
                        statusMessage = "Baking ${cubeSize}³ 3D LUT..."
                        val baked = withContext(Dispatchers.Default) {
                            val title = "${activeProject?.name ?: "SeeLUT"}_${cubeSize}"
                            NativeColorBridge.bakeToLut3D(grade, selectedLut1, cubeSize, title, selectedLut2, lutsMap)
                        }
                        withContext(Dispatchers.IO) { repo.saveCustomLut(baked) }
                        availableLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
                        pendingBakedCube = baked
                        cubeSaver.launch("${baked.title.replace(" ", "_")}.cube")
                    }
                },
                onExportImage = { fmt ->
                    scope.launch {
                        statusMessage = "Rendering full resolution..."
                        val res = withContext(Dispatchers.Default) {
                            val full = MediaExporter.loadUserBitmap(context, activeUri, maxDim = 0)
                                ?: return@withContext Result.failure(IllegalStateException("Source image unavailable"))
                            val graded = renderer.renderSync(full, grade, selectedLut1, -1f, false, selectedLut2, lutsMap = lutsMap)
                            MediaExporter.saveImageToGallery(context, graded, fmt, "SeeLUT")
                        }
                        statusMessage = res.fold(
                            onSuccess = {
                                CameraSoundEngine.playShutterSnap()
                                "Saved to Pictures: $it"
                            },
                            onFailure = { "Export error: ${it.message}" }
                        )
                    }
                },
                onExportVideo = {
                    if (exportProgress != null) return@EditorScreen
                    stageController.pause()
                    isVideoPlaying = false
                    scope.launch {
                        exportProgress = 0f
                        val res = withContext(Dispatchers.Default) {
                            VideoEngine.exportGradedMp4(
                                context = context,
                                uri = activeUri,
                                renderer = renderer,
                                params = grade,
                                lut = selectedLut1,
                                lut2 = selectedLut2,
                                lutsMap = lutsMap,
                                onProgress = { p -> exportProgress = p }
                            )
                        }
                        exportProgress = null
                        statusMessage = res.fold(
                            onSuccess = {
                                CameraSoundEngine.playShutterSnap()
                                "Video saved: $it"
                            },
                            onFailure = { "Export failed: ${it.message}" }
                        )
                    }
                },
                onExportVideoStill = {
                    scope.launch {
                        val posMs = stageController.currentPositionMs()
                        statusMessage = "Capturing full-res frame..."
                        val res = withContext(Dispatchers.Default) {
                            val rawFrame = VideoEngine.extractFrame(context, activeUri, posMs, exact = true, maxDim = 0)
                                ?: return@withContext Result.failure(IllegalStateException("Unable to extract video frame"))
                            val graded = renderer.renderSync(rawFrame, grade, selectedLut1, -1f, false, selectedLut2, timeSec = posMs / 1000f, lutsMap = lutsMap)
                            MediaExporter.saveImageToGallery(context, graded, ExportImageFormat.PNG, "SeeLUT")
                        }
                        statusMessage = res.fold(
                            onSuccess = {
                                CameraSoundEngine.playShutterSnap()
                                "Saved frame still: $it"
                            },
                            onFailure = { "Still save error: ${it.message}" }
                        )
                    }
                },
                exportProgress = exportProgress,
                splitEnabled = splitEnabled,
                splitAxis = appPrefs.splitAxis,
                splitPosition = splitPosition,
                onToggleSplit = { splitEnabled = !splitEnabled },
                onSplitAxisChange = { axis ->
                    val nextPrefs = appPrefs.copy(splitAxis = axis)
                    appPrefs = nextPrefs
                    repo.saveAppPrefs(nextPrefs)
                    if (!splitEnabled) splitEnabled = true
                },
                onSplitPositionChange = { splitPosition = it },
                videoDurationMs = videoMeta.durationMs,
                videoPositionMs = videoPositionMs,
                isPlaying = isVideoPlaying,
                isMuted = isVideoMuted,
                onTogglePlay = { stageController.togglePlay() },
                onSeekMs = { ms ->
                    val clamped = ms.coerceIn(0L, videoMeta.durationMs)
                    videoPositionMs = clamped
                    stageController.seekTo(clamped)
                },
                onToggleMute = {
                    isVideoMuted = !isVideoMuted
                    stageController.setMuted(isVideoMuted)
                },
                onBack = ::closeEditorAndSave,
                onChangeMedia = {
                    replacingMediaInEditor = true
                    lutOrMediaPicker.launch(arrayOf("*/*"))
                },
                onOpenSettings = { showSettingsModal = true },
                showMaskOverlayTint = showMaskOverlayTint,
                onToggleMaskOverlayTint = { showMaskOverlayTint = !showMaskOverlayTint },
                statusMessage = statusMessage,
                showTour = showInteractiveTour,
                onDismissTour = { showInteractiveTour = false },
                glassConfig = effectiveGlass,
                colorAccurateMode = colorAccurateMode,
                reduceMotion = reduceMotion
            )
        } else {
            Box(modifier = Modifier.fillMaxSize()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .layerBackdrop(rootBackdrop)
                ) {
                    AnimatedContent(
                        targetState = rootTab,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "rootTabs"
                    ) { tab ->
                        when (tab) {
                            0 -> ProjectsScreen(
                                projects = projects,
                                sortOrder = sortOrder,
                                onSortOrderChange = { sortOrder = it },
                                batchEditMode = batchEditMode,
                                selectedBatchIds = selectedBatchIds,
                                onToggleBatchMode = { enabled ->
                                    batchEditMode = enabled
                                    if (!enabled) selectedBatchIds = emptySet()
                                },
                                onToggleSelectProject = { id ->
                                    selectedBatchIds = if (id in selectedBatchIds) selectedBatchIds - id else selectedBatchIds + id
                                },
                                copiedGrade = copiedGrade,
                                onBatchPasteGrade = {
                                    val g = copiedGrade ?: return@ProjectsScreen
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            projects.filter { it.id in selectedBatchIds }.forEach {
                                                repo.saveProject(it.copy(grade = g, updatedAtMillis = System.currentTimeMillis()))
                                                ThumbnailCache.invalidatePrefix("proj_${it.id}_")
                                            }
                                        }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                        batchEditMode = false
                                        selectedBatchIds = emptySet()
                                    }
                                },
                                onBatchDelete = {
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            selectedBatchIds.forEach { repo.deleteProject(it) }
                                        }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                        selectedBatchIds = emptySet()
                                        batchEditMode = false
                                    }
                                },
                                availableLuts = availableLuts,
                                onOpenProject = ::openProjectInEditor,
                                onDuplicateProject = { proj ->
                                    scope.launch {
                                        val dup = proj.copy(
                                            id = "dup_${UUID.randomUUID()}",
                                            name = "${proj.name} Copy",
                                            createdAtMillis = System.currentTimeMillis(),
                                            updatedAtMillis = System.currentTimeMillis()
                                        )
                                        withContext(Dispatchers.IO) { repo.saveProject(dup) }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                    }
                                },
                                onCopyProjectGrade = { proj -> copiedGrade = proj.grade },
                                onPasteProjectGrade = { proj ->
                                    val g = copiedGrade ?: return@ProjectsScreen
                                    scope.launch {
                                        withContext(Dispatchers.IO) {
                                            repo.saveProject(proj.copy(grade = g, updatedAtMillis = System.currentTimeMillis()))
                                            ThumbnailCache.invalidatePrefix("proj_${proj.id}_")
                                        }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                    }
                                },
                                onRenameProject = { proj, newName ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { repo.saveProject(proj.copy(name = newName)) }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                    }
                                },
                                onDeleteProject = { proj ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { repo.deleteProject(proj.id) }
                                        projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                                    }
                                },
                                onPickImage = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                onPickVideo = { videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)) },
                                onPickFiles = { lutOrMediaPicker.launch(arrayOf("*/*")) },
                                onOpenSettings = { showSettingsModal = true },
                                renderJobs = renderJobs,
                                onOpenRenderQueue = { showRenderQueueModal = true },
                                glassConfig = effectiveGlass,
                                colorAccurateMode = colorAccurateMode,
                                reduceMotion = reduceMotion
                            )

                            else -> LutsLibraryScreen(
                                luts = availableLuts,
                                selectedLutId = librarySelectedLutId,
                                previewImageUriString = appPrefs.previewImageUriString,
                                linkedFolders = linkedFolders,
                                onSelectPreviewLut = { lut -> librarySelectedLutId = lut.id },
                                onApplyLutToProject = { lut ->
                                    val existing = activeProject ?: projects.firstOrNull()
                                    if (existing != null) {
                                        val applied = existing.copy(
                                            grade = existing.grade.copy(lutId = lut.id, lutName = lut.title, lutIntensity = 1f)
                                        )
                                        openProjectInEditor(applied)
                                    } else {
                                        pendingLutForNextImport = lut
                                        Toast.makeText(context, "Select a photo or video to apply ${lut.title}", Toast.LENGTH_SHORT).show()
                                        lutOrMediaPicker.launch(arrayOf("*/*"))
                                    }
                                },
                                onImportLutFile = { lutOrMediaPicker.launch(arrayOf("*/*")) },
                                onDeleteCustomLut = { lut ->
                                    scope.launch {
                                        withContext(Dispatchers.IO) { repo.deleteCustomLut(lut.id) }
                                        availableLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
                                    }
                                },
                                onLinkFolder = { folderTreePicker.launch(null) },
                                onRemoveFolder = { folder ->
                                    scope.launch {
                                        linkedFolders = withContext(Dispatchers.IO) { repo.removeLinkedFolder(folder.uriString) }
                                        availableLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
                                    }
                                },
                                onPickPreviewImage = { previewImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                                onOpenSettings = { showSettingsModal = true },
                                glassConfig = effectiveGlass,
                                colorAccurateMode = colorAccurateMode,
                                reduceMotion = reduceMotion
                            )
                        }
                    }
                }

                LiquidGlassTabBar(
                    tabs = tabs,
                    selectedIndex = rootTab,
                    onSelect = { rootTab = it },
                    backdrop = rootBackdrop,
                    config = effectiveGlass,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(horizontal = 46.dp, vertical = 14.dp)
                        .fillMaxWidth()
                )
            }
        }

        if (showSettingsModal) {
            SettingsModalDialog(
                previewImageUriString = appPrefs.previewImageUriString,
                onPickPreviewImage = { previewImagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                onResetPreviewImage = {
                    ThumbnailCache.invalidatePrefix("lib_")
                    val nextPrefs = appPrefs.copy(previewImageUriString = null)
                    appPrefs = nextPrefs
                    repo.saveAppPrefs(nextPrefs)
                },
                glassConfig = glassConfig,
                onGlassConfigChange = { next ->
                    glassConfig = next
                    repo.saveGlassConfig(next)
                },
                colorAccurateMode = colorAccurateMode,
                onToggleColorAccurate = { colorAccurateMode = !colorAccurateMode },
                sfxEnabled = appPrefs.sfxEnabled,
                onToggleSfx = {
                    val next = appPrefs.copy(sfxEnabled = !appPrefs.sfxEnabled)
                    appPrefs = next
                    CameraSoundEngine.enabled = next.sfxEnabled
                    repo.saveAppPrefs(next)
                },
                reduceMotion = reduceMotion,
                onDeleteAllProjects = {
                    scope.launch {
                        withContext(Dispatchers.IO) { repo.deleteAllProjects() }
                        projects = emptyList()
                    }
                },
                onStartInteractiveTour = {
                    showInteractiveTour = true
                    val latest = activeProject ?: projects.firstOrNull()
                    if (latest != null) {
                        openProjectInEditor(latest)
                    } else {
                        Toast.makeText(context, "Import a video or photo to start the editor tour", Toast.LENGTH_SHORT).show()
                    }
                },
                onOpenMcpHub = { showMcpHubDialog = true },
                onDismiss = { showSettingsModal = false }
            )
        }

        if (showRenderQueueModal) {
            RenderQueueModalSheet(
                jobs = renderJobs,
                glassConfig = effectiveGlass,
                colorAccurateMode = colorAccurateMode,
                onDismiss = { showRenderQueueModal = false }
            )
        }

        if (showAiMatchDialog && activeProject != null) {
            AiReferenceMatchDialog(
                targetProject = activeProject,
                targetSourceThumb = sourceThumb,
                candidateProjects = projects,
                availableLuts = availableLuts,
                renderer = renderer,
                glassConfig = effectiveGlass,
                colorAccurateMode = colorAccurateMode,
                onApplyMatchedGrade = { matchedGrade, summaryTitle ->
                    val preserved = matchedGrade.copy(crop = grade.crop)
                    onGradeEdit(preserved)
                    statusMessage = summaryTitle
                },
                onDismiss = { showAiMatchDialog = false }
            )
        }

        if (showMcpHubDialog) {
            McpServerHubDialog(
                glassConfig = effectiveGlass,
                colorAccurateMode = colorAccurateMode,
                onRequestNotificationPerm = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                    ) {
                        notificationPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
                onDismiss = { showMcpHubDialog = false }
            )
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()
}
