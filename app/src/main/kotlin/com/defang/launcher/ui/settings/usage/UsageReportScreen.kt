package com.defang.launcher.ui.settings.usage

import android.text.format.DateFormat
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.defang.launcher.R
import com.defang.launcher.domain.model.RetentionLevel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import kotlin.math.abs

/**
 * Usage report. Reads top to bottom: pick a period, its total, how it spread
 * over time, which apps, and what was said when asking for more time. What is
 * kept and exported comes last. Data over guilt (PRD goal 5); long-range
 * trend + justification review is issue #17.
 *
 * Flat like the gate: square controls, state changes at once, no ripples.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsageReportScreen(
    onBack: () -> Unit,
    viewModel: UsageReportViewModel = hiltViewModel(),
) {
    val report by viewModel.report.collectAsStateWithLifecycle()
    val retentionLevel by viewModel.retentionLevel.collectAsStateWithLifecycle()

    val context = LocalContext.current
    val locale = LocalConfiguration.current.locales[0]
    val scope = rememberCoroutineScope()
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val csv = viewModel.exportCsv()
            context.contentResolver.openOutputStream(uri)?.use { it.write(csv.toByteArray()) }
            Toast.makeText(context, R.string.usage_export_success, Toast.LENGTH_SHORT).show()
        }
    }

    CompositionLocalProvider(LocalRippleConfiguration provides null) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.usage_report_title)) },
                    navigationIcon = {
                        IconButton(onClick = onBack) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = stringResource(R.string.action_back),
                            )
                        }
                    },
                )
            },
            containerColor = MaterialTheme.colorScheme.background,
        ) { padding ->
            val r = report ?: return@Scaffold
            // Counted, so another swipe restarts the notice's time on screen
            var swipes by remember { mutableIntStateOf(0) }

            Box(modifier = Modifier.fillMaxSize().padding(padding)) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .onSidewaysSwipe { swipes++ }
                        .verticalScroll(rememberScrollState())
                        .padding(horizontal = 16.dp),
                ) {
                    // ── Period ──
                    OptionRow(
                        options = ReportRange.entries,
                        selected = r.range,
                        label = { rangeLabel(it) },
                        onSelect = viewModel::setRange,
                    )

                    Text(
                        text = formatMinutes(r.totalMinutes),
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.padding(top = 16.dp),
                    )
                    SubtleText(formatDateRange(r.firstDay, r.lastDay, locale))
                    SubtleText(stringResource(R.string.usage_period_opens, r.totalOpens))
                    SubtleText(periodComparison(r.totalMinutes, r.totalMinutesPrevPeriod))
                    val historyStart = r.historyStart
                    if (retentionLevel == RetentionLevel.DONT_TRACK) {
                        SubtleText(stringResource(R.string.usage_tracking_off))
                    } else if (historyStart != null && historyStart > r.firstDay) {
                        SubtleText(
                            stringResource(
                                R.string.usage_history_from,
                                formatDate(historyStart, "dMMMyyyy", locale),
                            ),
                        )
                    }

                    // ── Over time ──
                    SectionHeader(
                        stringResource(
                            when (r.range.bucket) {
                                Bucket.DAY -> R.string.usage_by_day
                                Bucket.WEEK -> R.string.usage_by_week
                                Bucket.MONTH -> R.string.usage_by_month
                            },
                        ),
                    )
                    UsageChart(
                        points = r.series,
                        bucket = r.range.bucket,
                        lastDay = r.lastDay,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp),
                    )

                    // ── Per-app totals ──
                    if (r.perApp.isNotEmpty()) {
                        SectionHeader(stringResource(R.string.usage_per_app))
                        val maxApp = r.perApp.maxOf { it.minutes }.coerceAtLeast(1)
                        r.perApp.forEach { app ->
                            Column(modifier = Modifier.padding(vertical = 4.dp)) {
                                Row(modifier = Modifier.fillMaxWidth()) {
                                    Text(
                                        text = app.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.weight(1f),
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.usage_app_line,
                                            formatMinutes(app.minutes),
                                            app.sessionCount,
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.7f),
                                    )
                                }
                                UsageBar(
                                    fraction = app.minutes.toFloat() / maxApp,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = 3.dp),
                                )
                            }
                        }
                    } else {
                        SectionHeader(stringResource(R.string.usage_per_app))
                        Text(
                            text = stringResource(R.string.usage_no_sessions),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        )
                    }

                    // ── Extension justifications ──
                    SectionHeader(stringResource(R.string.usage_justifications_title))
                    Text(
                        text = stringResource(R.string.usage_justifications_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    if (r.justifications.isEmpty()) {
                        Text(
                            text = stringResource(R.string.usage_justifications_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        )
                    } else {
                        r.justifications.forEach { JustificationRow(it) }
                    }

                    // ── Retention + export ──
                    HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
                    SectionHeader(stringResource(R.string.usage_retention_title))
                    Text(
                        text = stringResource(R.string.usage_retention_desc),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.padding(bottom = 8.dp),
                    )
                    // Pruning is irreversible, so shortening the window asks first
                    // when it would delete rows.
                    var pending by remember { mutableStateOf<Pair<RetentionLevel, Int>?>(null) }
                    OptionRow(
                        options = RetentionLevel.entries,
                        selected = retentionLevel,
                        label = { retentionLabel(it) },
                        onSelect = { newLevel ->
                            scope.launch {
                                val count = if (newLevel < retentionLevel) viewModel.countPrunedBy(newLevel) else 0
                                if (count == 0) viewModel.setRetentionLevel(newLevel) else pending = newLevel to count
                            }
                        },
                    )
                    pending?.let { (level, count) ->
                        RetentionConfirmDialog(
                            level = level,
                            count = count,
                            onConfirm = {
                                viewModel.setRetentionLevel(level)
                                pending = null
                            },
                            onDismiss = { pending = null },
                        )
                    }

                    FlatButton(
                        text = stringResource(R.string.usage_export_csv),
                        onClick = { exportLauncher.launch(CSV_FILE_NAME) },
                        modifier = Modifier.padding(top = 16.dp),
                    )

                    HorizontalDivider(modifier = Modifier.padding(vertical = 16.dp))
                    Text(
                        text = stringResource(R.string.usage_footnote),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                        modifier = Modifier.padding(bottom = 24.dp),
                    )
                }

                NoSwipingNotice(swipes, Modifier.align(Alignment.BottomCenter))
            }
        }
    }
}

private const val CSV_FILE_NAME = "defang_usage.csv"
private val SWIPE_THRESHOLD = 48.dp

private const val NOTICE_MS = 5_000L

/** Calls [onSwipe] once per sideways swipe. Vertical scrolling is unaffected. */
private fun Modifier.onSidewaysSwipe(onSwipe: () -> Unit): Modifier = pointerInput(Unit) {
    var dragged = 0f
    var told = false
    detectHorizontalDragGestures(
        onDragStart = { dragged = 0f; told = false },
        onHorizontalDrag = { _, delta ->
            dragged += delta
            if (!told && abs(dragged) > SWIPE_THRESHOLD.toPx()) {
                told = true
                onSwipe()
            }
        },
    )
}

