package com.seelut.app.ui.screens

import android.graphics.Bitmap
import android.net.Uri
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.Lut3D
import com.seelut.app.color.NativeColorBridge
import com.seelut.app.project.LinkedLutFolder
import com.seelut.app.project.MediaExporter
import com.seelut.app.project.ThumbnailCache
import com.seelut.app.ui.glass.*
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun LutsLibraryScreen(
    luts: List<Lut3D>,
    selectedLutId: String?,
    previewImageUriString: String?,
    linkedFolders: List<LinkedLutFolder>,
    onSelectPreviewLut: (Lut3D) -> Unit,
    onApplyLutToProject: (Lut3D) -> Unit,
    onImportLutFile: () -> Unit,
    onDeleteCustomLut: (Lut3D) -> Unit,
    onLinkFolder: () -> Unit,
    onRemoveFolder: (LinkedLutFolder) -> Unit,
    onPickPreviewImage: () -> Unit,
    onOpenSettings: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    val contentBackdrop = rememberLayerBackdrop()

    var isGridView by remember { mutableStateOf(true) }
    var selectedCategory by remember { mutableStateOf("All") }

    val highlightedLut = luts.firstOrNull { it.id == selectedLutId } ?: luts.firstOrNull()
    var basePreviewThumb by remember(previewImageUriString) { mutableStateOf<Bitmap?>(null) }
    var gradedHeroPreview by remember { mutableStateOf<Bitmap?>(null) }

    LaunchedEffect(previewImageUriString) {
        basePreviewThumb = withContext(Dispatchers.IO) {
            MediaExporter.loadUserBitmap(
                context,
                previewImageUriString?.let { Uri.parse(it) },
                maxDim = 540
            ) ?: MediaExporter.createCalibrationChartBitmap(360, 240)
        }
    }

    LaunchedEffect(basePreviewThumb, highlightedLut) {
        val base = basePreviewThumb ?: return@LaunchedEffect
        gradedHeroPreview = withContext(Dispatchers.Default) {
            val lut = highlightedLut
            if (lut == null || lut.id == "identity") base
            else {
                val out = Bitmap.createBitmap(base.width, base.height, Bitmap.Config.ARGB_8888)
                NativeColorBridge.gradeBitmap(
                    base,
                    out,
                    ColorGradeParams(lutId = lut.id, lutName = lut.title, lutIntensity = 1f),
                    lut
                )
                out
            }
        }
    }

    val categories = remember(luts) {
        val grouped = luts.filter { it.id != "identity" }.groupBy { it.category }
        val fixedOrder = listOf("My LUTs", "Film", "Creative", "Log Transforms", "Print Stock")
        val extras = grouped.keys.filterNot { it in fixedOrder }
        listOf("All" to luts.size) + (fixedOrder + extras).map { cat ->
            cat to (grouped[cat]?.size ?: 0)
        }.filter { (cat, count) -> cat == "My LUTs" || cat == "Film" || cat == "Log Transforms" || count > 0 }
    }

    val filteredLuts = remember(luts, selectedCategory) {
        if (selectedCategory == "All") luts
        else luts.filter { it.category == selectedCategory }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.baseBackground)
    ) {
        // Scrollable Content captured by sibling backdrop
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop)
        ) {
            if (!colorAccurateMode) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(Brush.radialGradient(listOf(palette.accent.copy(alpha = 0.14f), Color.Transparent)))
                )
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding()
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 74.dp, bottom = 108.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                // 1. Preview Section (matching screenshot 205558)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText("Preview", style = SeeLutType.Headline.copy(color = Color.White))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(1.45f)
                                .clip(RoundedCornerShape(18.dp))
                                .background(Color(0xFF101216))
                                .border(0.7.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
                        ) {
                            (gradedHeroPreview ?: basePreviewThumb)?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = "LUT Preview Stage",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                            if (highlightedLut != null) {
                                Row(
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(10.dp)
                                        .clip(Capsule())
                                        .background(Color.Black.copy(alpha = 0.56f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.25f), Capsule())
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    BasicText(
                                        highlightedLut.title,
                                        style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                                    )
                                    BasicText(
                                        "Apply",
                                        style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.Bold),
                                        modifier = Modifier.clickable { onApplyLutToProject(highlightedLut) }
                                    )
                                }
                            }
                            Box(
                                modifier = Modifier
                                    .align(Alignment.TopEnd)
                                    .padding(10.dp)
                                    .size(34.dp)
                                    .clip(CircleShape)
                                    .background(Color.Black.copy(alpha = 0.52f))
                                    .border(0.6.dp, Color.White.copy(alpha = 0.28f), CircleShape)
                                    .clickable(onClick = onPickPreviewImage),
                                contentAlignment = Alignment.Center
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_add),
                                    contentDescription = "Swap Preview Photo",
                                    colorFilter = ColorFilter.tint(Color.White),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                // 2. Linked Folders Section (SAF OpenDocumentTree)
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText("Linked folders", style = SeeLutType.Headline.copy(color = Color.White))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(Color.White.copy(alpha = 0.12f))
                                    .border(0.7.dp, Color.White.copy(alpha = 0.24f), Capsule())
                                    .clickable(onClick = onLinkFolder)
                                    .padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Image(
                                    painter = painterResource(R.drawable.ic_folder),
                                    contentDescription = "Link Folder",
                                    colorFilter = ColorFilter.tint(palette.accent),
                                    modifier = Modifier.size(16.dp)
                                )
                                BasicText(
                                    "Link folder",
                                    style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                                )
                            }
                            linkedFolders.forEach { folder ->
                                Row(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(Color.White.copy(alpha = 0.08f))
                                        .border(0.6.dp, Color.White.copy(alpha = 0.18f), Capsule())
                                        .padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    BasicText(
                                        "${folder.displayName} (${folder.lutCount})",
                                        style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                                    )
                                    BasicText(
                                        "×",
                                        style = SeeLutType.Callout.copy(color = palette.destructive),
                                        modifier = Modifier.clickable { onRemoveFolder(folder) }
                                    )
                                }
                            }
                        }
                    }
                }

                // 3. Library Category Pills + Filtered LUTs
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        BasicText("Library", style = SeeLutType.Headline.copy(color = Color.White))
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            categories.forEach { (cat, count) ->
                                val selected = cat == selectedCategory
                                Row(
                                    modifier = Modifier
                                        .clip(Capsule())
                                        .background(if (selected) palette.accent else Color.White.copy(alpha = 0.08f))
                                        .border(
                                            0.6.dp,
                                            if (selected) palette.accent else Color.White.copy(alpha = 0.15f),
                                            Capsule()
                                        )
                                        .clickable { selectedCategory = cat }
                                        .padding(horizontal = 13.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    BasicText(
                                        cat,
                                        style = SeeLutType.Caption.copy(
                                            color = Color.White,
                                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                                        )
                                    )
                                    if (cat != "All") {
                                        BasicText(
                                            "$count",
                                            style = androidx.compose.ui.text.TextStyle(
                                                color = if (selected) Color.White.copy(alpha = 0.85f) else palette.labelTertiary,
                                                fontSize = 10.sp
                                            )
                                        )
                                    }
                                }
                            }
                        }

                        if (filteredLuts.isEmpty()) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.05f))
                                    .padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                BasicText("No LUTs in $selectedCategory yet", style = SeeLutType.Callout.copy(color = Color.White))
                                BasicText(
                                    "Tap + below to import .cube, .3dl, .look, or Hald PNG files.",
                                    style = SeeLutType.Caption.copy(color = palette.labelTertiary)
                                )
                            }
                        } else if (isGridView) {
                            val pairs = filteredLuts.chunked(2)
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                pairs.forEach { rowLuts ->
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                                    ) {
                                        rowLuts.forEach { lut ->
                                            LutLibraryGridCard(
                                                lut = lut,
                                                basePreview = basePreviewThumb,
                                                isSelected = lut.id == selectedLutId,
                                                onClick = { onSelectPreviewLut(lut) },
                                                onApply = { onApplyLutToProject(lut) },
                                                onDelete = if (!lut.isBuiltIn && !lut.id.startsWith("linked_")) {
                                                    { onDeleteCustomLut(lut) }
                                                } else null,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                        if (rowLuts.size == 1) Spacer(Modifier.weight(1f))
                                    }
                                }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                filteredLuts.forEach { lut ->
                                    val selected = lut.id == selectedLutId
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(14.dp))
                                            .background(if (selected) palette.accent.copy(alpha = 0.16f) else Color.White.copy(alpha = 0.06f))
                                            .border(
                                                0.6.dp,
                                                if (selected) palette.accent else Color.White.copy(alpha = 0.12f),
                                                RoundedCornerShape(14.dp)
                                            )
                                            .clickable { onSelectPreviewLut(lut) }
                                            .padding(12.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            BasicText(lut.title, style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                                            BasicText(
                                                "${lut.category} • ${lut.size}³",
                                                style = SeeLutType.Caption.copy(color = palette.labelTertiary)
                                            )
                                        }
                                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Box(
                                                Modifier
                                                    .clip(Capsule())
                                                    .background(palette.accent)
                                                    .clickable { onApplyLutToProject(lut) }
                                                    .padding(horizontal = 12.dp, vertical = 6.dp)
                                            ) { BasicText("Use", style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
                                            if (!lut.isBuiltIn && !lut.id.startsWith("linked_")) {
                                                Box(
                                                    Modifier
                                                        .clip(Capsule())
                                                        .background(palette.destructive.copy(alpha = 0.2f))
                                                        .clickable { onDeleteCustomLut(lut) }
                                                        .padding(horizontal = 10.dp, vertical = 6.dp)
                                                ) { BasicText("Del", style = SeeLutType.Caption.copy(color = palette.destructive)) }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Top Bar Header: LUTs + Clear Liquid Glass [Grid, List, Settings] Capsule
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            BasicText("LUTs", style = SeeLutType.LargeTitle.copy(color = Color.White))
            LiquidGlassActionCapsule(
                actions = listOf(
                    CapsuleActionItem(R.drawable.ic_grid, "Grid View", isActive = isGridView) { isGridView = true },
                    CapsuleActionItem(R.drawable.ic_list, "List View", isActive = !isGridView) { isGridView = false },
                    CapsuleActionItem(R.drawable.ic_settings, "Settings") { onOpenSettings() }
                ),
                backdrop = contentBackdrop,
                config = glassConfig,
                colorAccurateMode = colorAccurateMode,
                reduceMotion = reduceMotion
            )
        }

        // Floating '+' Clear Liquid Glass Button bottom-right above bottom tab pill (matching 205558)
        LiquidGlassIconCircleButton(
            iconRes = R.drawable.ic_add,
            contentDescription = "Import LUT",
            backdrop = contentBackdrop,
            config = glassConfig,
            onClick = onImportLutFile,
            sizeDp = 52.dp,
            iconSizeDp = 24.dp,
            colorAccurateMode = colorAccurateMode,
            reduceMotion = reduceMotion,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 20.dp, bottom = 92.dp)
        )
    }
}

@Composable
private fun LutLibraryGridCard(
    lut: Lut3D,
    basePreview: Bitmap?,
    isSelected: Boolean,
    onClick: () -> Unit,
    onApply: () -> Unit,
    onDelete: (() -> Unit)?,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val cacheKey = remember(lut.id, basePreview?.hashCode()) { "lib_${lut.id}_${basePreview?.generationId ?: 0}" }
    var thumb by remember(cacheKey) { mutableStateOf(ThumbnailCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, basePreview) {
        if (thumb != null) return@LaunchedEffect
        val base = basePreview ?: return@LaunchedEffect
        thumb = withContext(Dispatchers.Default) {
            val scaled = Bitmap.createScaledBitmap(base, 180, (180f * base.height / base.width.coerceAtLeast(1)).toInt().coerceAtLeast(80), true)
            val result = if (lut.id == "identity") scaled
            else {
                val out = Bitmap.createBitmap(scaled.width, scaled.height, Bitmap.Config.ARGB_8888)
                NativeColorBridge.gradeBitmap(
                    scaled,
                    out,
                    ColorGradeParams(lutId = lut.id, lutName = lut.title, lutIntensity = 1f),
                    lut
                )
                scaled.recycle()
                out
            }
            ThumbnailCache.put(cacheKey, result)
            result
        }
    }

    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = modifier
            .aspectRatio(1.25f)
            .clip(shape)
            .background(Color(0xFF14161A))
            .border(if (isSelected) 2.dp else 0.7.dp, if (isSelected) palette.accent else Color.White.copy(alpha = 0.14f), shape)
            .clickable(onClick = onClick)
    ) {
        thumb?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = lut.title,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.82f))))
                .padding(horizontal = 9.dp, vertical = 7.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    BasicText(
                        lut.title,
                        style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    BasicText(
                        "${lut.category} • ${lut.size}³",
                        style = androidx.compose.ui.text.TextStyle(color = palette.labelTertiary, fontSize = 9.5.sp),
                        maxLines = 1
                    )
                }
                Box(
                    Modifier
                        .clip(Capsule())
                        .background(palette.accent.copy(alpha = 0.88f))
                        .clickable(onClick = onApply)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    BasicText("Use", style = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold))
                }
            }
        }
        if (onDelete != null) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .padding(6.dp)
                    .size(24.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable(onClick = onDelete),
                contentAlignment = Alignment.Center
            ) {
                BasicText("×", style = SeeLutType.Callout.copy(color = palette.destructive))
            }
        }
    }
}
