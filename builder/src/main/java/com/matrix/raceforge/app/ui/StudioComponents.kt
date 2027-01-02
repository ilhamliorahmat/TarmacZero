package com.matrix.raceforge.app.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.matrix.raceforge.app.ui.theme.AmberGold
import com.matrix.raceforge.app.ui.theme.AsphaltWhite
import com.matrix.raceforge.app.ui.theme.DangerRed
import com.matrix.raceforge.app.ui.theme.FlameOrange
import com.matrix.raceforge.app.ui.theme.InfoCyan
import com.matrix.raceforge.app.ui.theme.RacingGreen
import com.matrix.raceforge.app.ui.theme.SlateMuted
import com.matrix.raceforge.app.ui.theme.TarmacBorder
import com.matrix.raceforge.app.ui.theme.TarmacDeep
import com.matrix.raceforge.app.ui.theme.TarmacSurface
import com.matrix.raceforge.app.ui.theme.TarmacSurfaceHigh
import com.matrix.raceforge.core.model.MrfIssueSeverity
import com.matrix.raceforge.core.model.MrfTexture
import com.matrix.raceforge.core.model.MrfValidationReport
import java.nio.ByteBuffer

@Composable
fun StudioCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TarmacSurface)
            .border(1.dp, TarmacBorder, RoundedCornerShape(8.dp))
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = title.uppercase(),
            style = MaterialTheme.typography.labelSmall,
            color = AmberGold
        )
        content()
    }
}

@Composable
fun StudioPrimaryButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    Button(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(6.dp),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag),
        colors = ButtonDefaults.buttonColors(
            containerColor = FlameOrange,
            contentColor = TarmacDeep,
            disabledContainerColor = TarmacSurfaceHigh,
            disabledContentColor = SlateMuted
        )
    ) {
        Text(text = text.uppercase(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StudioSecondaryButton(
    text: String,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    enabled: Boolean = true
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, TarmacBorder),
        modifier = modifier
            .heightIn(min = 48.dp)
            .testTag(testTag),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = TarmacSurfaceHigh,
            contentColor = AsphaltWhite
        )
    ) {
        Text(text = text.uppercase(), style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun StudioChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier
) {
    val bg = if (selected) FlameOrange else TarmacSurfaceHigh
    val fg = if (selected) TarmacDeep else AsphaltWhite
    val border = if (selected) FlameOrange else TarmacBorder
    Box(
        modifier = modifier
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(bg)
            .border(1.dp, border, RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg, maxLines = 1)
    }
}

@Composable
fun StudioSliderRow(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    onFinish: () -> Unit = {}
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            Text(text = valueText, style = MaterialTheme.typography.labelMedium, color = FlameOrange)
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            onValueChangeFinished = onFinish,
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = FlameOrange,
                activeTrackColor = FlameOrange,
                inactiveTrackColor = TarmacSurfaceHigh
            )
        )
    }
}

