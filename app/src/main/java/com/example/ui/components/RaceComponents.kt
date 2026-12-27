package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.example.game.model.MinimapCarDot
import com.example.game.track.MinimapPoint
import com.example.ui.theme.AmberGold
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDark
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import com.example.ui.theme.TarmacSurfaceHigh

@Composable
fun TarmacPanel(
    modifier: Modifier = Modifier,
    backgroundColor: Color = GlassDark,
    borderColor: Color = TarmacBorder,
    content: @Composable () -> Unit
) {
    Surface(
        modifier = modifier
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, borderColor, RoundedCornerShape(10.dp)),
        color = backgroundColor,
        contentColor = AsphaltWhite,
        shape = RoundedCornerShape(10.dp)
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
    val mod = if (testTag != null) modifier.testTag(testTag) else modifier
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = mod.height(48.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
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
    testTag: String? = null
) {
    val mod = if (testTag != null) modifier.testTag(testTag) else modifier
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = mod.height(48.dp),
        shape = RoundedCornerShape(8.dp),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
        border = androidx.compose.foundation.BorderStroke(
            1.dp,
            if (enabled) TarmacBorder else TarmacSurfaceHigh
        ),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = GlassDark,
            contentColor = AsphaltWhite,
            disabledContentColor = SlateMuted
        )
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text = text.uppercase(), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
fun ScreenTopHeader(
    title: String,
    credits: Int,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    backTestTag: String = "back_button"
) {
    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TarmacPanel {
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
                style = MaterialTheme.typography.headlineLarge,
                color = AsphaltWhite
            )
        }
        TarmacPanel {
            Text(
                text = "$credits CR",
                style = MaterialTheme.typography.labelMedium,
                color = AmberGold,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp)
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
            .size(38.dp)
            .clip(CircleShape)
            .background(Color(colorArgb))
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) AsphaltWhite else TarmacBorder,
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
                    .background(TarmacDeep)
                    .border(1.dp, AsphaltWhite, CircleShape)
            )
        }
    }
}

@Composable
fun SegmentedLevelBar(
    level: Int,
    maxLevel: Int = 5,
    activeColor: Color = FlameOrange,
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        for (i in 1..maxLevel) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(8.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(if (i <= level) activeColor else TarmacSurfaceHigh)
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
        // Start marker
        val start = points.first()
        drawCircle(
            color = accentStartColor,
            radius = 4.dp.toPx(),
            center = Offset(start.nx * size.width, start.nz * size.height)
        )
        // Live car dots (remote/AI first, local player on top)
        for (dot in cars.filter { !it.isLocalPlayer }) {
            drawCircle(
                color = Color(dot.colorArgb),
                radius = 4.2.dp.toPx(),
                center = Offset(dot.nx * size.width, dot.nz * size.height)
            )
        }
        cars.firstOrNull { it.isLocalPlayer }?.let { local ->
            val center = Offset(local.nx * size.width, local.nz * size.height)
            drawCircle(color = AsphaltWhite, radius = 6.5.dp.toPx(), center = center)
            drawCircle(color = FlameOrange, radius = 4.5.dp.toPx(), center = center)
        }
    }
}

@Composable
fun StatRow(label: String, value: String, valueColor: Color = AsphaltWhite) {
    Column(horizontalAlignment = Alignment.Start) {
        Text(text = label.uppercase(), style = MaterialTheme.typography.labelSmall, color = SlateMuted)
        Text(text = value, style = MaterialTheme.typography.labelMedium, color = valueColor)
    }
}
