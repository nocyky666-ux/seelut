package com.seelut.app

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.seelut.app.color.BuiltInLuts
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.GlesColorRenderer
import com.seelut.app.color.Lut3D
import com.seelut.app.color.LutParser
import com.seelut.app.color.MaskShapeType
import com.seelut.app.color.NativeColorBridge
import com.seelut.app.project.HistogramData
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.ProjectRepository
import com.seelut.app.project.SavedProject
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassTabBar
import com.seelut.app.ui.glass.LiquidTabItem
import com.seelut.app.ui.screens.ColorLutScreen
import com.seelut.app.ui.screens.GlassSettingsScreen
import com.seelut.app.ui.screens.HomeScreen
import com.seelut.app.ui.screens.PhotoEditorScreen
import com.seelut.app.ui.screens.VideoEditorScreen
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

    var selectedTab by remember { mutableIntStateOf(0) }
    var glassConfig by remember { mutableStateOf(repo.loadGlassConfig()) }
    var colorAccurateMode by remember { mutableStateOf(false) }

    // Shared photo + color grade state
    var activePhotoUri by remember { mutableStateOf<Uri?>(null) }
    var activeProjectId by remember { mutableStateOf("sample_default") }
    var activeProjectName by remember { mutableStateOf("Sampel Pemandangan") }
    var grade by remember { mutableStateOf(ColorGradeParams()) }
    var availableLuts by remember { mutableStateOf((BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }) }
    var projects by remember { mutableStateOf(repo.loadProjects()) }

    var sourcePreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var renderedPreviewBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var histogram by remember { mutableStateOf<HistogramData?>(null) }
    var showHistogram by remember { mutableStateOf(false) }
    var splitEnabled by remember { mutableStateOf(false) }
    var splitPosition by remember { mutableFloatStateOf(0.5f) }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var pendingBakedCube by remember { mutableStateOf<Lut3D?>(null) }

    // Video Studio state
    var activeVideoUri by remember { mutableStateOf<Uri?>(null) }
    var videoMeta by remember { mutableStateOf(VideoMetadata(2000L, 640, 480, 0, 30)) }
    var videoPositionMs by remember { mutableLongStateOf(0L) }
    var isVideoPlaying by remember { mutableStateOf(false) }
    var videoSourceFrame by remember { mutableStateOf<Bitmap?>(null) }
    var renderedVideoFrame by remember { mutableStateOf<Bitmap?>(null) }
    var videoHistogram by remember { mutableStateOf<HistogramData?>(null) }
    var videoExportProgress by remember { mutableStateOf<Float?>(null) }
    var videoStatusMessage by remember { mutableStateOf<String?>(null) }

    val selectedLut = remember(grade.lutId, availableLuts) {
        availableLuts.firstOrNull { it.id == grade.lutId }
    }

    LaunchedEffect(activePhotoUri) {
        sourcePreviewBitmap = withContext(Dispatchers.IO) {
            MediaExporter.loadOrientedBitmap(context, activePhotoUri, R.drawable.sample_scene, maxDim = 1280)
        }
    }

    LaunchedEffect(sourcePreviewBitmap, grade, selectedLut, splitEnabled, splitPosition, showHistogram) {
        val src = sourcePreviewBitmap ?: return@LaunchedEffect
        val split = if (splitEnabled) splitPosition else -1f
        val showOverlay = grade.mask.type != MaskShapeType.NONE && grade.mask.showOverlay && !splitEnabled
        val (outBmp, hist) = withContext(Dispatchers.Default) {
            val rendered = renderer.renderSync(src, grade, selectedLut, split, showOverlay)
            val computedHist = if (showHistogram) MediaExporter.computeHistogram(rendered) else null
            rendered to computedHist
        }
        renderedPreviewBitmap = outBmp
        histogram = hist
    }

    // Video metadata loading
    LaunchedEffect(activeVideoUri) {
        videoMeta = withContext(Dispatchers.IO) {
            VideoEngine.readMetadata(context, activeVideoUri)
        }
        videoPositionMs = 0L
    }

    // Video playback loop: sequentially decode + advance so frames never cancel each other mid-extract
    LaunchedEffect(selectedTab, isVideoPlaying, activeVideoUri, videoMeta.durationMs) {
        if (selectedTab != 2) {
            if (isVideoPlaying) isVideoPlaying = false
            return@LaunchedEffect
        }
        if (isVideoPlaying) {
            while (isVideoPlaying) {
                val frame = withContext(Dispatchers.IO) {
                    VideoEngine.extractFrame(
                        context = context,
                        uri = activeVideoUri,
                        positionMs = videoPositionMs,
                        exact = false,
                        maxDim = 720
                    )
                }
                if (frame != null) videoSourceFrame = frame
                delay(33L)
                val next = videoPositionMs + 50L
                videoPositionMs = if (next >= videoMeta.durationMs) 0L else next
            }
        }
    }

    // Extract exact frame when paused/scrubbed on Video tab
    LaunchedEffect(selectedTab, activeVideoUri, videoPositionMs, isVideoPlaying) {
        if (selectedTab != 2 || isVideoPlaying) return@LaunchedEffect
        val frame = withContext(Dispatchers.IO) {
            VideoEngine.extractFrame(
                context = context,
                uri = activeVideoUri,
                positionMs = videoPositionMs,
                exact = true,
                maxDim = 960
            )
        }
        if (frame != null) {
            videoSourceFrame = frame
        }
    }

    // Grade extracted video frame with shared shader (Color Wheels + Masking + LUT)
    LaunchedEffect(videoSourceFrame, grade, selectedLut, splitEnabled, splitPosition, showHistogram) {
        val src = videoSourceFrame ?: return@LaunchedEffect
        val split = if (splitEnabled) splitPosition else -1f
        val showOverlay = grade.mask.type != MaskShapeType.NONE && grade.mask.showOverlay && !splitEnabled
        val (outBmp, hist) = withContext(Dispatchers.Default) {
            val rendered = renderer.renderSync(src, grade, selectedLut, split, showOverlay)
            val computedHist = if (showHistogram) MediaExporter.computeHistogram(rendered) else null
            rendered to computedHist
        }
        renderedVideoFrame = outBmp
        videoHistogram = hist
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            activePhotoUri = uri
            activeProjectId = "proj_${UUID.randomUUID()}"
            activeProjectName = queryDisplayName(context, uri) ?: "Foto Galeri"
            grade = ColorGradeParams()
            selectedTab = 1
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            activeVideoUri = uri
            videoPositionMs = 0L
            isVideoPlaying = false
            selectedTab = 2
        }
    }

    val lutImporter = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val imported = withContext(Dispatchers.IO) {
                    runCatching {
                        val name = queryDisplayName(context, uri) ?: "custom.cube"
                        if (name.lowercase().endsWith(".png")) {
                            val bmp = context.contentResolver.openInputStream(uri)?.use {
                                BitmapFactory.decodeStream(it)
                            } ?: error("Gagal membaca Hald PNG")
                            val pixels = IntArray(bmp.width * bmp.height)
                            bmp.getPixels(pixels, 0, bmp.width, 0, 0, bmp.width, bmp.height)
                            LutParser.parseHaldPng(pixels, bmp.width, bmp.height, name.substringBeforeLast('.'))
                        } else {
                            val text = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                                ?: error("Gagal membaca file LUT")
                            LutParser.parseByExtension(name, text)
                        }
                    }
                }
                imported.onSuccess { lut ->
                    withContext(Dispatchers.IO) { repo.saveCustomLut(lut) }
                    availableLuts = (BuiltInLuts.all + repo.loadCustomLuts()).distinctBy { it.id }
                    grade = grade.copy(lutId = lut.id, lutName = lut.title, lutIntensity = 1f)
                    statusMessage = "LUT dimuat: ${lut.title} (${lut.size}³)"
                }.onFailure { err ->
                    statusMessage = "Gagal import LUT: ${err.message ?: "format tidak dikenali"}"
                }
            }
        }
    }

    val cubeSaver = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        val lutToWrite = pendingBakedCube ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                val res = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                            it.write(LutParser.exportCube(lutToWrite))
                        } ?: error("Stream tulis tidak tersedia")
                    }
                }
                statusMessage = res.fold(
                    onSuccess = { "LUT tersimpan (${lutToWrite.size}x${lutToWrite.size}x${lutToWrite.size})" },
                    onFailure = { "Gagal simpan LUT: ${it.message}" }
                )
            }
        }
    }

    val effectiveGlass = glassConfig.effectiveForEnvironment(reduceMotion, powerSave)
    // tabBarBackdrop ONLY wraps the screen Box; LiquidGlassTabBar sits outside as sibling (never nested!)
    val tabBarBackdrop = rememberLayerBackdrop()

    val tabs = remember {
        listOf(
            LiquidTabItem("home", "Home", R.drawable.ic_home),
            LiquidTabItem("photo", "Photo", R.drawable.ic_photo),
            LiquidTabItem("video", "Video", R.drawable.ic_video),
            LiquidTabItem("color", "Color", R.drawable.ic_color),
            LiquidTabItem("glass", "Glass", R.drawable.ic_glass)
        )
    }

    SeeLutTheme(colorAccurateMode = colorAccurateMode) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(tabBarBackdrop)
            ) {
                when (selectedTab) {
                    0 -> HomeScreen(
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        projects = projects,
                        onPickPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onPickVideo = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onOpenSamplePhoto = {
                            activePhotoUri = null
                            activeProjectId = "sample_default"
                            activeProjectName = "Sampel Pemandangan"
                            selectedTab = 1
                        },
                        onOpenSampleVideo = {
                            activeVideoUri = null
                            videoPositionMs = 0L
                            isVideoPlaying = false
                            selectedTab = 2
                        },
                        onOpenGlassSettings = { selectedTab = 4 },
                        onToggleColorAccurate = { colorAccurateMode = !colorAccurateMode },
                        onOpenProject = { proj ->
                            activeProjectId = proj.id
                            activeProjectName = proj.name
                            activePhotoUri = proj.photoUriString?.let { Uri.parse(it) }
                            grade = proj.grade
                            selectedTab = 1
                        }
                    )

                    1 -> PhotoEditorScreen(
                        previewBitmap = renderedPreviewBitmap ?: sourcePreviewBitmap,
                        histogram = histogram,
                        grade = grade,
                        onGradeChange = { grade = it },
                        onResetAll = {
                            grade = ColorGradeParams()
                            statusMessage = "Parameter foto direset"
                        },
                        onSaveProject = {
                            scope.launch {
                                val saved = SavedProject(
                                    id = activeProjectId,
                                    name = activeProjectName,
                                    photoUriString = activePhotoUri?.toString(),
                                    updatedAtMillis = System.currentTimeMillis(),
                                    grade = grade
                                )
                                val updated = withContext(Dispatchers.IO) {
                                    repo.saveProject(saved)
                                    repo.loadProjects()
                                }
                                projects = updated
                                statusMessage = "Proyek disimpan"
                            }
                        },
                        onExportImage = { format ->
                            scope.launch {
                                statusMessage = "Merender resolusi penuh..."
                                val res = withContext(Dispatchers.Default) {
                                    val fullSrc = MediaExporter.loadOrientedBitmap(
                                        context,
                                        activePhotoUri,
                                        R.drawable.sample_scene,
                                        maxDim = 0
                                    )
                                    val gradedFull = renderer.renderSync(fullSrc, grade, selectedLut, -1f, false)
                                    MediaExporter.saveImageToGallery(context, gradedFull, format, "SeeLUT")
                                }
                                statusMessage = res.fold(
                                    onSuccess = { "Tersimpan: $it" },
                                    onFailure = { "Export gagal: ${it.message}" }
                                )
                            }
                        },
                        showHistogram = showHistogram,
                        onToggleHistogram = { showHistogram = !showHistogram },
                        splitEnabled = splitEnabled,
                        splitPosition = splitPosition,
                        onToggleSplit = { splitEnabled = !splitEnabled },
                        onSplitPositionChange = { splitPosition = it },
                        onPickPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onToggleColorAccurate = { colorAccurateMode = !colorAccurateMode },
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        exportMessage = statusMessage
                    )

                    2 -> VideoEditorScreen(
                        previewBitmap = renderedVideoFrame ?: videoSourceFrame ?: sourcePreviewBitmap,
                        histogram = videoHistogram,
                        videoDurationMs = videoMeta.durationMs,
                        positionMs = videoPositionMs,
                        isPlaying = isVideoPlaying,
                        onTogglePlay = { isVideoPlaying = !isVideoPlaying },
                        onSeekMs = { pos ->
                            isVideoPlaying = false
                            videoPositionMs = pos.coerceIn(0L, videoMeta.durationMs)
                        },
                        onPickVideo = {
                            videoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly))
                        },
                        onUseSampleVideo = {
                            activeVideoUri = null
                            videoPositionMs = 0L
                            isVideoPlaying = false
                            videoStatusMessage = "Menggunakan klip sampel"
                        },
                        grade = grade,
                        onGradeChange = { grade = it },
                        luts = availableLuts,
                        selectedLut = selectedLut,
                        onSelectLut = { lut ->
                            grade = grade.copy(lutId = lut?.id, lutName = lut?.title)
                        },
                        onResetAll = {
                            grade = ColorGradeParams()
                            videoStatusMessage = "Parameter video direset"
                        },
                        onExportVideo = {
                            if (videoExportProgress != null) return@VideoEditorScreen
                            isVideoPlaying = false
                            scope.launch {
                                videoExportProgress = 0f
                                videoStatusMessage = null
                                val res = withContext(Dispatchers.Default) {
                                    VideoEngine.exportGradedMp4(
                                        context = context,
                                        uri = activeVideoUri,
                                        renderer = renderer,
                                        params = grade,
                                        lut = selectedLut,
                                        onProgress = { p -> videoExportProgress = p }
                                    )
                                }
                                videoExportProgress = null
                                videoStatusMessage = res.fold(
                                    onSuccess = { "Video tersimpan: $it" },
                                    onFailure = { "Export video gagal: ${it.message}" }
                                )
                            }
                        },
                        exportProgress = videoExportProgress,
                        statusMessage = videoStatusMessage,
                        showHistogram = showHistogram,
                        onToggleHistogram = { showHistogram = !showHistogram },
                        splitEnabled = splitEnabled,
                        splitPosition = splitPosition,
                        onToggleSplit = { splitEnabled = !splitEnabled },
                        onSplitPositionChange = { splitPosition = it },
                        onToggleColorAccurate = { colorAccurateMode = !colorAccurateMode },
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )

                    3 -> ColorLutScreen(
                        previewBitmap = renderedPreviewBitmap ?: sourcePreviewBitmap,
                        histogram = histogram,
                        grade = grade,
                        luts = availableLuts,
                        selectedLut = selectedLut,
                        onSelectLut = { lut ->
                            grade = grade.copy(lutId = lut?.id, lutName = lut?.title)
                        },
                        onLutIntensityChange = { grade = grade.copy(lutIntensity = it) },
                        onMaskCenterChange = { cx, cy ->
                            grade = grade.copy(mask = grade.mask.copy(centerX = cx, centerY = cy))
                        },
                        onImportLutClick = { lutImporter.launch(arrayOf("*/*")) },
                        onExportCubeLut = { cubeSize ->
                            scope.launch {
                                statusMessage = "Membuat LUT ${cubeSize}³..."
                                val baked = withContext(Dispatchers.Default) {
                                    NativeColorBridge.bakeToLut3D(
                                        params = grade,
                                        baseLut = selectedLut,
                                        outSize = cubeSize,
                                        title = "${activeProjectName}_SeeLUT"
                                    )
                                }
                                pendingBakedCube = baked
                                cubeSaver.launch("seelut_grade_${cubeSize}.cube")
                            }
                        },
                        showHistogram = showHistogram,
                        onToggleHistogram = { showHistogram = !showHistogram },
                        splitEnabled = splitEnabled,
                        splitPosition = splitPosition,
                        onToggleSplit = { splitEnabled = !splitEnabled },
                        onSplitPositionChange = { splitPosition = it },
                        onPickPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onToggleColorAccurate = { colorAccurateMode = !colorAccurateMode },
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        statusMessage = statusMessage
                    )

                    4 -> GlassSettingsScreen(
                        glassConfig = glassConfig,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        onConfigChange = { next ->
                            glassConfig = next
                            repo.saveGlassConfig(next)
                        },
                        onReset = {
                            glassConfig = GlassConfig.Clear
                            repo.saveGlassConfig(GlassConfig.Clear)
                        }
                    )
                }
            }

            // Floating Liquid Glass capsule tab bar as sibling outside tabBarBackdrop
            LiquidGlassTabBar(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                backdrop = tabBarBackdrop,
                config = effectiveGlass,
                colorAccurateMode = colorAccurateMode,
                reduceMotion = reduceMotion,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            )
        }
    }
}

private fun queryDisplayName(context: Context, uri: Uri): String? {
    return runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()
}