@Composable
fun ValidationReportCard(report: MrfValidationReport?) {
    StudioCard(title = "CPU Validation Report") {
        if (report == null) {
            Text("No asset analyzed yet.", style = MaterialTheme.typography.bodyMedium, color = SlateMuted)
            return@StudioCard
        }
        val statusColor = when {
            report.hasErrors -> DangerRed
            report.hasWarnings -> AmberGold
            else -> RacingGreen
        }
        val statusLabel = when {
            report.hasErrors -> "FAILED (${report.issues.count { it.severity == MrfIssueSeverity.ERROR }} error)"
            report.hasWarnings -> "PASS WITH WARNINGS"
            else -> "VERIFIED WATERTIGHT"
        }
        Text(text = statusLabel, style = MaterialTheme.typography.labelLarge, color = statusColor)
        Text(
            text = "Verts: ${report.stats.vertexCount}  Tris: ${report.stats.triangleCount}  LODs: ${report.stats.lodCount}  CPU: ${report.stats.analyzedOnCpuMs} ms",
            style = MaterialTheme.typography.labelMedium,
            color = AsphaltWhite
        )
        if (report.stats.maxSlopeDeg > 0f) {
            Text(
                text = "Max slope delta: ${String.format("%.1f", report.stats.maxSlopeDeg)} deg",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
        if (report.stats.openEdges > 0 || report.stats.nonManifoldEdges > 0) {
            Text(
                text = "Open edges: ${report.stats.openEdges}  Non-manifold: ${report.stats.nonManifoldEdges}",
                style = MaterialTheme.typography.labelSmall,
                color = SlateMuted
            )
        }
        report.issues.take(5).forEach { issue ->
            val col: Color = when (issue.severity) {
                MrfIssueSeverity.ERROR -> DangerRed
                MrfIssueSeverity.WARNING -> AmberGold
                MrfIssueSeverity.INFO -> InfoCyan
            }
            Text(
                text = "[${issue.severity.name}] ${issue.message}",
                style = MaterialTheme.typography.labelSmall,
                color = col
            )
        }
    }
}

@Composable
fun TexturePreviewTile(texture: MrfTexture?, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        val bmp = remember(texture) {
            if (texture == null || !texture.isValid()) null
            else Bitmap.createBitmap(texture.width, texture.height, Bitmap.Config.ARGB_8888).apply {
                copyPixelsFromBuffer(ByteBuffer.wrap(texture.rgbaBytes))
            }
        }
        Box(
            modifier = Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(6.dp))
                .background(TarmacSurfaceHigh)
                .border(1.dp, TarmacBorder, RoundedCornerShape(6.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp.asImageBitmap(),
                    contentDescription = label,
                    contentScale = ContentScale.Crop,
                    filterQuality = FilterQuality.None,
                    modifier = Modifier.size(104.dp)
                )
            } else {
                Text("EMPTY", style = MaterialTheme.typography.labelSmall, color = SlateMuted)
            }
        }
        Text(text = label, style = MaterialTheme.typography.labelSmall, color = SlateMuted, maxLines = 1)
    }
}

@Composable
fun GpuTelemetryPill(
    telemetry: com.matrix.raceforge.core.gpu.GpuTelemetry,
    modifier: Modifier = Modifier
) {
    val caps = telemetry.capabilities
    val fpsColor = when {
        telemetry.fps >= 50 -> RacingGreen
        telemetry.fps >= 30 -> AmberGold
        else -> DangerRed
    }
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(6.dp))
            .background(TarmacDeep.copy(alpha = 0.84f))
            .border(1.dp, TarmacBorder, RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 5.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = caps.tierLabel,
                style = MaterialTheme.typography.labelSmall,
                color = if (caps.hasGles31Compute) InfoCyan else AmberGold,
                maxLines = 1
            )
            Text(
                text = if (telemetry.fps > 0) "${telemetry.fps} FPS (${String.format("%.1f", telemetry.frameTimeMs)} ms)" else "-- FPS",
                style = MaterialTheme.typography.labelSmall,
                color = fpsColor,
                maxLines = 1
            )
        }
        Text(
            text = "DC ${telemetry.drawCalls}  Tris ${telemetry.triangles}  Inst ${telemetry.instances}  VRAM ${telemetry.vramMbText}",
            style = MaterialTheme.typography.labelSmall,
            color = AsphaltWhite,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        val shadText = if (telemetry.shadowRes > 0) "${telemetry.shadowRes}px" else "Off"
        val msaaText = if (telemetry.activeMsaa > 0) "${telemetry.activeMsaa}x" else "Off"
        val computeText = if (telemetry.computeActive) {
            "CS ${String.format("%.2f", telemetry.computeDispatchMs)} ms"
        } else {
            "CS off"
        }
        Text(
            text = "Shad $shadText  MSAA $msaaText  ${telemetry.renderWidthPx}x${telemetry.renderHeightPx}  $computeText",
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}


@Composable
fun CompatModeBadge(
    isLegacy: Boolean,
    label: String,
    modifier: Modifier = Modifier
) {
    val accent = if (isLegacy) AmberGold else RacingGreen
    Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        color = accent,
        maxLines = 1,
        modifier = modifier
            .clip(RoundedCornerShape(4.dp))
            .background(accent.copy(alpha = 0.14f))
            .border(1.dp, accent.copy(alpha = 0.6f), RoundedCornerShape(4.dp))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}


