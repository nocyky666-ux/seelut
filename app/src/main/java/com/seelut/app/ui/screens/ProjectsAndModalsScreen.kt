package com.seelut.app.ui.screens

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.widget.Toast
import androidx.annotation.DrawableRes
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.kyant.backdrop.Backdrop
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.kyant.shapes.Capsule
import com.seelut.app.R
import com.seelut.app.color.ColorGradeParams
import com.seelut.app.color.Lut3D
import com.seelut.app.color.NativeColorBridge
import com.seelut.app.project.*
import com.seelut.app.render.RenderJobRecord
import com.seelut.app.ui.glass.*
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import com.seelut.app.video.VideoEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

@Composable
fun ProjectsScreen(
    projects: List<SavedProject>,
    sortOrder: ProjectSortOrder,
    onSortOrderChange: (ProjectSortOrder) -> Unit,
    batchEditMode: Boolean,
    selectedBatchIds: Set<String>,
    onToggleBatchMode: (Boolean) -> Unit,
    onToggleSelectProject: (String) -> Unit,
    copiedGrade: ColorGradeParams?,
    onBatchPasteGrade: () -> Unit,
    onBatchDelete: () -> Unit,
    availableLuts: List<Lut3D>,
    onOpenProject: (SavedProject) -> Unit,
    onDuplicateProject: (SavedProject) -> Unit,
    onCopyProjectGrade: (SavedProject) -> Unit,
    onPasteProjectGrade: (SavedProject) -> Unit,
    onRenameProject: (SavedProject, String) -> Unit,
    onDeleteProject: (SavedProject) -> Unit,
    onPickImage: () -> Unit,
    onPickVideo: () -> Unit,
    onPickFiles: () -> Unit,
    onOpenSettings: () -> Unit,
    renderJobs: List<RenderJobRecord> = emptyList(),
    onOpenRenderQueue: () -> Unit = {},
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean
) {
    val palette = LocalSeeLutColors.current
    val contentBackdrop = rememberLayerBackdrop()
    var showAddMedia by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var menuProject by remember { mutableStateOf<SavedProject?>(null) }
    var renamingProject by remember { mutableStateOf<SavedProject?>(null) }

    val sortedProjects = remember(projects, sortOrder) {
        when (sortOrder) {
            ProjectSortOrder.RECENTLY_EDITED -> projects.sortedByDescending { it.updatedAtMillis }
            ProjectSortOrder.OLDEST_EDITED -> projects.sortedBy { it.updatedAtMillis }
            ProjectSortOrder.RECENTLY_ADDED -> projects.sortedByDescending { it.createdAtMillis }
            ProjectSortOrder.OLDEST_ADDED -> projects.sortedBy { it.createdAtMillis }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.baseBackground)
    ) {
        // Layer 1 (captured by sibling Clear Glass chrome): Media Masonry Grid + subtle optical backdrop glow
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(contentBackdrop)
        ) {
            if (!colorAccurateMode) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .background(
                            Brush.radialGradient(
                                listOf(Color(0xFF1FB6FF).copy(alpha = 0.14f), Color.Transparent)
                            )
                        )
                )
            }

            if (sortedProjects.isEmpty()) {
                EmptyProjectsPlaceholder(
                    onPickVideo = onPickVideo,
                    onPickImage = onPickImage,
                    onPickFiles = onPickFiles
                )
            } else {
                // Asymmetric 2-column PeekLUT Masonry Grid (left & right staggered columns)
                val leftCol = sortedProjects.filterIndexed { i, _ -> i % 2 == 0 }
                val rightCol = sortedProjects.filterIndexed { i, _ -> i % 2 == 1 }
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                    contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 74.dp, bottom = 104.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    val rows = maxOf(leftCol.size, rightCol.size)
                    items(rows) { rowIdx ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            verticalAlignment = Alignment.Top
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                leftCol.getOrNull(rowIdx)?.let { proj ->
                                    ProjectMasonryTile(
                                        project = proj,
                                        availableLuts = availableLuts,
                                        batchEditMode = batchEditMode,
                                        isBatchSelected = proj.id in selectedBatchIds,
                                        onTap = {
                                            if (batchEditMode) onToggleSelectProject(proj.id)
                                            else onOpenProject(proj)
                                        },
                                        onMoreClick = { menuProject = proj },
                                        colorAccurateMode = colorAccurateMode
                                    )
                                }
                            }
                            Box(modifier = Modifier.weight(1f)) {
                                rightCol.getOrNull(rowIdx)?.let { proj ->
                                    ProjectMasonryTile(
                                        project = proj,
                                        availableLuts = availableLuts,
                                        batchEditMode = batchEditMode,
                                        isBatchSelected = proj.id in selectedBatchIds,
                                        onTap = {
                                            if (batchEditMode) onToggleSelectProject(proj.id)
                                            else onOpenProject(proj)
                                        },
                                        onMoreClick = { menuProject = proj },
                                        colorAccurateMode = colorAccurateMode
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Layer 2 (Sibling Clear Liquid Glass Top Header matching screenshot 205544)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 18.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.weight(1f).padding(end = 10.dp)
            ) {
                Image(
                    painter = painterResource(R.drawable.seelut_logo),
                    contentDescription = "See LUT",
                    modifier = Modifier
                        .size(30.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .border(0.6.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(8.dp)),
                    contentScale = ContentScale.Crop
                )
                BasicText(
                    text = if (batchEditMode) "${selectedBatchIds.size} Selected" else "Projects",
                    style = SeeLutType.LargeTitle.copy(color = Color.White),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (batchEditMode) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    if (copiedGrade != null && selectedBatchIds.isNotEmpty()) {
                        LiquidGlassButton(
                            label = "Paste",
                            backdrop = contentBackdrop,
                            config = glassConfig,
                            onClick = onBatchPasteGrade,
                            isPrimaryAccent = true,
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                    }
                    if (selectedBatchIds.isNotEmpty()) {
                        LiquidGlassIconCircleButton(
                            iconRes = R.drawable.ic_delete,
                            contentDescription = "Delete Selected",
                            backdrop = contentBackdrop,
                            config = glassConfig,
                            onClick = onBatchDelete,
                            tintColor = palette.destructive,
                            colorAccurateMode = colorAccurateMode,
                            reduceMotion = reduceMotion
                        )
                    }
                    LiquidGlassButton(
                        label = "Done",
                        backdrop = contentBackdrop,
                        config = glassConfig,
                        onClick = { onToggleBatchMode(false) },
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )
                }
            } else {
                LiquidGlassActionCapsule(
                    actions = listOf(
                        CapsuleActionItem(R.drawable.ic_add, "Add Media") { showAddMedia = true },
                        CapsuleActionItem(R.drawable.ic_sort, "Sort Projects", isActive = showSortMenu) { showSortMenu = !showSortMenu },
                        CapsuleActionItem(R.drawable.ic_settings, "Settings") { onOpenSettings() }
                    ),
                    backdrop = contentBackdrop,
                    config = glassConfig,
                    colorAccurateMode = colorAccurateMode,
                    reduceMotion = reduceMotion
                )
            }
        }

        FloatingRenderQueueHud(
            jobs = renderJobs,
            onClick = onOpenRenderQueue,
            modifier = Modifier
                .align(Alignment.TopStart)
                .statusBarsPadding()
                .padding(top = 66.dp, start = 18.dp)
        )

        // Sort By Floating Clear Liquid Glass Popover (matching screenshot 205551)
        AnimatedVisibility(
            visible = showSortMenu,
            enter = fadeIn() + scaleIn(initialScale = 0.92f, animationSpec = spring(0.68f, 380f)),
            exit = fadeOut() + scaleOut(targetScale = 0.94f),
            modifier = Modifier
                .align(Alignment.TopEnd)
                .statusBarsPadding()
                .padding(top = 66.dp, end = 20.dp)
        ) {
            StudioCard(
                backdrop = contentBackdrop,
                config = glassConfig,
                cornerRadiusDp = 20.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier.width(210.dp)
            ) {
                ProjectSortOrder.entries.forEachIndexed { idx, opt ->
                    val selected = opt == sortOrder
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .clickable {
                                onSortOrderChange(opt)
                                showSortMenu = false
                            }
                            .padding(vertical = 8.dp, horizontal = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BasicText(
                            opt.label,
                            style = SeeLutType.Body.copy(
                                color = if (selected) Color.White else palette.labelSecondary,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                            )
                        )
                        if (selected) {
                            Image(
                                painter = painterResource(R.drawable.ic_check),
                                contentDescription = "Selected",
                                colorFilter = ColorFilter.tint(palette.accent),
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                    if (idx < ProjectSortOrder.entries.lastIndex) {
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                    }
                }
            }
        }
    }

    // Add Media Modal Bottom Sheet (matching screenshot 205546)
    if (showAddMedia) {
        AddMediaModalDialog(
            batchEditEnabled = batchEditMode,
            onToggleBatchEdit = {
                onToggleBatchMode(it)
                showAddMedia = false
            },
            onPickVideo = { showAddMedia = false; onPickVideo() },
            onPickImage = { showAddMedia = false; onPickImage() },
            onPickFiles = { showAddMedia = false; onPickFiles() },
            onDismiss = { showAddMedia = false },
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode
        )
    }

    // Per-project '...' Menu Dialog
    menuProject?.let { proj ->
        ProjectContextDialog(
            project = proj,
            hasCopiedGrade = copiedGrade != null,
            onDismiss = { menuProject = null },
            onOpen = { menuProject = null; onOpenProject(proj) },
            onDuplicate = { menuProject = null; onDuplicateProject(proj) },
            onCopyGrade = { menuProject = null; onCopyProjectGrade(proj) },
            onPasteGrade = { menuProject = null; onPasteProjectGrade(proj) },
            onRename = { menuProject = null; renamingProject = proj },
            onDelete = { menuProject = null; onDeleteProject(proj) },
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode
        )
    }

    // Rename Dialog
    renamingProject?.let { proj ->
        TextPromptDialog(
            title = "Rename Project",
            initialValue = proj.name,
            confirmLabel = "Save",
            onDismiss = { renamingProject = null },
            onConfirm = { newName ->
                onRenameProject(proj, newName)
                renamingProject = null
            }
        )
    }
}

@Composable
private fun EmptyProjectsPlaceholder(
    onPickVideo: () -> Unit,
    onPickImage: () -> Unit,
    onPickFiles: () -> Unit
) {
    val palette = LocalSeeLutColors.current
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterVertically)
    ) {
        Image(
            painter = painterResource(R.drawable.seelut_logo),
            contentDescription = "See LUT",
            modifier = Modifier
                .size(64.dp)
                .clip(RoundedCornerShape(16.dp))
                .border(0.8.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(16.dp))
        )
        BasicText("No Projects Yet", style = SeeLutType.Title.copy(color = Color.White))
        BasicText(
            "Import your videos or photos from device storage to start grading with Rust-accelerated 3D LUTs, cinema wheels & masks.",
            style = SeeLutType.Body.copy(color = palette.labelSecondary),
            modifier = Modifier.padding(horizontal = 12.dp)
        )
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Box(
                Modifier
                    .widthIn(min = 210.dp)
                    .clip(Capsule())
                    .background(palette.accent)
                    .clickable(onClick = onPickVideo)
                    .padding(horizontal = 24.dp, vertical = 12.dp),
                contentAlignment = Alignment.Center
            ) { BasicText("Import Video", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(
                    Modifier
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.14f))
                        .clickable(onClick = onPickImage)
                        .padding(horizontal = 18.dp, vertical = 11.dp)
                ) { BasicText("Import Photo", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.Medium)) }
                Box(
                    Modifier
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.10f))
                        .clickable(onClick = onPickFiles)
                        .padding(horizontal = 18.dp, vertical = 11.dp)
                ) { BasicText("Files", style = SeeLutType.Callout.copy(color = Color.White)) }
            }
        }
    }
}

