package com.seelut.app.ui.screens

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.seelut.app.compliance.PlayLicenseCompliance
import com.seelut.app.render.RenderJobRecord
import com.seelut.app.render.RenderJobStatus
import com.seelut.app.render.RenderQueueManager
import com.seelut.app.ui.glass.GlassConfig
import com.seelut.app.ui.glass.StudioCard
import com.seelut.app.ui.theme.LocalSeeLutColors
import com.seelut.app.ui.theme.SeeLutType
import kotlin.math.roundToInt

@Composable
fun FloatingRenderQueueHud(
    jobs: List<RenderJobRecord>,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = LocalSeeLutColors.current
    val active = jobs.firstOrNull { it.status == RenderJobStatus.RUNNING || it.status == RenderJobStatus.QUEUED }
    val recentDone = if (active == null) jobs.firstOrNull { it.status == RenderJobStatus.COMPLETED } else null
    val shown = active ?: recentDone ?: return

    val dotColor = when (shown.status) {
        RenderJobStatus.RUNNING -> palette.accent
        RenderJobStatus.QUEUED -> palette.brassAmber
        RenderJobStatus.COMPLETED -> palette.positive
        RenderJobStatus.FAILED -> palette.destructive
        RenderJobStatus.CANCELLED -> palette.labelTertiary
    }
    val labelText = when (shown.status) {
        RenderJobStatus.RUNNING -> "CLOUD RENDER ${(shown.progress * 100f).roundToInt()}% • ${shown.projectName}"
        RenderJobStatus.QUEUED -> "QUEUED • ${shown.projectName}"
        RenderJobStatus.COMPLETED -> "RENDER READY • ${shown.projectName}"
        else -> "${shown.status.name} • ${shown.projectName}"
    }

    Row(
        modifier = modifier
            .clip(Capsule())
            .background(Color.Black.copy(alpha = 0.78f))
            .border(0.8.dp, dotColor.copy(alpha = 0.75f), Capsule())
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Box(
            modifier = Modifier
                .size(7.dp)
                .clip(CircleShape)
                .background(dotColor)
        )
        BasicText(
            text = labelText,
            style = SeeLutType.MonoTelemetry.copy(color = Color.White, fontSize = 10.sp),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.widthIn(max = 220.dp)
        )
    }
}

