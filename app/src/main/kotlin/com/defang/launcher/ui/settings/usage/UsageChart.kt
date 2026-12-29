package com.defang.launcher.ui.settings.usage

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.defang.launcher.R
import java.time.LocalDate

/**
 * One bar per day, week or month. Each bar is a separate total, so bars and
 * not a line: nothing happens "between" two of them.
 *
 * The Y-axis is labelled on the grid lines with a rounded step (see
 * [niceAxisStep]). Tapping a bar shows its period and exact value below.
 */
@Composable
fun UsageChart(
    points: List<UsageReportViewModel.UsagePoint>,
    bucket: Bucket,
    lastDay: LocalDate,
    modifier: Modifier = Modifier,
) {
    if (points.isEmpty()) return

    val values = points.map { it.minutes }
    val step = niceAxisStep(values.maxOf { it }.coerceAtLeast(1), GRID_LINES)
    val axisMax = (step * GRID_LINES).toFloat()

    val barColor = MaterialTheme.colorScheme.primary
    val dimColor = barColor.copy(alpha = 0.4f)
    val gridColor = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)
    val labelColor = MaterialTheme.colorScheme.onSurfaceVariant

    // Y-axis tick labels, measured up front so the gutter fits the widest one.
    val locale = LocalConfiguration.current.locales[0]
    val tickTexts = (0..GRID_LINES).map { formatAxisMinutes(it * step, locale) }
    val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
    val textMeasurer = rememberTextMeasurer()
    val tickLayouts = remember(tickTexts, labelStyle) {
        tickTexts.map { textMeasurer.measure(it, labelStyle) }
    }
    val density = LocalDensity.current
    val labelGapPx = with(density) { LABEL_GAP.toPx() }
    val gutterPx = tickLayouts.maxOf { it.size.width } + labelGapPx
    val gutterDp = with(density) { gutterPx.toDp() }

    // X labels, thinned so dense ranges stay legible; the most recent is always shown.
    val n = values.size
    val xTexts = remember(points, bucket, locale) {
        points.map { axisDateLabel(it.bucketStart, bucket, locale) }
    }
    val every = (n + MAX_X_LABELS - 1) / MAX_X_LABELS
    val xLabelStyle = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurface)
    val xLayouts = remember(xTexts, xLabelStyle) {
        xTexts.mapIndexed { i, text ->
            if ((n - 1 - i) % every == 0) textMeasurer.measure(text, xLabelStyle) else null
        }
    }
    val xLabelAreaPx = (xLayouts.firstNotNullOfOrNull { it }?.size?.height ?: 0) +
        with(density) { X_LABEL_GAP.toPx() }

    var selected by remember(points) { mutableStateOf<Int?>(null) }

    Column(modifier = modifier) {
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(PLOT_HEIGHT + with(density) { xLabelAreaPx.toDp() })
                .pointerInput(points, gutterPx) {
                    detectTapGestures { pos ->
                        val cellW = (size.width - gutterPx) / n
                        val i = ((pos.x - gutterPx) / cellW).toInt().coerceIn(0, n - 1)
                        selected = if (selected == i) null else i
                    }
                },
        ) {
            // Inset top/bottom by half a label so the 0 and max labels aren't clipped.
            val halfText = tickLayouts.first().size.height / 2f
            val top = halfText
            val bottom = size.height - xLabelAreaPx - halfText
            val plotH = bottom - top
            val left = gutterPx
            val right = size.width
            val cellW = (right - left) / n

            fun xAt(i: Int) = left + cellW * (i + 0.5f)
            fun yAt(v: Long) = bottom - plotH * (v / axisMax)

            repeat(GRID_LINES + 1) { i ->
                val y = bottom - plotH * i / GRID_LINES
                drawLine(gridColor, Offset(left, y), Offset(right, y), strokeWidth = 1f)
                val label = tickLayouts[i]
                drawText(
                    textLayoutResult = label,
                    topLeft = Offset(left - labelGapPx - label.size.width, y - label.size.height / 2f),
                )
            }

            xLayouts.forEachIndexed { i, label ->
                if (label == null) return@forEachIndexed
                val x = (xAt(i) - label.size.width / 2f)
                    .coerceIn(left, right - label.size.width)
                drawText(label, topLeft = Offset(x, size.height - label.size.height))
            }

            val barWidth = cellW * 0.6f
            values.forEachIndexed { i, v ->
                val y = yAt(v)
                drawRect(
                    color = if (selected == null || selected == i) barColor else dimColor,
                    topLeft = Offset(xAt(i) - barWidth / 2, y),
                    size = Size(barWidth, bottom - y),
                )
            }
        }

        val sel = selected
        Text(
            text = if (sel != null) {
                stringResource(
                    R.string.usage_chart_value,
                    bucketDateLabel(points[sel].bucketStart, bucket, lastDay, locale),
                    formatMinutes(values[sel]),
                )
            } else {
                stringResource(R.string.usage_chart_hint)
            },
            style = MaterialTheme.typography.bodySmall,
            color = labelColor,
            modifier = Modifier.padding(start = gutterDp, top = 8.dp),
        )
    }
}

private const val GRID_LINES = 4
private const val MAX_X_LABELS = 7
private val LABEL_GAP = 6.dp
private val X_LABEL_GAP = 8.dp
private val PLOT_HEIGHT = 160.dp