@Composable
private fun ProjectMasonryTile(
    project: SavedProject,
    availableLuts: List<Lut3D>,
    batchEditMode: Boolean,
    isBatchSelected: Boolean,
    onTap: () -> Unit,
    onMoreClick: () -> Unit,
    colorAccurateMode: Boolean
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    val uri = remember(project.photoUriString) { project.photoUriString?.let { Uri.parse(it) } }
    val cacheKey = remember(project.id, project.photoUriString, project.updatedAtMillis, project.grade.hashCode()) {
        "proj_${project.id}_${project.updatedAtMillis}_${project.grade.hashCode()}"
    }
    var thumbBitmap by remember(cacheKey) { mutableStateOf(ThumbnailCache.get(cacheKey)) }

    LaunchedEffect(cacheKey, availableLuts.size) {
        if (thumbBitmap != null) return@LaunchedEffect
        val rendered = withContext(Dispatchers.Default) {
            val raw = if (project.isVideo) {
                VideoEngine.extractFrame(context, uri, 0L, exact = false, maxDim = 320)
            } else {
                MediaExporter.loadUserBitmap(context, uri, maxDim = 320)
            } ?: return@withContext null
            val lut1 = availableLuts.firstOrNull { it.id == project.grade.lutId }
            val lut2 = if (project.grade.lutStackEnabled) availableLuts.firstOrNull { it.id == project.grade.lut2Id } else null
            val out = Bitmap.createBitmap(raw.width, raw.height, Bitmap.Config.ARGB_8888)
            NativeColorBridge.gradeBitmap(
                raw, out, project.grade, lut1, lut2,
                includeMaskOverlay = false,
                lutsMap = availableLuts.associateBy { it.id }
            )
            if (raw !== out) raw.recycle()
            ThumbnailCache.put(cacheKey, out)
            out
        }
        thumbBitmap = rendered
    }

    val tileRatio = project.aspectRatio.coerceIn(0.62f, 1.85f)
    val shape = RoundedCornerShape(16.dp)
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(tileRatio)
            .clip(shape)
            .background(Color(0xFF121418))
            .border(
                width = if (isBatchSelected) 2.2.dp else 0.7.dp,
                color = if (isBatchSelected) palette.accent else Color.White.copy(alpha = 0.16f),
                shape = shape
            )
            .clickable(onClick = onTap)
    ) {
        if (thumbBitmap != null) {
            Image(
                bitmap = thumbBitmap!!.asImageBitmap(),
                contentDescription = project.name,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Image(
                    painter = painterResource(if (project.isVideo) R.drawable.ic_video else R.drawable.ic_photo),
                    contentDescription = project.name,
                    colorFilter = ColorFilter.tint(Color.White.copy(alpha = 0.28f)),
                    modifier = Modifier.size(34.dp)
                )
            }
        }

        if (project.isVideo) {
            Box(
                modifier = Modifier
                    .align(Alignment.Center)
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.48f))
                    .border(0.8.dp, Color.White.copy(alpha = 0.55f), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_play),
                    contentDescription = "Video Project",
                    colorFilter = ColorFilter.tint(Color.White),
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Top-right Clear Liquid Glass '...' badge (or Batch Checkmark)
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(8.dp)
                .size(30.dp)
                .clip(CircleShape)
                .background(
                    if (isBatchSelected) palette.accent
                    else Color.Black.copy(alpha = if (colorAccurateMode) 0.65f else 0.44f)
                )
                .border(0.6.dp, Color.White.copy(alpha = 0.32f), CircleShape)
                .clickable(onClick = if (batchEditMode) onTap else onMoreClick),
            contentAlignment = Alignment.Center
        ) {
            Image(
                painter = painterResource(if (batchEditMode && isBatchSelected) R.drawable.ic_check else R.drawable.ic_more),
                contentDescription = "Project Actions",
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(16.dp)
            )
        }

        // Bottom-left distinct Video duration pill vs Photo IMG badge
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(8.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(if (project.isVideo) palette.accent.copy(alpha = 0.85f) else Color.Black.copy(alpha = 0.62f))
                .border(0.5.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(7.dp))
                .padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val badgeLabel = if (project.isVideo) {
                val sec = (project.durationMs / 1000L).coerceAtLeast(0L)
                "VIDEO ${sec / 60L}:${String.format(Locale.US, "%02d", sec % 60L)}"
            } else {
                "PHOTO"
            }
            BasicText(
                text = badgeLabel,
                style = androidx.compose.ui.text.TextStyle(
                    color = Color.White,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }
}

@Composable
private fun AddMediaModalDialog(
    batchEditEnabled: Boolean,
    onToggleBatchEdit: (Boolean) -> Unit,
    onPickVideo: () -> Unit,
    onPickImage: () -> Unit,
    onPickFiles: () -> Unit,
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
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .layerBackdrop(sheetBackdrop)
                    .background(Color.Black.copy(alpha = 0.35f))
            )
            StudioCard(
                backdrop = sheetBackdrop,
                config = glassConfig,
                cornerRadiusDp = 28.dp,
                colorAccurateMode = colorAccurateMode,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 14.dp)
                    .navigationBarsPadding()
                    .clickable(enabled = false) {}
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    BasicText("Add Media", style = SeeLutType.Title.copy(color = Color.White))
                    BasicText(
                        "X",
                        style = SeeLutType.Headline.copy(color = palette.labelSecondary),
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable(onClick = onDismiss)
                            .padding(8.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                ) {
                    ModalMenuRow(R.drawable.ic_video, "Video", onClick = onPickVideo)
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                    ModalMenuRow(R.drawable.ic_photo, "Image", onClick = onPickImage)
                    Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                    ModalMenuRow(R.drawable.ic_folder, "Files", onClick = onPickFiles)
                }

                // Batch Edit row matching PeekLUT 205546
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(18.dp))
                        .background(Color.White.copy(alpha = 0.06f))
                        .border(0.6.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(18.dp))
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Image(
                            painter = painterResource(R.drawable.ic_layers),
                            contentDescription = null,
                            colorFilter = ColorFilter.tint(Color.White),
                            modifier = Modifier.size(20.dp)
                        )
                        Column {
                            BasicText("Batch Edit", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                            BasicText("Edit several items at once", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                        }
                    }
                    LiquidGlassSwitch(checked = batchEditEnabled, onCheckedChange = onToggleBatchEdit)
                }

            }
        }
    }
}