@Composable
fun RenderQueueModalSheet(
    jobs: List<RenderJobRecord>,
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    val backdrop = rememberLayerBackdrop()

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = 0.55f))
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
                    .fillMaxHeight(0.75f)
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
                        BasicText("Local Cloud Render Queue", style = SeeLutType.Title.copy(color = Color.White))
                        BasicText(
                            "Foreground mediaProcessing worker — continues even if Recent Apps is cleared",
                            style = SeeLutType.Caption.copy(color = palette.labelTertiary)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (jobs.any { it.isTerminal }) {
                            BasicText(
                                "Clear",
                                style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.SemiBold),
                                modifier = Modifier
                                    .clip(Capsule())
                                    .background(palette.accent.copy(alpha = 0.16f))
                                    .clickable { RenderQueueManager.clearCompleted(context) }
                                    .padding(horizontal = 10.dp, vertical = 5.dp)
                            )
                        }
                        BasicText(
                            "Close",
                            style = SeeLutType.Caption.copy(color = Color.White),
                            modifier = Modifier
                                .clip(Capsule())
                                .background(Color.White.copy(alpha = 0.12f))
                                .clickable(onClick = onDismiss)
                                .padding(horizontal = 10.dp, vertical = 5.dp)
                        )
                    }
                }

                if (jobs.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f),
                        contentAlignment = Alignment.Center
                    ) {
                        BasicText(
                            "No background render jobs yet. Start a Video or Photo render from Export.",
                            style = SeeLutType.Body.copy(color = palette.labelSecondary)
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        jobs.forEach { job ->
                            val badgeColor = when (job.status) {
                                RenderJobStatus.RUNNING -> palette.accent
                                RenderJobStatus.QUEUED -> palette.brassAmber
                                RenderJobStatus.COMPLETED -> palette.positive
                                RenderJobStatus.FAILED -> palette.destructive
                                RenderJobStatus.CANCELLED -> palette.labelTertiary
                            }
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color.White.copy(alpha = 0.06f))
                                    .border(0.7.dp, badgeColor.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    BasicText(
                                        "${job.projectName} • ${job.kind.label}",
                                        style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f).padding(end = 8.dp)
                                    )
                                    Box(
                                        modifier = Modifier
                                            .clip(Capsule())
                                            .background(badgeColor.copy(alpha = 0.22f))
                                            .padding(horizontal = 8.dp, vertical = 3.dp)
                                    ) {
                                        BasicText(
                                            job.status.name,
                                            style = SeeLutType.MonoTelemetry.copy(color = badgeColor, fontSize = 9.sp)
                                        )
                                    }
                                }

                                if (job.status == RenderJobStatus.RUNNING || job.status == RenderJobStatus.QUEUED) {
                                    Box(
                                        Modifier
                                            .fillMaxWidth()
                                            .height(6.dp)
                                            .clip(Capsule())
                                            .background(Color.White.copy(alpha = 0.14f))
                                    ) {
                                        Box(
                                            Modifier
                                                .fillMaxHeight()
                                                .fillMaxWidth(job.progress.coerceIn(0.03f, 1f))
                                                .clip(Capsule())
                                                .background(badgeColor)
                                        )
                                    }
                                }

                                BasicText(
                                    job.detail,
                                    style = SeeLutType.Caption.copy(color = palette.labelSecondary)
                                )

                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!job.isTerminal) {
                                        Box(
                                            Modifier
                                                .clip(Capsule())
                                                .background(palette.destructive.copy(alpha = 0.2f))
                                                .clickable { RenderQueueManager.requestCancel(context, job.id) }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            BasicText("Cancel", style = SeeLutType.Caption.copy(color = palette.destructive, fontWeight = FontWeight.SemiBold))
                                        }
                                    }
                                    if (job.status == RenderJobStatus.FAILED || job.status == RenderJobStatus.CANCELLED) {
                                        Box(
                                            Modifier
                                                .clip(Capsule())
                                                .background(palette.accent.copy(alpha = 0.22f))
                                                .clickable { RenderQueueManager.retryJob(context, job.id) }
                                                .padding(horizontal = 10.dp, vertical = 5.dp)
                                        ) {
                                            BasicText("Retry", style = SeeLutType.Caption.copy(color = palette.accent, fontWeight = FontWeight.SemiBold))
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
}

@Composable
fun PlayProtectComplianceDialog(
    glassConfig: GlassConfig,
    colorAccurateMode: Boolean,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val palette = LocalSeeLutColors.current
    @Suppress("DEPRECATION")
    val clipboard = LocalClipboardManager.current
    val report = remember(context) { PlayLicenseCompliance.inspect(context) }

    Dialog(onDismissRequest = onDismiss) {
        StudioCard(cornerRadiusDp = 24.dp, config = glassConfig, colorAccurateMode = colorAccurateMode) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                BasicText("License & Play Protect", style = SeeLutType.Title.copy(color = Color.White))
                Box(
                    Modifier
                        .clip(Capsule())
                        .background((if (report.isBuildHygieneClean) palette.positive else palette.brassAmber).copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                ) {
                    BasicText(
                        if (report.isBuildHygieneClean) "RELEASE CLEAN" else "DEBUG BUILD",
                        style = SeeLutType.MonoTelemetry.copy(
                            color = if (report.isBuildHygieneClean) palette.positive else palette.brassAmber,
                            fontSize = 9.sp
                        )
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ComplianceRow("License", "${report.licenseName} • SeeLUT Studio")
                ComplianceRow("Build Mode", if (report.isReleaseBuild) "Release (R8 Minified, Debuggable=OFF)" else "Debug APK (Use Release APK for daily install)")
                ComplianceRow("Signing Scheme", report.signingSchemeSummary)
                ComplianceRow("Signer Subject", report.signingCertSubject)
                ComplianceRow("SHA-256 Cert", report.sha256Fingerprint)
                ComplianceRow("Network Socket", if (report.declaresInternetPermission) "Localhost MCP (127.0.0.1 · Token-Gated)" else "None (100% Offline Privacy)")
                ComplianceRow("Broad Storage", if (report.declaresStoragePermissions) "Declared" else "None (Scoped Photo Picker)")
                ComplianceRow("Local Render FGS", if (report.foregroundMediaProcessingDeclared) "Active (mediaProcessing + Notif)" else "Not Declared")
                ComplianceRow("Notifications", if (report.notificationsEnabled) "Allowed" else "Blocked (Enable in Android Settings)")
                ComplianceRow("Play Store Source", if (report.isPlayStoreInstalled) "Verified Play Store" else "Direct Sideload")

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(palette.brassAmber.copy(alpha = 0.12f))
                        .border(0.6.dp, palette.brassAmber.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                        .padding(10.dp)
                ) {
                    BasicText(
                        "Play Protect Note: Sideloaded APKs show Android's standard unverified-developer scan prompt until published via your Google Play Console Developer account (Play App Signing + LVL License Key).",
                        style = SeeLutType.Caption.copy(color = Color.White.copy(alpha = 0.86f))
                    )
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(Color.White.copy(alpha = 0.12f))
                        .clickable {
                            clipboard.setText(AnnotatedString(report.toShareableSummary()))
                            Toast.makeText(context, "SHA-256 & Compliance Report copied", Toast.LENGTH_SHORT).show()
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("Copy Report", style = SeeLutType.Callout.copy(color = Color.White))
                }
                Box(
                    Modifier
                        .weight(1f)
                        .clip(Capsule())
                        .background(palette.accent)
                        .clickable {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "SeeLUT APK License & Integrity Report")
                                putExtra(Intent.EXTRA_TEXT, report.toShareableSummary())
                            }
                            runCatching { context.startActivity(Intent.createChooser(share, "Export License Report")) }
                        }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    BasicText("Share Cert", style = SeeLutType.Callout.copy(color = Color.White, fontWeight = FontWeight.SemiBold))
                }
            }
        }
    }
}

@Composable
private fun ComplianceRow(title: String, value: String) {
    val palette = LocalSeeLutColors.current
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.05f))
            .padding(horizontal = 10.dp, vertical = 7.dp)
    ) {
        BasicText(title, style = SeeLutType.Caption.copy(color = palette.labelTertiary))
        BasicText(value, style = SeeLutType.Footnote.copy(color = Color.White))
    }
}
