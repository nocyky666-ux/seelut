package com.seelut.app

import android.content.Context
import com.seelut.app.ui.screens.ColorLutScreen
import com.seelut.app.ui.screens.GlassSettingsScreen
import com.seelut.app.ui.screens.HomeScreen
import com.seelut.app.ui.screens.PhotoEditorScreen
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
import com.seelut.app.R
import com.seelut.app.color.BuiltInLuts
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.GlesColorRenderer
import com.seelut.app.color.Lut3D
import com.seelut.app.color.LutParser
import com.seelut.app.color.NativeColorBridge
import com.seelut.app.project.HistogramData
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.ProjectRepository
import com.seelut.app.project.SavedProject
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassTabBar
import com.seelut.app.ui.glass.LiquidTabItem
import com.seelut.app.ui.theme.SeeLutTheme
import kotlinx.coroutines.Dispatchers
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

    val selectedLut = remember(grade.lutId, availableLuts) {
        availableLuts.firstOrNull { it.id == grade.lutId }
    }

    // Load scaled preview bitmap when activePhotoUri changes
    LaunchedEffect(activePhotoUri) {
        sourcePreviewBitmap = withContext(Dispatchers.IO) {
            MediaExporter.loadOrientedBitmap(context, activePhotoUri, R.drawable.sample_scene, maxDim = 1280)
        }
    }

    // Real-time GLES render whenever source, grade params, LUT, or before/after split changes
    LaunchedEffect(sourcePreviewBitmap, grade, selectedLut, splitEnabled, splitPosition, showHistogram) {
        val src = sourcePreviewBitmap ?: return@LaunchedEffect
        val split = if (splitEnabled) splitPosition else -1f
        val (outBmp, hist) = withContext(Dispatchers.Default) {
            val rendered = renderer.renderSync(src, grade, selectedLut, split)
            val computedHist = if (showHistogram) MediaExporter.computeHistogram(rendered) else null
            rendered to computedHist
        }
        renderedPreviewBitmap = outBmp
        histogram = hist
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
    val rootBackdrop = rememberLayerBackdrop()

    val tabs = remember {
        listOf(
            LiquidTabItem("home", "Home", R.drawable.ic_home),
            LiquidTabItem("photo", "Photo", R.drawable.ic_photo),
            LiquidTabItem("color", "Color", R.drawable.ic_color),
            LiquidTabItem("glass", "Glass", R.drawable.ic_glass)
        )
    }

    SeeLutTheme(colorAccurateMode = colorAccurateMode) {
        Box(modifier = Modifier.fillMaxSize()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .layerBackdrop(rootBackdrop)
            ) {
                when (selectedTab) {
                    0 -> HomeScreen(
                        backdrop = rootBackdrop,
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        projects = projects,
                        onPickPhoto = {
                            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                        },
                        onOpenSamplePhoto = {
                            activePhotoUri = null
                            activeProjectId = "sample_default"
                            activeProjectName = "Sampel Pemandangan"
                            selectedTab = 1
                        },
                        onOpenGlassSettings = { selectedTab = 3 },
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
                                    val gradedFull = renderer.renderSync(fullSrc, grade, selectedLut, -1f)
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
                        backdrop = rootBackdrop,
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        exportMessage = statusMessage
                    )

                    2 -> ColorLutScreen(
                        previewBitmap = renderedPreviewBitmap ?: sourcePreviewBitmap,
                        histogram = histogram,
                        grade = grade,
                        luts = availableLuts,
                        selectedLut = selectedLut,
                        onSelectLut = { lut ->
                            grade = grade.copy(lutId = lut?.id, lutName = lut?.title)
                        },
                        onLutIntensityChange = { grade = grade.copy(lutIntensity = it) },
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
                        backdrop = rootBackdrop,
                        glassConfig = effectiveGlass,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        statusMessage = statusMessage
                    )

                    3 -> GlassSettingsScreen(
                        backdrop = rootBackdrop,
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

            // Floating Liquid Glass capsule tab bar matching Reference Image 3
            LiquidGlassTabBar(
                tabs = tabs,
                selectedIndex = selectedTab,
                onSelect = { selectedTab = it },
                backdrop = rootBackdrop,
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