@Composable
private fun ModalMenuRow(@DrawableRes iconRes: Int, label: String, onClick: () -> Unit) {
    val palette = LocalSeeLutColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Image(
                painter = painterResource(iconRes),
                contentDescription = label,
                colorFilter = ColorFilter.tint(Color.White),
                modifier = Modifier.size(20.dp)
            )
            BasicText(label, style = SeeLutType.Body.copy(color = Color.White, fontWeight = FontWeight.Medium))
        }
        Image(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.labelTertiary),
            modifier = Modifier.size(18.dp)
        )
    }
}

@Composable
private fun ProjectContextDialog(
    project: SavedProject,
    hasCopiedGrade: Boolean,
    onDismiss: () -> Unit,
    onOpen: () -> Unit,
    onDuplicate: () -> Unit,
    onCopyGrade: () -> Unit,
    onPasteGrade: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean
) {
    val palette = LocalSeeLutColors.current
    Dialog(onDismissRequest = onDismiss) {
        StudioCard(cornerRadiusDp = 24.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
            BasicText(project.name, style = SeeLutType.Headline.copy(color = Color.White), maxLines = 1, overflow = TextOverflow.Ellipsis)
            ContextOption("Open in Editor", onClick = onOpen)
            ContextOption("Duplicate Project", onClick = onDuplicate)
            ContextOption("Copy Grade", onClick = onCopyGrade)
            if (hasCopiedGrade) ContextOption("Paste Copied Grade", onClick = onPasteGrade)
            ContextOption("Rename", onClick = onRename)
            ContextOption("Delete Project", color = palette.destructive, onClick = onDelete)
        }
    }
}