/**
 * Feeds teach people to swipe sideways to the next thing. Changing the period
 * is a choice here, so a swipe changes nothing and this says why. Not a
 * system toast: those are cut after two lines, rounded and animated.
 */
@Composable
private fun NoSwipingNotice(swipes: Int, modifier: Modifier = Modifier) {
    var visible by remember { mutableStateOf(false) }
    LaunchedEffect(swipes) {
        if (swipes == 0) return@LaunchedEffect
        visible = true
        delay(NOTICE_MS)
        visible = false
    }
    if (!visible) return
    Text(
        text = stringResource(R.string.usage_no_swiping),
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .fillMaxWidth()
            .padding(16.dp)
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.primary)
            .padding(16.dp)
            .semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * Pick one of a few, as plain words: the chosen one is underlined in the
 * accent colour. Wraps onto more lines when a language needs the room.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun <T> OptionRow(
    options: List<T>,
    selected: T,
    label: @Composable (T) -> String,
    onSelect: (T) -> Unit,
) {
    val accent = MaterialTheme.colorScheme.primary
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(20.dp),
        modifier = Modifier.selectableGroup(),
    ) {
        options.forEach { option ->
            val isSelected = option == selected
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .selectable(selected = isSelected, role = Role.RadioButton) {
                        if (!isSelected) onSelect(option)
                    }
                    .heightIn(min = 48.dp),
            ) {
                Text(
                    text = label(option),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (isSelected) accent else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .drawBehind {
                            if (isSelected) {
                                drawRect(accent, Offset(0f, size.height - 2.dp.toPx()), Size(size.width, 2.dp.toPx()))
                            }
                        }
                        .padding(vertical = 6.dp),
                )
            }
        }
    }
}

