package com.yuno.update

import android.content.Intent
import android.net.Uri
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowForward
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.yuno.BuildConfig
import java.util.Locale

private val CrimsonAccent = Color(0xFFFF1F42)
private val AmoledDialogSurface = Color(0xFF0C0C10)
private val AmoledCardSurface = Color(0xFF15151C)

@Composable
fun UpdateDialog(
    state: UpdateUiState,
    onDismiss: () -> Unit,
) {
    val info: UpdateReleaseInfo? = when (state) {
        is UpdateUiState.Available -> state.info
        is UpdateUiState.Downloading -> state.info
        is UpdateUiState.Verifying -> state.info
        is UpdateUiState.Installing -> state.info
        is UpdateUiState.PermissionRequired -> state.info
        is UpdateUiState.Error -> state.info
        else -> null
    }
    if (info == null && state !is UpdateUiState.Error) return

    val context = LocalContext.current
    val isBusy = state is UpdateUiState.Downloading ||
        state is UpdateUiState.Verifying ||
        state is UpdateUiState.Installing

    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = !isBusy,
            dismissOnClickOutside = !isBusy,
        ),
    ) {
        Surface(
            modifier = Modifier
                .padding(horizontal = 20.dp, vertical = 24.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
                .animateContentSize(tween(220)),
            shape = RoundedCornerShape(24.dp),
            color = AmoledDialogSurface,
            tonalElevation = 0.dp,
            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
        ) {
            Column(
                modifier = Modifier.padding(22.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    GYTubeMarkBadge()
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when (state) {
                                is UpdateUiState.PermissionRequired -> "Permission Required"
                                is UpdateUiState.Error -> "Update Error"
                                is UpdateUiState.Installing -> "Installing Update"
                                is UpdateUiState.Verifying -> "Verifying Package"
                                is UpdateUiState.Downloading -> "Downloading Update"
                                else -> "Update Available"
                            },
                            color = Color.White,
                            fontSize = 19.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                        Text(
                            text = "GYTube Official Release",
                            color = Color.White.copy(alpha = 0.62f),
                            fontSize = 12.sp,
                        )
                    }
                }

                if (info != null) {
                    VersionTransitionBanner(info)
                    ChangelogPanel(info.body)
                }

                when (state) {
                    is UpdateUiState.Available -> {
                        Button(
                            onClick = { AppUpdater.startUpdate(context, state.info) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CrimsonAccent,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text(
                                text = "Update Now",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            TextButton(onClick = { AppUpdater.skipVersion(state.info.version) }) {
                                Text(
                                    text = "Skip this version",
                                    color = Color.White.copy(alpha = 0.64f),
                                    fontSize = 13.sp,
                                )
                            }
                            TextButton(onClick = onDismiss) {
                                Text(
                                    text = "Later",
                                    color = Color.White.copy(alpha = 0.88f),
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    is UpdateUiState.Downloading -> {
                        val animatedProgress by animateFloatAsState(
                            targetValue = state.progress.coerceIn(0f, 1f),
                            animationSpec = tween(110),
                            label = "updateDownloadProgress",
                        )
                        val pct = (animatedProgress * 100f).toInt().coerceIn(0, 100)
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AmoledCardSurface)
                                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "Downloading $pct%",
                                    color = Color.White,
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = formatTransferProgress(state.downloadedBytes, state.totalBytes),
                                    color = Color.White.copy(alpha = 0.68f),
                                    fontSize = 12.sp,
                                )
                            }
                            LinearProgressIndicator(
                                progress = { animatedProgress },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(7.dp)
                                    .clip(CircleShape),
                                color = CrimsonAccent,
                                trackColor = Color.White.copy(alpha = 0.14f),
                            )
                        }
                        OutlinedButton(
                            onClick = { AppUpdater.cancelDownload() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        ) {
                            Text("Cancel", color = Color.White, fontWeight = FontWeight.SemiBold)
                        }
                    }

                    is UpdateUiState.Verifying, is UpdateUiState.Installing -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AmoledCardSurface)
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = if (state is UpdateUiState.Verifying) {
                                    "Verifying APK integrity and signature…"
                                } else {
                                    "Starting Android installer…"
                                },
                                color = Color.White,
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                            )
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(6.dp)
                                    .clip(CircleShape),
                                color = CrimsonAccent,
                                trackColor = Color.White.copy(alpha = 0.14f),
                            )
                        }
                    }

                    is UpdateUiState.PermissionRequired -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(AmoledCardSurface)
                                .border(1.dp, CrimsonAccent.copy(alpha = 0.35f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Security,
                                contentDescription = null,
                                tint = CrimsonAccent,
                                modifier = Modifier.size(22.dp),
                            )
                            Text(
                                text = "Allow GYTube to install updates once. Installation will resume automatically when you return.",
                                color = Color.White.copy(alpha = 0.9f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        Button(
                            onClick = { AppUpdater.openInstallPermissionSettings(context) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = CrimsonAccent,
                                contentColor = Color.White,
                            ),
                        ) {
                            Text("Open Settings", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                        }
                        TextButton(
                            onClick = {
                                AppUpdater.cancelDownload()
                                onDismiss()
                            },
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Cancel", color = Color.White.copy(alpha = 0.72f))
                        }
                    }

                    is UpdateUiState.Error -> {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .background(Color(0xFF241116))
                                .border(1.dp, CrimsonAccent.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = CrimsonAccent,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = state.message,
                                color = Color.White.copy(alpha = 0.92f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            OutlinedButton(
                                onClick = {
                                    val url = state.info?.htmlUrl ?: UpdateConfig.REPO_HTML_URL
                                    runCatching {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                                        )
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                            ) {
                                Text("GitHub", color = Color.White, fontSize = 13.sp)
                            }
                            Button(
                                onClick = {
                                    val retryInfo = state.info
                                    if (retryInfo != null) {
                                        AppUpdater.startUpdate(context, retryInfo)
                                    } else {
                                        AppUpdater.checkManually()
                                    }
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(46.dp),
                                shape = RoundedCornerShape(14.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = CrimsonAccent,
                                    contentColor = Color.White,
                                ),
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold)
                            }
                        }
                        TextButton(
                            onClick = onDismiss,
                            modifier = Modifier.align(Alignment.End),
                        ) {
                            Text("Close", color = Color.White.copy(alpha = 0.72f))
                        }
                    }

                    else -> Unit
                }
            }
        }
    }
}

@Composable
private fun VersionTransitionBanner(info: UpdateReleaseInfo) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(AmoledCardSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Text(
                text = "v${BuildConfig.VERSION_NAME}",
                color = Color.White.copy(alpha = 0.65f),
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            Icon(
                imageVector = Icons.Rounded.ArrowForward,
                contentDescription = null,
                tint = CrimsonAccent,
                modifier = Modifier.size(15.dp),
            )
            Text(
                text = "v${info.version}",
                color = Color.White,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
            )
        }
        if (info.size > 0L) {
            Text(
                text = formatMegabytes(info.size),
                color = Color.White.copy(alpha = 0.68f),
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}

@Composable
private fun ChangelogPanel(rawBody: String) {
    val lines = remember(rawBody) { formatReleaseNotes(rawBody) }
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AmoledCardSurface)
            .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(14.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = "What's new",
            color = Color.White,
            fontSize = 13.sp,
            fontWeight = FontWeight.Bold,
        )
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 190.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            lines.forEach { line ->
                when (line) {
                    is NoteLine.Heading -> {
                        Text(
                            text = line.text,
                            color = CrimsonAccent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(top = 4.dp),
                        )
                    }
                    is NoteLine.Bullet -> {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.Top,
                        ) {
                            Box(
                                modifier = Modifier
                                    .padding(top = 7.dp)
                                    .size(5.dp)
                                    .clip(CircleShape)
                                    .background(CrimsonAccent),
                            )
                            Text(
                                text = line.text,
                                color = Color.White.copy(alpha = 0.86f),
                                fontSize = 13.sp,
                                lineHeight = 18.sp,
                            )
                        }
                    }
                    is NoteLine.Plain -> {
                        Text(
                            text = line.text,
                            color = Color.White.copy(alpha = 0.80f),
                            fontSize = 13.sp,
                            lineHeight = 18.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun GYTubeMarkBadge() {
    Canvas(
        modifier = Modifier
            .width(42.dp)
            .height(30.dp),
    ) {
        val w = size.width
        val h = size.height
        drawRoundRect(
            brush = Brush.linearGradient(
                colors = listOf(Color(0xFFFF2A55), Color(0xFFE60C35), Color(0xFFC90226)),
                start = Offset(0f, 0f),
                end = Offset(w, h),
            ),
            cornerRadius = CornerRadius(h * 0.30f, h * 0.30f),
        )
        val play = Path().apply {
            moveTo(w * 0.22f, h * 0.25f)
            lineTo(w * 0.54f, h * 0.50f)
            lineTo(w * 0.22f, h * 0.75f)
            close()
        }
        drawPath(play, color = Color.White)
        val barW = w * 0.085f
        val r = CornerRadius(barW * 0.5f, barW * 0.5f)
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.61f, h * 0.26f),
            size = Size(barW, h * 0.48f),
            cornerRadius = r,
        )
        drawRoundRect(
            color = Color.White,
            topLeft = Offset(w * 0.74f, h * 0.34f),
            size = Size(barW, h * 0.32f),
            cornerRadius = r,
        )
    }
}

private sealed interface NoteLine {
    data class Heading(val text: String) : NoteLine
    data class Bullet(val text: String) : NoteLine
    data class Plain(val text: String) : NoteLine
}

private fun formatReleaseNotes(rawBody: String): List<NoteLine> {
    if (rawBody.isBlank()) {
        return listOf(NoteLine.Plain("Bug fixes and performance improvements."))
    }
    val out = mutableListOf<NoteLine>()
    for (raw in rawBody.lineSequence()) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) continue
        if (trimmed == "---") break
        val cleaned = cleanMarkdown(trimmed)
        when {
            trimmed.startsWith("#") -> {
                val h = cleanMarkdown(trimmed.trimStart('#').trim())
                if (h.isNotBlank()) out += NoteLine.Heading(h)
            }
            trimmed.startsWith("- ") || trimmed.startsWith("* ") -> {
                val b = cleanMarkdown(trimmed.substring(2).trim())
                if (b.isNotBlank()) out += NoteLine.Bullet(b)
            }
            else -> if (cleaned.isNotBlank()) out += NoteLine.Plain(cleaned)
        }
    }
    return if (out.isEmpty()) listOf(NoteLine.Plain("Bug fixes and performance improvements.")) else out
}

private fun cleanMarkdown(text: String): String = text
    .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1")
    .replace(Regex("""\*\*(.+?)\*\*"""), "$1")
    .replace(Regex("""`([^`]+)`"""), "$1")

private fun formatMegabytes(bytes: Long): String =
    String.format(Locale.US, "%.1f MB", bytes.coerceAtLeast(0L) / 1_048_576.0)

private fun formatTransferProgress(downloadedBytes: Long, totalBytes: Long): String {
    val downMb = String.format(Locale.US, "%.1f", downloadedBytes.coerceAtLeast(0L) / 1_048_576.0)
    return if (totalBytes > 0L) {
        val totalMb = String.format(Locale.US, "%.1f MB", totalBytes / 1_048_576.0)
        "$downMb / $totalMb"
    } else {
        "$downMb MB"
    }
}
