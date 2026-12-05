package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OctaveAmber
import com.example.ui.theme.OctaveEmerald
import com.example.ui.theme.OctaveNavy800
import com.example.ui.theme.OctaveRose
import com.example.ui.theme.OctaveSky
import com.example.ui.theme.OctaveViolet600

data class BarDatum(
    val label: String,
    val value: Float,
    val color: Color = OctaveNavy800
)

data class DonutSegment(
    val label: String,
    val value: Float,
    val color: Color
)

@Composable
fun VerticalBarChartCard(
    title: String,
    subtitle: String,
    data: List<BarDatum>,
    emptyMessage: String = "No database records for this period yet.",
    modifier: Modifier = Modifier
) {
    OctaveCard(modifier = modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(16.dp))
        val maxVal = data.maxOfOrNull { it.value } ?: 0f
        if (data.isEmpty() || maxVal <= 0f) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = emptyMessage,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            val gridColor = MaterialTheme.colorScheme.outlineVariant
            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(140.dp)
            ) {
                val count = data.size
                val slotW = size.width / count.coerceAtLeast(1)
                val barW = (slotW * 0.48f).coerceAtMost(42.dp.toPx())
                // Horizontal subtle guidelines
                for (i in 0..3) {
                    val y = size.height * (i / 3f)
                    drawLine(
                        color = gridColor,
                        start = Offset(0f, y),
                        end = Offset(size.width, y),
                        strokeWidth = 1.dp.toPx()
                    )
                }
                data.forEachIndexed { idx, item ->
                    val ratio = (item.value / maxVal).coerceIn(0f, 1f)
                    val barH = (size.height - 8.dp.toPx()) * ratio
                    val x = idx * slotW + (slotW - barW) / 2f
                    val y = size.height - barH
                    drawRoundRect(
                        color = item.color,
                        topLeft = Offset(x, y),
                        size = Size(barW, barH.coerceAtLeast(4.dp.toPx())),
                        cornerRadius = CornerRadius(6.dp.toPx(), 6.dp.toPx())
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth()) {
                data.forEach { item ->
                    Column(
                        modifier = Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            text = item.value.toInt().toString(),
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = item.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun HorizontalBarChartCard(
    title: String,
    subtitle: String,
    data: List<BarDatum>,
    emptyMessage: String = "No database records available yet.",
    modifier: Modifier = Modifier
) {
    OctaveCard(modifier = modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))
        val maxVal = data.maxOfOrNull { it.value } ?: 0f
        if (data.isEmpty() || maxVal <= 0f) {
            Text(
                text = emptyMessage,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 12.dp)
            )
        } else {
            val track = MaterialTheme.colorScheme.surfaceVariant
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                data.take(6).forEach { item ->
                    val frac = (item.value / maxVal).coerceIn(0f, 1f)
                    Column {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(
                                text = item.label,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = item.value.toInt().toString(),
                                style = MaterialTheme.typography.labelMedium.copy(fontFamily = JetBrainsMonoFontFamily),
                                color = item.color
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(9.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .background(track)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth(frac.coerceAtLeast(0.04f))
                                    .height(9.dp)
                                    .clip(RoundedCornerShape(999.dp))
                                    .background(item.color)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun DonutBreakdownCard(
    title: String,
    subtitle: String,
    segments: List<DonutSegment>,
    centerLabel: String,
    modifier: Modifier = Modifier
) {
    val total = segments.sumOf { it.value.toDouble() }.toFloat()
    OctaveCard(modifier = modifier.fillMaxWidth()) {
        Text(text = title, style = MaterialTheme.typography.titleMedium)
        Text(
            text = subtitle,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(14.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            Box(
                modifier = Modifier.size(116.dp),
                contentAlignment = Alignment.Center
            ) {
                val emptyTrack = MaterialTheme.colorScheme.surfaceVariant
                Canvas(modifier = Modifier.size(108.dp)) {
                    val strokeW = 14.dp.toPx()
                    if (total <= 0f) {
                        drawArc(
                            color = emptyTrack,
                            startAngle = 0f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = strokeW)
                        )
                    } else {
                        var startAngle = -90f
                        segments.filter { it.value > 0f }.forEach { seg ->
                            val sweep = (seg.value / total) * 360f
                            drawArc(
                                color = seg.color,
                                startAngle = startAngle,
                                sweepAngle = (sweep - 2f).coerceAtLeast(2f),
                                useCenter = false,
                                style = Stroke(width = strokeW, cap = StrokeCap.Round)
                            )
                            startAngle += sweep
                        }
                    }
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = centerLabel,
                        style = MaterialTheme.typography.titleMedium.copy(fontFamily = JetBrainsMonoFontFamily)
                    )
                    Text(
                        text = "total",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                segments.forEach { seg ->
                    val pct = if (total > 0f) ((seg.value / total) * 100).toInt() else 0
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .clip(CircleShape)
                                    .background(seg.color)
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = seg.label,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            text = "${seg.value.toInt()} ($pct%)",
                            style = MaterialTheme.typography.labelSmall.copy(fontFamily = JetBrainsMonoFontFamily),
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

val ChartPalette = listOf(
    OctaveNavy800,
    OctaveViolet600,
    OctaveSky,
    OctaveEmerald,
    OctaveAmber,
    OctaveRose
)