/** Square, flat, full-width button, like the ones on the gate. */
@Composable
private fun FlatButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.12f))
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp),
    ) {
        Text(text = text, style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun SubtleText(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
    )
}

@Composable
private fun rangeLabel(range: ReportRange): String = stringResource(
    when (range) {
        ReportRange.LAST_7_DAYS -> R.string.usage_range_7d
        ReportRange.LAST_3_MONTHS -> R.string.usage_range_3mo
        ReportRange.LAST_6_MONTHS -> R.string.usage_range_6mo
        ReportRange.LAST_12_MONTHS -> R.string.usage_range_12mo
    },
)

@Composable
private fun JustificationRow(justification: UsageReportViewModel.Justification) {
    val locale = LocalConfiguration.current.locales[0]
    val time = remember(justification.timestamp, locale) {
        SimpleDateFormat(DateFormat.getBestDateTimePattern(locale, "dMMMHHmm"), locale)
            .format(justification.timestamp)
    }
    Column(modifier = Modifier.padding(vertical = 6.dp)) {
        Text(
            text = justification.reason,
            style = MaterialTheme.typography.bodyMedium,
        )
        Text(
            text = "${justification.label} · $time",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
        )
    }
}

@Composable
private fun retentionLabel(level: RetentionLevel): String = when (level) {
    RetentionLevel.DONT_TRACK -> stringResource(R.string.usage_retention_dont_track)
    RetentionLevel.DAYS_7 -> stringResource(R.string.usage_range_7d)
    RetentionLevel.MONTHS_3 -> stringResource(R.string.usage_range_3mo)
    RetentionLevel.MONTHS_6 -> stringResource(R.string.usage_range_6mo)
    RetentionLevel.MONTHS_12 -> stringResource(R.string.usage_range_12mo)
    RetentionLevel.INDEFINITE -> stringResource(R.string.usage_retention_indefinite)
}

@Composable
private fun RetentionConfirmDialog(
    level: RetentionLevel,
    count: Int,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
) {
    val body = if (level == RetentionLevel.DONT_TRACK) {
        pluralStringResource(R.plurals.usage_retention_confirm_body_all, count, count)
    } else {
        val cutoff = level.cutoffMillis() ?: 0L
        val locale = LocalConfiguration.current.locales[0]
        val date = remember(cutoff, locale) {
            SimpleDateFormat("d MMM yyyy", locale).format(cutoff)
        }
        pluralStringResource(R.plurals.usage_retention_confirm_body, count, count, date)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.usage_retention_confirm_title)) },
        text = { Text(body) },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text(
                    stringResource(R.string.usage_retention_confirm_delete),
                    color = MaterialTheme.colorScheme.error,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun SectionHeader(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 20.dp, bottom = 6.dp),
    )
}

@Composable
private fun UsageBar(fraction: Float, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .height(6.dp)
            .background(MaterialTheme.colorScheme.onBackground.copy(alpha = 0.08f)),
    ) {
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(fraction.coerceIn(0f, 1f))
                .background(MaterialTheme.colorScheme.primary),
        )
    }
}

@Composable
private fun periodComparison(current: Long, previous: Long?): String = when {
    previous == null || previous == 0L -> stringResource(R.string.usage_no_prev_week)
    current <= previous -> stringResource(
        R.string.usage_down_vs_prev, (previous - current) * 100 / previous,
    )
    else -> stringResource(
        R.string.usage_up_vs_prev, (current - previous) * 100 / previous,
    )
}
