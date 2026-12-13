package com.seelut.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalLocale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.kyant.backdrop.backdrops.layerBackdrop
import com.kyant.backdrop.backdrops.rememberLayerBackdrop
import com.seelut.app.R
import com.seelut.app.project.SavedProject
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.LiquidGlassCircleButton
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import java.text.SimpleDateFormat
import java.util.Date

@Composable
fun HomeScreen(
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    reduceMotion: Boolean,
    projects: List<SavedProject>,
    onPickPhoto: () -> Unit,
    onPickVideo: () -> Unit,
    onOpenSamplePhoto: () -> Unit,
    onOpenSampleVideo: () -> Unit,
    onOpenGlassSettings: () -> Unit,
    onToggleColorAccurate: () -> Unit,
    onOpenProject: (SavedProject) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    // Isolated backdrop strictly on the wallpaper box behind the LazyColumn (never wrapping LiquidGlassCircleButtons)
    val homeBackdrop = rememberLayerBackdrop()

    Box(modifier = modifier.fillMaxSize()) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .layerBackdrop(homeBackdrop)
        ) {
            if (!colorAccurateMode) {
                Image(
                    painter = painterResource(R.drawable.sample_scene),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            Brush.verticalGradient(
                                0f to Color(0xFF0A0A0C).copy(alpha = 0.62f),
                                0.42f to Color(0xFF0A0A0C).copy(alpha = 0.25f),
                                1f to Color(0xFF0A0A0C).copy(alpha = 0.88f)
                            )
                        )
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(palette.baseBackground)
                )
            }
        }

        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Image(
                        painter = painterResource(R.drawable.seelut_logo),
                        contentDescription = "Logo See LUT",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(0.5.dp, Color.White.copy(alpha = 0.28f), RoundedCornerShape(14.dp))
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        BasicText(
                            text = "See LUT",
                            style = SeeLutType.LargeTitle.copy(color = Color.White)
                        )
                        BasicText(
                            text = "Foto, Video, Color Wheels & Masking",
                            style = SeeLutType.Footnote.copy(color = Color.White.copy(alpha = 0.78f))
                        )
                    }
                }
            }

            item {
                // Hero row of circular Clear Glass controls (sibling of homeBackdrop)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    LiquidGlassCircleButton(
                        iconRes = R.drawable.ic_add,
                        label = "Foto",
                        backdrop = homeBackdrop,
                        config = glassConfig,
                        onClick = onPickPhoto,
                        sizeDp = 76.dp,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        isAccent = true
                    )
                    LiquidGlassCircleButton(
                        iconRes = R.drawable.ic_video,
                        label = "Video",
                        backdrop = homeBackdrop,
                        config = glassConfig,
                        onClick = onPickVideo,
                        sizeDp = 76.dp,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )
                    LiquidGlassCircleButton(
                        iconRes = R.drawable.ic_glass,
                        label = "Kaca",
                        backdrop = homeBackdrop,
                        config = glassConfig,
                        onClick = onOpenGlassSettings,
                        sizeDp = 76.dp,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion
                    )
                    LiquidGlassCircleButton(
                        iconRes = R.drawable.ic_eye,
                        label = if (colorAccurateMode) "Akurat" else "Netral",
                        backdrop = homeBackdrop,
                        config = glassConfig,
                        onClick = onToggleColorAccurate,
                        sizeDp = 76.dp,
                        colorAccurateMode = colorAccurateMode,
                        reduceMotion = reduceMotion,
                        isAccent = colorAccurateMode
                    )
                }
            }

            item {
                StudioCard(modifier = Modifier.fillMaxWidth()) {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        BasicText(
                            text = "Pipeline Warna & Masking (Tanpa AI)",
                            style = SeeLutType.Headline.copy(color = palette.labelPrimary)
                        )
                        BasicText(
                            text = "OpenGL ES 3.0 & C++ NDK. Mendukung Color Wheels (Lift/Gamma/Gain/Offset), Kurva, 8-band HSL, LUT .cube/.3dl/.look/Hald, serta Video Grading & Masking.",
                            style = SeeLutType.Footnote.copy(color = palette.labelSecondary)
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.secondarySurface)
                                    .clickable(onClick = onOpenSamplePhoto),
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText(
                                    text = "Sampel Foto",
                                    style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(palette.secondarySurface)
                                    .clickable(onClick = onOpenSampleVideo),
                                contentAlignment = Alignment.Center
                            ) {
                                BasicText(
                                    text = "Sampel Video",
                                    style = SeeLutType.Caption.copy(color = Color.White, fontWeight = FontWeight.SemiBold)
                                )
                            }
                        }
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.secondarySurface)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                BasicText(
                                    text = "Preset: ${glassConfig.preset.label}",
                                    style = SeeLutType.Caption.copy(color = palette.labelPrimary)
                                )
                            }
                            Box(
                                modifier = Modifier
                                    .clip(CircleShape)
                                    .background(palette.secondarySurface)
                                    .padding(horizontal = 10.dp, vertical = 4.dp)
                            ) {
                                BasicText(
                                    text = if (colorAccurateMode) "Mode Akurat Aktif" else "Mode Studio",
                                    style = SeeLutType.Caption.copy(color = palette.labelPrimary)
                                )
                            }
                        }
                    }
                }
            }

            if (projects.isNotEmpty()) {
                item {
                    BasicText(
                        text = "Proyek tersimpan",
                        style = SeeLutType.Headline.copy(color = Color.White),
                        modifier = Modifier.padding(top = 4.dp)
                    )
                }
                items(projects, key = { it.id }) { project ->
                    StudioCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onOpenProject(project) }
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                BasicText(
                                    text = project.name,
                                    style = SeeLutType.Callout.copy(
                                        color = palette.labelPrimary,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                )
                                val platformLocale = LocalLocale.current.platformLocale
                                val dateStr = SimpleDateFormat("dd MMM HH:mm", platformLocale)
                                    .format(Date(project.updatedAtMillis))
                                val lutText = project.grade.lutName?.let { " · LUT: $it" } ?: ""
                                BasicText(
                                    text = "Diubah $dateStr$lutText",
                                    style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                                )
                            }
                            Image(
                                painter = painterResource(R.drawable.ic_photo),
                                contentDescription = "Buka proyek",
                                colorFilter = ColorFilter.tint(palette.accent),
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                }
            }

            item { Spacer(Modifier.height(12.dp)) }
        }
    }
}
