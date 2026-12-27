package com.example.ui.components

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.example.game.model.MinimapCarDot
import com.example.game.track.MinimapPoint
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.DangerRed
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.FlameOrangeBright
import com.example.ui.theme.GlassDark
import com.example.ui.theme.GlassDarkStrong
import com.example.ui.theme.RacingGreen
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

fun slantShape(skewPx: Float): Shape = GenericShape { size, _ ->
    val s = skewPx.coerceIn(0f, size.width * 0.22f)
    moveTo(s, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width - s, size.height)
    lineTo(0f, size.height)
    close()
}

fun chamferShape(cutPx: Float): Shape = GenericShape { size, _ ->
    val c = cutPx.coerceIn(0f, minOf(size.width, size.height) * 0.35f)
    moveTo(c, 0f)
    lineTo(size.width, 0f)
    lineTo(size.width, size.height - c)
    lineTo(size.width - c, size.height)
    lineTo(0f, size.height)
    lineTo(0f, c)
    close()
}

fun leftBladeShape(topRatio: Float = 1f, bottomRatio: Float = 0.82f): Shape = GenericShape { size, _ ->
    moveTo(0f, 0f)
    lineTo(size.width * topRatio, 0f)
    lineTo(size.width * bottomRatio, size.height)
    lineTo(0f, size.height)
    close()
}

@Composable
fun rememberChamferShape(cut: Dp = 10.dp): Shape {
    val px = with(LocalDensity.current) { cut.toPx() }
    return androidx.compose.runtime.remember(px) { chamferShape(px) }
}

@Composable
fun rememberSlantShape(skew: Dp = 10.dp): Shape {
    val px = with(LocalDensity.current) { skew.toPx() }
    return androidx.compose.runtime.remember(px) { slantShape(px) }
}

@Composable
fun TarmacPanel(
    modifier: Modifier = Modifier,
    backgroundColor: Color = GlassDarkStrong,
    borderColor: Color = TarmacBorder,
    cut: Dp = 10.dp,
    content: @Composable () -> Unit
) {
    val shape = rememberChamferShape(cut)
    Surface(
        modifier = modifier
            .clip(shape)
            .border(1.dp, borderColor, shape),
        color = backgroundColor,
        contentColor = AsphaltWhite,
        shape = shape
    ) {
        content()
    }
}

@Composable
fun TarmacPrimaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    testTag: String? = null
) {
    val shape = rememberSlantShape(10.dp)
    val mod = if (testTag != null) modifier.testTag(testTag) else modifier
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = mod.height(48.dp),
        shape = shape,
        contentPadding = PaddingValues(horizontal = 22.dp, vertical = 10.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = FlameOrange,
            contentColor = TarmacDeep,
            disabledContainerColor = TarmacSurfaceHigh,
            disabledContentColor = SlateMuted
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text.uppercase(), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun TarmacSecondaryButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    enabled: Boolean = true,
    selected: Boolean = false,
    destructive: Boolean = false,
    horizontalPadding: Dp = 14.dp,
    testTag: String? = null
) {
    val shape = rememberSlantShape(8.dp)
    val mod = if (testTag != null) modifier.testTag(testTag) else modifier
    val borderColor = when {
        destructive && enabled -> DangerRed.copy(alpha = 0.85f)
        selected -> FlameOrange
        enabled -> TarmacBorder
        else -> TarmacSurfaceHigh
    }
    val container = when {
        destructive && enabled -> DangerRed.copy(alpha = 0.14f)
        selected -> FlameOrange.copy(alpha = 0.22f)
        else -> GlassDark
    }
    val contentTint = when {
        !enabled -> SlateMuted
        destructive -> DangerRed
        selected -> FlameOrangeBright
        else -> AsphaltWhite
    }
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = mod.height(48.dp),
        shape = shape,
        contentPadding = PaddingValues(horizontal = horizontalPadding, vertical = 10.dp),
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, borderColor),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = container,
            contentColor = if (destructive) DangerRed else AsphaltWhite,
            disabledContentColor = SlateMuted
        )
    ) {
        if (icon != null) {
            Icon(
                icon,
                contentDescription = null,
                tint = contentTint,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
        }
        Text(
            text = text.uppercase(),
            style = MaterialTheme.typography.labelLarge,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
fun ScreenTopHeader(
    title: String,
    credits: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    badgeText: String? = null,
    badgeColor: Color = AmberGold,
    backTestTag: String = "back_button"
) {
    val slant = rememberSlantShape(8.dp)
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TarmacPanel(cut = 7.dp, backgroundColor = GlassDarkStrong) {
                IconButton(
                    onClick = onBack,
                    modifier = Modifier.testTag(backTestTag)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "Back",
                        tint = AsphaltWhite
                    )
                }
            }
            Spacer(Modifier.width(12.dp))
            Text(
                text = title.uppercase(),
                style = MaterialTheme.typography.headlineLarge.copy(fontStyle = FontStyle.Italic),
                color = AsphaltWhite
            )
        }
        Box(
            modifier = Modifier
                .clip(slant)
                .background(GlassDarkStrong)
                .border(1.dp, TarmacBorder, slant)
                .padding(horizontal = 16.dp, vertical = 9.dp)
        ) {
            Text(
                text = badgeText ?: "$credits CR",
                style = MaterialTheme.typography.labelMedium,
                color = badgeColor
            )
        }
    }
}

@Composable
fun ColorSwatchChip(
    colorArgb: Int,
    selected: Boolean,
    contentDescription: String,
    onClick: () -> Unit,
    testTag: String
) {
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(34.dp)
            .clip(CircleShape)
            .background(Color(colorArgb))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) FlameOrange else TarmacBorder,
                shape = CircleShape
            )
            .testTag(testTag)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(AsphaltWhite)
                    .border(1.dp, TarmacDeep, CircleShape)
            )
        }
    }
}

