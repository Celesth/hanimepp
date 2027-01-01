package moe.hanimepp

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp

/** Small clock/timestamp glyph drawn with Canvas so no extended icon pack is needed. */
@Composable
fun ClockGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.10f
        val radius = size.minDimension * 0.42f
        val center = Offset(size.width / 2f, size.height / 2f)
        drawCircle(
            color = color,
            radius = radius,
            center = center,
            style = Stroke(width = stroke),
        )
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x, center.y - radius * 0.55f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = center,
            end = Offset(center.x + radius * 0.42f, center.y + radius * 0.22f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

@Composable
fun BookmarkGlyph(
    filled: Boolean,
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val path = Path().apply {
            moveTo(w * 0.22f, h * 0.12f)
            lineTo(w * 0.78f, h * 0.12f)
            lineTo(w * 0.78f, h * 0.88f)
            lineTo(w * 0.50f, h * 0.68f)
            lineTo(w * 0.22f, h * 0.88f)
            close()
        }
        if (filled) {
            drawPath(path, color = color)
        } else {
            drawPath(
                path = path,
                color = color,
                style = Stroke(width = size.minDimension * 0.10f, cap = StrokeCap.Round),
            )
        }
    }
}

@Composable
fun DownloadGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.10f
        val cx = size.width / 2f
        drawLine(
            color = color,
            start = Offset(cx, size.height * 0.12f),
            end = Offset(cx, size.height * 0.66f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        val arrow = Path().apply {
            moveTo(cx - size.width * 0.22f, size.height * 0.48f)
            lineTo(cx, size.height * 0.70f)
            lineTo(cx + size.width * 0.22f, size.height * 0.48f)
        }
        drawPath(arrow, color = color, style = Stroke(width = stroke, cap = StrokeCap.Round))
        drawLine(
            color = color,
            start = Offset(size.width * 0.18f, size.height * 0.86f),
            end = Offset(size.width * 0.82f, size.height * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}

/** Compact timestamp chip used by clip rows and the player episode capsule. */
@Composable
fun TimestampCapsule(
    timestampMs: Long,
    modifier: Modifier = Modifier,
    container: Color = Color.White.copy(alpha = 0.16f),
    content: Color = Color.White,
    suffix: String? = null,
) {
    Row(
        modifier = modifier
            .clip(RoundedCornerShape(999.dp))
            .background(container)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ClockGlyph(modifier = Modifier.size(13.dp), color = content)
        Spacer(Modifier.width(5.dp))
        Text(
            text = buildString {
                append(formatTime(timestampMs))
                if (!suffix.isNullOrBlank()) {
                    append(" · ")
                    append(suffix)
                }
            },
            style = MaterialTheme.typography.labelSmall,
            color = content,
            maxLines = 1,
        )
    }
}

/** Share glyph (three connected nodes) used by player and series actions. */
@Composable
fun ShareGlyph(
    modifier: Modifier = Modifier,
    color: Color = Color.White,
) {
    Canvas(modifier = modifier) {
        val stroke = size.minDimension * 0.09f
        val left = Offset(size.width * 0.24f, size.height * 0.50f)
        val topRight = Offset(size.width * 0.76f, size.height * 0.22f)
        val bottomRight = Offset(size.width * 0.76f, size.height * 0.78f)
        drawLine(color, left, topRight, strokeWidth = stroke, cap = StrokeCap.Round)
        drawLine(color, left, bottomRight, strokeWidth = stroke, cap = StrokeCap.Round)
        drawCircle(color, radius = size.minDimension * 0.13f, center = left)
        drawCircle(color, radius = size.minDimension * 0.13f, center = topRight)
        drawCircle(color, radius = size.minDimension * 0.13f, center = bottomRight)
    }
}
