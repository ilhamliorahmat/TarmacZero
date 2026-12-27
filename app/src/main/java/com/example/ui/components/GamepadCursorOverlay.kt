package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.game.input.CursorUiState
import com.example.ui.theme.AsphaltWhite
import com.example.ui.theme.FlameOrange
import com.example.ui.theme.GlassDarkStrong
import com.example.ui.theme.SlateMuted
import com.example.ui.theme.TarmacBorder
import com.example.ui.theme.TarmacDeep
import kotlinx.coroutines.flow.StateFlow

/**
 * Isolated 60 Hz overlay collecting cursorState locally so moving the controller pointer
 * never triggers recomposition of the root Compose tree or GLSurfaceView.
 */
@Composable
fun GamepadCursorOverlay(
    cursorStateFlow: StateFlow<CursorUiState>,
    modifier: Modifier = Modifier
) {
    val cursor by cursorStateFlow.collectAsStateWithLifecycle()
    if (!cursor.visible) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .zIndex(99f)
            .clearAndSetSemantics { }
    ) {
        // Subtle bottom-right legend while navigating with controller
        Row(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .navigationBarsPadding()
                .padding(end = 16.dp, bottom = 12.dp)
                .background(GlassDarkStrong, RoundedCornerShape(8.dp))
                .border(1.dp, TarmacBorder, RoundedCornerShape(8.dp))
                .padding(horizontal = 10.dp, vertical = 5.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CursorHintKey(key = "L-Stick", label = "Move")
            CursorHintKey(key = "A", label = "Select")
            CursorHintKey(key = "B", label = "Back")
            CursorHintKey(key = "R-Stick", label = "Scroll")
        }

        // Pointer reticle positioned purely on the render layer (zero relayout per frame)
        Canvas(
            modifier = Modifier
                .size(40.dp)
                .graphicsLayer {
                    translationX = cursor.x - 10.dp.toPx()
                    translationY = cursor.y - 8.dp.toPx()
                    val s = if (cursor.pressed) 0.88f else 1f
                    scaleX = s
                    scaleY = s
                }
        ) {
            val tip = Offset(10.dp.toPx(), 8.dp.toPx())
            val ringRadius = if (cursor.pressed) 9.dp.toPx() else 12.dp.toPx()

            drawCircle(
                color = if (cursor.pressed) FlameOrange else AsphaltWhite.copy(alpha = 0.85f),
                radius = ringRadius,
                center = tip,
                style = Stroke(width = if (cursor.pressed) 2.5.dp.toPx() else 1.5.dp.toPx())
            )
            if (cursor.pressed) {
                drawCircle(
                    color = FlameOrange.copy(alpha = 0.28f),
                    radius = ringRadius,
                    center = tip
                )
            }

            val arrow = Path().apply {
                moveTo(tip.x, tip.y)
                lineTo(tip.x + 17.dp.toPx(), tip.y + 8.dp.toPx())
                lineTo(tip.x + 10.dp.toPx(), tip.y + 11.dp.toPx())
                lineTo(tip.x + 6.dp.toPx(), tip.y + 18.dp.toPx())
                close()
            }
            drawPath(
                path = arrow,
                color = if (cursor.pressed) FlameOrange else AsphaltWhite
            )
            drawPath(
                path = arrow,
                color = TarmacDeep,
                style = Stroke(
                    width = 2.dp.toPx(),
                    join = StrokeJoin.Round,
                    cap = StrokeCap.Round
                )
            )
        }
    }
}

@Composable
private fun CursorHintKey(key: String, label: String) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = key,
            style = MaterialTheme.typography.labelSmall,
            color = FlameOrange
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = SlateMuted
        )
    }
}