@Composable
private fun ContextOption(label: String, color: Color = Color.White, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.06f))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 11.dp)
    ) {
        BasicText(label, style = SeeLutType.Callout.copy(color = color))
    }
}

/**
 * Full PeekLUT Settings Modal Sheet combining Preview Image Switcher,
 * Clear Liquid Glass Tuning, Delete All Projects, What's New, Interactive Tour & Diagnostics.
 */
@Composable
fun SettingsModalDialog(
    previewImageUriString: String?,
    onPickPreviewImage: () -> Unit,
    onResetPreviewImage: () -> Unit,
    glassConfig: GlassConfig,
    onGlassConfigChange: (GlassConfig) -> Unit,
    colorAccurateMode: Boolean,
    onToggleColorAccurate: () -> Unit,
    sfxEnabled: Boolean,
    onToggleSfx: () -> Unit,
    reduceMotion: Boolean,
    onDeleteAllProjects: () -> Unit,
    onStartInteractiveTour: () -> Unit,
    onOpenMcpHub: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    var showWhatsNew by remember { mutableStateOf(false) }
    var showPlayCompliance by remember { mutableStateOf(false) }
    var confirmDeleteAll by remember { mutableStateOf(false) }

    var previewThumb by remember(previewImageUriString) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(previewImageUriString) {
        previewThumb = withContext(Dispatchers.IO) {
            MediaExporter.loadUserBitmap(
                context,
                previewImageUriString?.let { Uri.parse(it) },
                maxDim = 220
            ) ?: MediaExporter.createCalibrationChartBitmap(220, 150)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        val localBackdrop = rememberLayerBackdrop()
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
                .clickable(onClick = onDismiss),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(Modifier.fillMaxWidth().height(120.dp).layerBackdrop(localBackdrop))
            StudioCard(
                cornerRadiusDp = 28.dp,
                config = glassConfig,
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
                    BasicText("Settings", style = SeeLutType.Title.copy(color = Color.White))
                    BasicText(
                        "Done",
                        style = SeeLutType.Callout.copy(color = palette.accent, fontWeight = FontWeight.SemiBold),
                        modifier = Modifier
                            .clip(Capsule())
                            .clickable(onClick = onDismiss)
                            .padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    // 1. Preview Image Selector (matching screenshot 205554)
                    BasicText("Preview Image", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .border(2.dp, palette.accent, RoundedCornerShape(14.dp))
                                .clickable(onClick = onResetPreviewImage)
                        ) {
                            previewThumb?.let {
                                Image(
                                    bitmap = it.asImageBitmap(),
                                    contentDescription = "Preview Image",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                        Box(
                            Modifier
                                .size(66.dp)
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color.White.copy(alpha = 0.09f))
                                .border(0.7.dp, Color.White.copy(alpha = 0.20f), RoundedCornerShape(14.dp))
                                .clickable(onClick = onPickPreviewImage),
                            contentAlignment = Alignment.Center
                        ) {
                            Image(
                                painter = painterResource(R.drawable.ic_add),
                                contentDescription = "Pick Preview Photo",
                                colorFilter = ColorFilter.tint(Color.White),
                                modifier = Modifier.size(22.dp)
                            )
                        }
                    }

                    // 2. Super-Smooth Clear Liquid Glass Live Engine Controls
                    BasicText("Liquid Glass UI", style = SeeLutType.Caption.copy(color = palette.labelSecondary))
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(GlassPreset.CLEAR, GlassPreset.FROSTED, GlassPreset.BLUR).forEach { preset ->
                            val selected = glassConfig.preset == preset
                            Box(
                                Modifier
                                    .clip(Capsule())
                                    .background(if (selected) palette.accent else Color.White.copy(alpha = 0.10f))
                                    .clickable { onGlassConfigChange(GlassConfig.fromPreset(preset)) }
                                    .padding(horizontal = 14.dp, vertical = 8.dp)
                            ) {
                                BasicText(preset.label, style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                            }
                        }
                    }
                    LiquidGlassSlider(
                        label = "Transparency",
                        value = glassConfig.transparency * 100f,
                        defaultValue = 92f,
                        valueRange = 20f..98f,
                        onValueChange = { onGlassConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, transparency = it / 100f)) },
                        backdrop = localBackdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}%" },
                        colorAccurateMode = colorAccurateMode
                    )
                    LiquidGlassSlider(
                        label = "Glass Blur Radius",
                        value = glassConfig.blurDp,
                        defaultValue = 2f,
                        valueRange = 0f..36f,
                        onValueChange = { onGlassConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, blurDp = it)) },
                        backdrop = localBackdrop,
                        config = glassConfig,
                        valueFormatter = { String.format(Locale.US, "%.1fdp", it) },
                        colorAccurateMode = colorAccurateMode
                    )
                    LiquidGlassSlider(
                        label = "Lens Refraction",
                        value = glassConfig.refraction,
                        defaultValue = 70f,
                        valueRange = 0f..100f,
                        onValueChange = { onGlassConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, refraction = it)) },
                        backdrop = localBackdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}" },
                        colorAccurateMode = colorAccurateMode
                    )
                    LiquidGlassSlider(
                        label = "Chromatic Edge Dispersion",
                        value = glassConfig.chromaticDispersion * 100f,
                        defaultValue = 55f,
                        valueRange = 0f..100f,
                        onValueChange = { onGlassConfigChange(glassConfig.copy(preset = GlassPreset.CUSTOM, chromaticDispersion = it / 100f)) },
                        backdrop = localBackdrop,
                        config = glassConfig,
                        valueFormatter = { "${it.toInt()}%" },
                        colorAccurateMode = colorAccurateMode
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            BasicText("Color-Accurate Neutral UI", style = SeeLutType.Callout.copy(color = Color.White))
                            BasicText("Disable tint over chrome while judging footage", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                        }
                        LiquidGlassSwitch(checked = colorAccurateMode, onCheckedChange = { onToggleColorAccurate() })
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 10.dp)) {
                            BasicText("Camera Dial & Shutter SFX", style = SeeLutType.Callout.copy(color = Color.White))
                            BasicText("Tactile 3D roller ratchet clicks & leaf shutter feedback", style = SeeLutType.Caption.copy(color = palette.labelTertiary))
                        }
                        LiquidGlassSwitch(checked = sfxEnabled, onCheckedChange = { onToggleSfx() })
                    }

                    // 3. PeekLUT Management & Support Actions (matching screenshot 205554)
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(palette.destructive.copy(alpha = 0.14f))
                            .border(0.6.dp, palette.destructive.copy(alpha = 0.4f), RoundedCornerShape(14.dp))
                            .clickable { confirmDeleteAll = true }
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        BasicText("Delete All Projects", style = SeeLutType.Callout.copy(color = palette.destructive, fontWeight = FontWeight.SemiBold))
                    }

                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(Color.White.copy(alpha = 0.06f))
                    ) {
                        SettingsActionRow("AI MCP Server & External Tools") {
                            onDismiss()
                            onOpenMcpHub()
                        }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                        SettingsActionRow("License & Play Protect Status") { showPlayCompliance = true }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                        SettingsActionRow("What's New") { showWhatsNew = true }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                        SettingsActionRow("Interactive Tour") {
                            onDismiss()
                            onStartInteractiveTour()
                        }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                        SettingsActionRow("Copy Engine Diagnostics") {
                            val info = "See LUT v2.2-davinci-rust • Rust Core=${NativeColorBridge.isNativeLoaded} • SDK=${android.os.Build.VERSION.SDK_INT} • Glass=${glassConfig.preset.label} • SFX=$sfxEnabled"
                            clipboard.setText(AnnotatedString(info))
                            Toast.makeText(context, "Diagnostics copied to clipboard", Toast.LENGTH_SHORT).show()
                        }
                        Box(Modifier.fillMaxWidth().height(0.5.dp).background(Color.White.copy(alpha = 0.10f)))
                        SettingsActionRow("Export Debug / Feature Notes") {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "See LUT Feedback / Notes")
                                putExtra(Intent.EXTRA_TEXT, "See LUT Build • Android ${android.os.Build.VERSION.RELEASE}")
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Share Feedback")) }
                        }
                    }
                }
            }
        }
    }

    if (confirmDeleteAll) {
        Dialog(onDismissRequest = { confirmDeleteAll = false }) {
            StudioCard(cornerRadiusDp = 22.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
                BasicText("Delete All Projects?", style = SeeLutType.Title.copy(color = Color.White))
                BasicText("This removes all saved edits and project entries from See LUT.", style = SeeLutType.Body.copy(color = palette.labelSecondary))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(Capsule())
                            .background(Color.White.copy(alpha = 0.12f))
                            .clickable { confirmDeleteAll = false }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { BasicText("Cancel", style = SeeLutType.Callout.copy(color = Color.White)) }
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(Capsule())
                            .background(palette.destructive)
                            .clickable {
                                confirmDeleteAll = false
                                onDeleteAllProjects()
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) { BasicText("Delete", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
                }
            }
        }
    }

    if (showPlayCompliance) {
        PlayProtectComplianceDialog(
            glassConfig = glassConfig,
            colorAccurateMode = colorAccurateMode,
            onDismiss = { showPlayCompliance = false }
        )
    }

    if (showWhatsNew) {
        Dialog(onDismissRequest = { showWhatsNew = false }) {
            StudioCard(cornerRadiusDp = 24.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
                BasicText("What's New in See LUT", style = SeeLutType.Title.copy(color = Color.White))
                BasicText(
                    "• Full Clear Liquid Glass UI with prismatic edge dispersion & morphing capsules\n" +
                        "• Complete Color & Tone suite: CST, Dual Stacked LUTs, Color Wheels, Tone Wheels, 5 Curve modes, Color Grade, Color Ranges, Channel Mixer, Color Separation, Details, HSL & Color Luminance\n" +
                        "• Film Emulation suite: Film Look, Super 8 (18/24 fps), Film Density, Film Sat, DIR Couplers, Tetra Mix, Filmic Split, Bleach Bypass, 3-Strip Color, Foliage & Print Sim\n" +
                        "• Optical FX: Grain, Halation, Diffusion, Bloom, Gate Weave, Cinematic Frame, CRT, CA & Lens Distortion\n" +
                        "• Multi-layer Masks (Linear, Radial, Draw Brush, HSL Qualifier) + Live Scopes (Histogram, Parade, Waveform, Vectorscope) + Cube 33/64 export",
                    style = SeeLutType.Footnote.copy(color = palette.labelSecondary)
                )
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(Capsule())
                        .background(palette.accent)
                        .clickable { showWhatsNew = false }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { BasicText("Got It", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
            }
        }
    }
}

@Composable
private fun SettingsActionRow(label: String, onClick: () -> Unit) {
    val palette = LocalSeeLutColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        BasicText(label, style = SeeLutType.Body.copy(color = Color.White))
        Image(
            painter = painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            colorFilter = ColorFilter.tint(palette.labelTertiary),
            modifier = Modifier.size(16.dp)
        )
    }
}

@Composable
fun TextPromptDialog(
    title: String,
    initialValue: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val palette = LocalSeeLutColors.current
    var text by remember { mutableStateOf(initialValue) }
    Dialog(onDismissRequest = onDismiss) {
        StudioCard(cornerRadiusDp = 22.dp) {
            BasicText(title, style = SeeLutType.Title.copy(color = Color.White))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.08f))
                    .border(0.7.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(12.dp))
                    .padding(horizontal = 12.dp, vertical = 11.dp)
            ) {
                BasicTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    textStyle = SeeLutType.Body.copy(color = Color.White),
                    cursorBrush = SolidColor(palette.accent),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable(onClick = onDismiss)
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { BasicText("Cancel", style = SeeLutType.Callout.copy(color = Color.White)) }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(palette.accent)
                        .clickable { onConfirm(text.trim()) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) { BasicText(confirmLabel, style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold)) }
            }
        }
    }
}