@Composable
fun SegmentedLevelBar(
    level: Int,
    maxLevel: Int = 5,
    previewNext: Boolean = false,
    activeColor: Color = FlameOrange,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        for (i in 1..maxLevel) {
            val isFilled = i <= level
            val isPreview = previewNext && i == level + 1
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(7.dp)
                    .background(
                        when {
                            isFilled -> activeColor
                            isPreview -> RacingGreen.copy(alpha = 0.52f)
                            else -> TarmacDeep
                        }
                    )
                    .then(
                        if (isPreview) Modifier.border(1.dp, RacingGreen) else Modifier
                    )
            )
        }
    }
}

@Composable
fun TrackSilhouetteCanvas(
    points: List<MinimapPoint>,
    cars: List<MinimapCarDot> = emptyList(),
    modifier: Modifier = Modifier,
    trackColor: Color = AsphaltWhite.copy(alpha = 0.72f),
    accentStartColor: Color = FlameOrange
) {
    Canvas(modifier = modifier) {
        if (points.size < 2) return@Canvas
        val path = Path().apply {
            val first = points.first()
            moveTo(first.nx * size.width, first.nz * size.height)
            for (i in 1 until points.size) {
                val p = points[i]
                lineTo(p.nx * size.width, p.nz * size.height)
            }
            close()
        }
        drawPath(
            path = path,
            color = trackColor,
            style = Stroke(width = 6.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
        // Start/finish sector tick perpendicular to track heading
        val p0 = points.first()
        val p1 = points[1]
        val dx = (p1.nx - p0.nx) * size.width
        val dz = (p1.nz - p0.nz) * size.height
        val len = kotlin.math.sqrt(dx * dx + dz * dz).coerceAtLeast(0.001f)
        val nx = -dz / len
        val nz = dx / len
        val tickHalf = 6.dp.toPx()
        val sx = p0.nx * size.width
        val sz = p0.nz * size.height
        drawLine(
            color = accentStartColor,
            start = Offset(sx - nx * tickHalf, sz - nz * tickHalf),
            end = Offset(sx + nx * tickHalf, sz + nz * tickHalf),
            strokeWidth = 3.dp.toPx(),
            cap = StrokeCap.Square
        )
        // Live car dots (AI/remote first, local player on top)
        for (dot in cars.filter { !it.isLocalPlayer }) {
            drawCircle(
                color = Color(dot.colorArgb),
                radius = 4.dp.toPx(),
                center = Offset(dot.nx * size.width, dot.nz * size.height)
            )
        }
        cars.firstOrNull { it.isLocalPlayer }?.let { local ->
            val center = Offset(local.nx * size.width, local.nz * size.height)
            drawCircle(color = AsphaltWhite, radius = 6.5.dp.toPx(), center = center)
            drawCircle(color = FlameOrange, radius = 4.2.dp.toPx(), center = center)
        }
    }
}

@Composable
fun ElevationSparklineCanvas(
    elevations: List<Float>,
    lineColor: Color = RacingGreen,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        if (elevations.size < 2) return@Canvas
        val minY = elevations.minOrNull() ?: 0f
        val maxY = elevations.maxOrNull() ?: 1f
        val span = (maxY - minY).coerceAtLeast(0.5f)
        val padY = 3.dp.toPx()
        val usableH = (size.height - padY * 2f).coerceAtLeast(2f)

        val path = Path().apply {
            elevations.forEachIndexed { idx, yVal ->
                val x = (idx.toFloat() / (elevations.size - 1)) * size.width
                val norm = (yVal - minY) / span
                val y = padY + (1f - norm) * usableH
                if (idx == 0) moveTo(x, y) else lineTo(x, y)
            }
        }
        drawPath(
            path = path,
            color = lineColor,
            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
        )
    }
}

@Composable
fun StatRow(label: String, value: String, valueColor: Color = AsphaltWhite) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label.uppercase(), style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = valueColor)
    }
}

@Composable
fun TarmacConfirmDialog(
    title: String,
    body: String,
    confirmText: String,
    dismissText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    destructive: Boolean = false,
    confirmTestTag: String = "dialog_confirm_button",
    dismissTestTag: String = "dialog_dismiss_button"
) {
    BackHandler(onBack = onDismiss)
    val slant = rememberSlantShape(10.dp)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(TarmacDeep.copy(alpha = 0.72f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        TarmacPanel(
            modifier = Modifier
                .widthIn(min = 320.dp, max = 440.dp)
                .padding(horizontal = 24.dp)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                ),
            borderColor = if (destructive) DangerRed.copy(alpha = 0.8f) else FlameOrange,
            cut = 12.dp
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .width(4.dp)
                            .height(26.dp)
                            .background(if (destructive) DangerRed else FlameOrange)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = title.uppercase(),
                        style = MaterialTheme.typography.headlineMedium.copy(fontStyle = FontStyle.Italic),
                        color = AsphaltWhite
                    )
                }
                Text(
                    text = body,
                    style = MaterialTheme.typography.bodyMedium,
                    color = SlateMuted
                )
                Spacer(Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    TarmacSecondaryButton(
                        text = dismissText,
                        onClick = onDismiss,
                        modifier = Modifier.weight(1f),
                        testTag = dismissTestTag
                    )
                    Button(
                        onClick = onConfirm,
                        shape = slant,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .testTag(confirmTestTag),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (destructive) DangerRed else FlameOrange,
                            contentColor = if (destructive) AsphaltWhite else TarmacDeep
                        )
                    ) {
                        Text(
                            text = confirmText.uppercase(),
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
