package com.seelut.app

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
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
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.seelut.app.color.*
import com.seelut.app.project.*
import com.seelut.app.ui.glass.LiquidGlassTabBar
import com.seelut.app.ui.glass.LiquidTabItem
import com.seelut.app.ui.screens.EditorScreen
import com.seelut.app.ui.screens.LutsLibraryScreen
import com.seelut.app.ui.screens.ProjectsScreen
import com.seelut.app.ui.screens.SettingsModalDialog
import com.seelut.app.ui.theme.SeeLutTheme
import com.seelut.app.video.VideoEngine
import com.seelut.app.video.VideoMetadata
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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

    DisposableEffect(renderer) {
        onDispose { renderer.release() }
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
    var colorAccurateMode by remember { mutableStateOf(false) }
    var showSettingsModal by remember { mutableStateOf(false) }
    var showInteractiveTour by remember { mutableStateOf(false) }

    // Library state
    var projects by remember {
        mutableStateOf(
            repo.loadProjects().ifEmpty {
                listOf(
                    SavedProject(
                        id = "starter_photo",
                        name = "Starter Scene",
                        photoUriString = null,
                        isVideo = false,
                        aspectRatio = 1.333f,
                        grade = ColorGradeParams()
                    ),
                    SavedProject(
                        id = "starter_video",
                        name = "Starter Clip",
                        photoUriString = null,
                        isVideo = true,
                        durationMs = 2000L,
                        aspectRatio = 1.333f,
                        grade = ColorGradeParams()
                    )
                ).also { seeds -> seeds.forEach { repo.saveProject(it) } }
            }
        )
    }
    var sortOrder by remember { mutableStateOf(ProjectSortOrder.RECENTLY_EDITED) }
    var batchEditMode by remember { mutableStateOf(false) }
    var selectedBatchIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var copiedGrade by remember { mutableStateOf<ColorGradeParams?>(null) }

    var availableLuts by remember { mutableStateOf((BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }) }
    var linkedFolders by remember { mutableStateOf(repo.loadLinkedFolders()) }
    var presets by remember { mutableStateOf(repo.loadPresets()) }
    var librarySelectedLutId by remember { mutableStateOf<String?>("deep_cine") }

    // Active Editor Session State
    var isEditorOpen by remember { mutableStateOf(false) }
    var activeProject by remember { mutableStateOf<SavedProject?>(null) }
    var grade by remember { mutableStateOf(ColorGradeParams()) }
    var undoStack by remember { mutableStateOf<List<ColorGradeParams>>(emptyList()) }
    var redoStack by remember { mutableStateOf<List<ColorGradeParams>>(emptyList()) }

    var sourceMediaBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var sourceThumb by remember { mutableStateOf<Bitmap?>(null) }
    var scopes by remember { mutableStateOf(ScopesData()) }
    var splitEnabled by remember { mutableStateOf(false) }
    var splitPosition by remember { mutableFloatStateOf(0.5f) }
    var showMaskOverlayTint by remember { mutableStateOf(true) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pendingBakedCube by remember { mutableStateOf<Lut3D?>(null) }

    // Video Editor state
    var videoMeta by remember { mutableStateOf(VideoMetadata(2000L, 640, 480, 0, 30)) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var isVideoPlaying by remember { mutableStateOf(false) }
    var isVideoMuted by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableStateOf<Float?>(null) }

    fun pushGradeEdit(next: ColorGradeParams) {
        if (next == grade) return
        undoStack = (undoStack + grade).takeLast(40)
        redoStack = emptyList()
        grade = next
    }

    fun persistCurrentProject() {
        val proj = activeProject ?: return
        val updatedProj = proj.copy(grade = grade, updatedAtMillis = System.currentTimeMillis())
        activeProject = updatedProj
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
        videoPositionMs = 0L
        isVideoPlaying = false
        splitEnabled = false
        isEditorOpen = true
    }

    fun closeEditorAndSave() {
        isVideoPlaying = false
        persistCurrentProject()
        isEditorOpen = false
    }

    BackHandler(enabled = isEditorOpen) {
        closeEditorAndSave()
    }

    val selectedLut1 = remember(grade.lutId, availableLuts) {
        availableLuts.firstOrNull { it.id == grade.lutId }
    }
    val selectedLut2 = remember(grade.lut2Id, grade.lutStackEnabled, availableLuts) {
        if (grade.lutStackEnabled) availableLuts.firstOrNull { it.id == grade.lut2Id } else null
    }

    // Auto-clear transient status banner
    LaunchedEffect(statusMessage) {
        if (statusMessage != null) {
            delay(2800L)
            statusMessage = null
        }
    }

    // Load metadata / photo source when active project changes
    val activeUri = remember(activeProject?.photoUriString) {
        activeProject?.photoUriString?.let { Uri.parse(it) }
    }
    val isActiveVideo = activeProject?.isVideo == true

    LaunchedEffect(isEditorOpen, activeProject?.id, activeUri, isActiveVideo) {
        if (!isEditorOpen) return@LaunchedEffect
        if (isActiveVideo) {
            val meta = withContext(Dispatchers.IO) { VideoEngine.readMetadata(context, activeUri) }
            videoMeta = meta
            val firstFrame = withContext(Dispatchers.IO) {
                VideoEngine.extractFrame(context, activeUri, 0L, exact = true, maxDim = 960)
                    ?: MediaExporter.loadOrientedBitmap(context, null, R.drawable.sample_scene, maxDim = 960)
            }
            sourceMediaBitmap = firstFrame
            sourceThumb = Bitmap.createScaledBitmap(firstFrame, 200, (200f * firstFrame.height / firstFrame.width.coerceAtLeast(1)).toInt().coerceAtLeast(100), true)
        } else {
            val photo = withContext(Dispatchers.IO) {
                MediaExporter.loadOrientedBitmap(context, activeUri, R.drawable.sample_scene, maxDim = 1280)
            }
            sourceMediaBitmap = photo
            sourceThumb = Bitmap.createScaledBitmap(photo, 200, (200f * photo.height / photo.width.coerceAtLeast(1)).toInt().coerceAtLeast(100), true)
        }
    }

    // Synchronized Audio player while Video plays in Editor
    val mediaPlayer = remember { MediaPlayer() }
    DisposableEffect(Unit) {
        onDispose { runCatching { mediaPlayer.release() } }
    }
    LaunchedEffect(isEditorOpen, isActiveVideo, activeUri) {
        runCatching { mediaPlayer.reset() }
        if (isEditorOpen && isActiveVideo) {
            runCatching {
                if (activeUri == null) {
                    context.resources.openRawResourceFd(R.raw.sample_clip).use { afd ->
                        mediaPlayer.setDataSource(afd.fileDescriptor, afd.startOffset, afd.length)
                    }
                } else {
                    mediaPlayer.setDataSource(context, activeUri)
                }
                mediaPlayer.isLooping = true
                mediaPlayer.prepare()
            }
        }
    }
    LaunchedEffect(isVideoMuted, isEditorOpen, isActiveVideo) {
        val vol = if (isVideoMuted) 0f else 1f
        runCatching { mediaPlayer.setVolume(vol, vol) }
    }
    LaunchedEffect(isEditorOpen, isActiveVideo, isVideoPlaying) {
        if (isEditorOpen && isActiveVideo && isVideoPlaying) {
            runCatching {
                mediaPlayer.seekTo(videoPositionMs.toInt())
                mediaPlayer.start()
            }
        } else {
            runCatching { if (mediaPlayer.isPlaying) mediaPlayer.pause() }
        }
    }

    // Sequential Video playback frame extraction (respecting Super 8 18fps vs 24fps cadence!)
    LaunchedEffect(isEditorOpen, isActiveVideo, isVideoPlaying, activeUri, videoMeta.durationMs, grade.super8.cadenceFps, grade.super8.amount) {
        if (!isEditorOpen || !isActiveVideo) {
            isVideoPlaying = false
            return@LaunchedEffect
        }
        if (isVideoPlaying) {
            val cadenceMs = if (grade.super8.amount > 0f && grade.super8.cadenceFps == 18) 56L else 42L
            while (isVideoPlaying) {
                val frame = withContext(Dispatchers.IO) {
                    VideoEngine.extractFrame(context, activeUri, videoPositionMs, exact = false, maxDim = 720)
                }
                if (frame != null) sourceMediaBitmap = frame
                delay(cadenceMs)
                val next = videoPositionMs + cadenceMs
                videoPositionMs = if (next >= videoMeta.durationMs) 0L else next
            }
        } else {
            val exactFrame = withContext(Dispatchers.IO) {
                VideoEngine.extractFrame(context, activeUri, videoPositionMs, exact = true, maxDim = 960)
            }
            if (exactFrame != null) sourceMediaBitmap = exactFrame
        }
    }

    // Unified GPU Shader Render + Live Scope Calculator
    LaunchedEffect(
        isEditorOpen, sourceMediaBitmap, grade, selectedLut1, selectedLut2,
        splitEnabled, appPrefs.splitAxis, splitPosition, showMaskOverlayTint, videoPositionMs, appPrefs.scopeMode
    ) {
        if (!isEditorOpen) return@LaunchedEffect
        val src = sourceMediaBitmap ?: return@LaunchedEffect
        val split = if (splitEnabled) splitPosition else -1f
        val showOverlay = showMaskOverlayTint && grade.effectiveMaskLayers().isNotEmpty() && !splitEnabled
        val (outBmp, nextScopes) = withContext(Dispatchers.Default) {
            val rendered = renderer.renderSync(
                source = src,
                params = grade,
                lut = selectedLut1,
                splitBeforeX = split,
                includeMaskOverlay = showOverlay,
                lut2 = selectedLut2,
                splitAxis = appPrefs.splitAxis,
                timeSec = videoPositionMs / 1000f
            )
            val computed = if (appPrefs.scopeMode != ScopeMode.HIDDEN) ScopesComputer.compute(rendered) else ScopesData()
            rendered to computed
        }
        renderedPreviewBitmap = outBmp
        scopes = nextScopes
    }

    // Media & LUT & Document Tree Pickers
    fun persistReadPerm(uri: Uri) {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
    }

    var replacingMediaInEditor by remember { mutableStateOf(false) }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { MediaExporter.loadOrientedBitmap(context, uri, R.drawable.sample_scene, maxDim = 400) }
            val ratio = (bmp.width.toFloat() / bmp.height.coerceAtLeast(1)).coerceIn(0.6f, 1.85f)
            val newProj = if (replacingMediaInEditor && activeProject != null) {
                replacingMediaInEditor = false
                activeProject!!.copy(photoUriString = uri.toString(), isVideo = false, aspectRatio = ratio, updatedAtMillis = System.currentTimeMillis())
            } else {
                SavedProject(
                    id = "img_${UUID.randomUUID()}",
                    name = queryDisplayName(context, uri) ?: "Photo",
                    photoUriString = uri.toString(),
                    isVideo = false,
                    aspectRatio = ratio,
                    grade = ColorGradeParams()
                )
            }
            withContext(Dispatchers.IO) { repo.saveProject(newProj) }
            projects = withContext(Dispatchers.IO) { repo.loadProjects() }
            openProjectInEditor(newProj)
        }
    }

    val videoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        scope.launch {
            val meta = withContext(Dispatchers.IO) { VideoEngine.readMetadata(context, uri) }
            val uprightW = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.height else meta.width
            val uprightH = if (meta.rotationDeg == 90 || meta.rotationDeg == 270) meta.width else meta.height
            val ratio = (uprightW.toFloat() / uprightH.coerceAtLeast(1)).coerceIn(0.6f, 1.85f)
            val newProj = if (replacingMediaInEditor && activeProject != null) {
                replacingMediaInEditor = false
                activeProject!!.copy(photoUriString = uri.toString(), isVideo = true, durationMs = meta.durationMs, aspectRatio = ratio, updatedAtMillis = System.currentTimeMillis())
            } else {
                SavedProject(
                    id = "vid_${UUID.randomUUID()}",
                    name = queryDisplayName(context, uri) ?: "Video",
                    photoUriString = uri.toString(),
                    isVideo = true,
                    durationMs = meta.durationMs,
                    aspectRatio = ratio,
                    grade = ColorGradeParams()
                )
            }
            withContext(Dispatchers.IO) { repo.saveProject(newProj) }
            projects = withContext(Dispatchers.IO) { repo.loadProjects() }
            openProjectInEditor(newProj)
        }
    }

    val previewImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) {
            persistReadPerm(uri)
            val nextPrefs = appPrefs.copy(previewImageUriString = uri.toString())
            appPrefs = nextPrefs
            repo.saveAppPrefs(nextPrefs)
        }
    }

    val lutOrMediaPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        persistReadPerm(uri)
        val mime = context.contentResolver.getType(uri).orEmpty()
        val name = queryDisplayName(context, uri) ?: "Imported_LUT.cube"
        scope.launch {
            if (mime.startsWith("image/") && !name.lowercase().endsWith(".png")) {
                val newProj = SavedProject("img_${UUID.randomUUID()}", name, uri.toString(), isVideo = false)
                withContext(Dispatchers.IO) { repo.saveProject(newProj) }
                projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                openProjectInEditor(newProj)
            } else if (mime.startsWith("video/")) {
                val meta = withContext(Dispatchers.IO) { VideoEngine.readMetadata(context, uri) }
                val newProj = SavedProject("vid_${UUID.randomUUID()}", name, uri.toString(), isVideo = true, durationMs = meta.durationMs)
                withContext(Dispatchers.IO) { repo.saveProject(newProj) }
                projects = withContext(Dispatchers.IO) { repo.loadProjects() }
                openProjectInEditor(newProj)
            } else {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        if (name.lowercase().endsWith(".png")) {
                            val bmp = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                                ?: error("Cannot decode Hald PNG")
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
                    if (isEditorOpen) pushGradeEdit(grade.copy(lutId = lut.id, lutName = lut.title, lutIntensity = 1f))
                    statusMessage = "LUT imported: ${lut.title} (${lut.size}³)"
                }.onFailure { err ->
                    statusMessage = "Import failed: ${err.message ?: "unknown format"}"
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
                    onSuccess = { "Exported ${lutToWrite.size}³ .cube + added to My LUTs" },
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
                previewBitmap = renderedPreviewBitmap ?: sourceMediaBitmap,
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
                onGradeChange = ::pushGradeEdit,
                canUndo = undoStack.isNotEmpty(),
                canRedo = redoStack.isNotEmpty(),
                onUndo = {
                    if (undoStack.isNotEmpty()) {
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
                onResetAll = { pushGradeEdit(ColorGradeParams()) },
                luts = availableLuts,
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
                    pushGradeEdit(next)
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
                            NativeColorBridge.bakeToLut3D(grade, selectedLut1, cubeSize, title, selectedLut2)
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
                            val full = MediaExporter.loadOrientedBitmap(context, activeUri, R.drawable.sample_scene, maxDim = 0)
                            val graded = renderer.renderSync(full, grade, selectedLut1, -1f, false, selectedLut2)
                            MediaExporter.saveImageToGallery(context, graded, fmt, "SeeLUT")
                        }
                        statusMessage = res.fold(
                            onSuccess = { "Saved to Pictures: $it" },
                            onFailure = { "Export error: ${it.message}" }
                        )
                    }
                },
                onExportVideo = {
                    if (exportProgress != null) return@EditorScreen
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
                                onProgress = { p -> exportProgress = p }
                            )
                        }
                        exportProgress = null
                        statusMessage = res.fold(
                            onSuccess = { "Video saved: $it" },
                            onFailure = { "Export failed: ${it.message}" }
                        )
                    }
                },
                onExportVideoStill = {
                    scope.launch {
                        val srcFrame = sourceMediaBitmap ?: return@launch
                        val res = withContext(Dispatchers.Default) {
                            val graded = renderer.renderSync(srcFrame, grade, selectedLut1, -1f, false, selectedLut2, timeSec = videoPositionMs / 1000f)
                            MediaExporter.saveImageToGallery(context, graded, ExportImageFormat.PNG, "SeeLUT")
                        }
                        statusMessage = res.fold(
                            onSuccess = { "Saved frame still: $it" },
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
                onTogglePlay = { isVideoPlaying = !isVideoPlaying },
                onSeekMs = { ms ->
                    isVideoPlaying = false
                    videoPositionMs = ms.coerceIn(0L, videoMeta.durationMs)
                },
                onToggleMute = { isVideoMuted = !isVideoMuted },
                onBack = ::closeEditorAndSave,
                onChangeMedia = {
                    replacingMediaInEditor = true
                    if (isActiveVideo) videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                    else imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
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
                // Content box wrapped in rootBackdrop; bottom floating morph pill sits outside as sibling!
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
                                onOpenSamplePhoto = {
                                    val newProj = SavedProject("smp_img_${System.currentTimeMillis()}", "Sample Scene", null, isVideo = false)
                                    openProjectInEditor(newProj)
                                },
                                onOpenSampleVideo = {
                                    val newProj = SavedProject("smp_vid_${System.currentTimeMillis()}", "Sample Clip", null, isVideo = true, durationMs = 2000L)
                                    openProjectInEditor(newProj)
                                },
                                onOpenSettings = { showSettingsModal = true },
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
                                    val target = activeProject ?: projects.firstOrNull() ?: SavedProject(
                                        id = "lut_edit_${System.currentTimeMillis()}",
                                        name = lut.title,
                                        photoUriString = appPrefs.previewImageUriString,
                                        isVideo = false
                                    )
                                    val applied = target.copy(
                                        grade = target.grade.copy(lutId = lut.id, lutName = lut.title, lutIntensity = 1f)
                                    )
                                    openProjectInEditor(applied)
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

                // Floating Morphing Clear Liquid Glass 2-Tab Pill ([Projects | LUTs] matching PeekLUT & Video Ref)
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
                reduceMotion = reduceMotion,
                onDeleteAllProjects = {
                    scope.launch {
                        withContext(Dispatchers.IO) { repo.deleteAllProjects() }
                        projects = emptyList()
                    }
                },
                onStartInteractiveTour = {
                    showInteractiveTour = true
                    if (!isEditorOpen) {
                        val starter = projects.firstOrNull() ?: SavedProject("tour_sample", "Sample Scene", null)
                        openProjectInEditor(starter)
                    }
                },
                onDismiss = { showSettingsModal = false }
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
