package com.defang.launcher.ui.settings.usage

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.defang.launcher.data.local.datastore.PreferencesDataStore
import com.defang.launcher.data.local.db.entity.SessionEntity
import com.defang.launcher.data.repository.AppConfigRepository
import com.defang.launcher.data.repository.SessionRepository
import com.defang.launcher.domain.model.RetentionLevel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import com.defang.launcher.domain.model.SessionDuration
import com.defang.launcher.domain.usecase.SessionCapResolver
import javax.inject.Inject

/**
 * Time window for the report: [count] whole buckets, the last one containing
 * today. Totals and chart cover the same days because both are built from
 * the buckets. Months are calendar months, so the first one is never cut.
 */
enum class ReportRange(val count: Long, val bucket: Bucket) {
    LAST_7_DAYS(7, Bucket.DAY),
    LAST_3_MONTHS(13, Bucket.WEEK),
    LAST_6_MONTHS(6, Bucket.MONTH),
    LAST_12_MONTHS(12, Bucket.MONTH),
}

enum class Bucket {
    DAY, WEEK, MONTH;

    /** The day [n] buckets after [from]. */
    fun advance(from: LocalDate, n: Long): LocalDate = when (this) {
        DAY -> from.plusDays(n)
        WEEK -> from.plusWeeks(n)
        MONTH -> from.plusMonths(n)
    }
}

/**
 * Aggregates the session log into the usage trend report (PRD goal 5:
 * legible data on the user's own patterns — evidence, not guilt), and issue
 * #17: long-term trends (3/6/12 months) plus reviewable gate-extension
 * justifications, not just a rolling 7-day window.
 */
@HiltViewModel
class UsageReportViewModel @Inject constructor(
    private val sessionRepo: SessionRepository,
    private val appConfigRepo: AppConfigRepository,
    private val prefs: PreferencesDataStore,
    private val capResolver: SessionCapResolver,
) : ViewModel() {

    data class AppUsage(
        val packageName: String,
        val label: String,
        val minutes: Long,
        val sessionCount: Int,
    )

    /** One bar in the chart: a day, week or month, see [ReportRange.bucket]. */
    data class UsagePoint(
        val bucketStart: LocalDate,
        val minutes: Long,
        val opens: Int,
    )

    /** A gate-extension reason with the app's display name. */
    data class Justification(val label: String, val reason: String, val timestamp: Long)

    data class Report(
        val range: ReportRange,
        val firstDay: LocalDate,
        val lastDay: LocalDate,
        /** Day of the oldest logged session, or null with an empty log. */
        val historyStart: LocalDate?,
        val totalMinutes: Long,
        /** Same stretch one period earlier, or null when the log doesn't reach
         *  back that far: comparing with a half-empty period would mislead. */
        val totalMinutesPrevPeriod: Long?,
        val totalOpens: Int,
        val perApp: List<AppUsage>,       // sorted by minutes desc
        val series: List<UsagePoint>,     // oldest → most recent
        val justifications: List<Justification>, // most recent first
    )

    private var range = ReportRange.LAST_7_DAYS
    private var reloadJob: Job? = null

    private val _report = MutableStateFlow<Report?>(null)
    val report: StateFlow<Report?> = _report

    val retentionLevel: StateFlow<RetentionLevel> = prefs.retentionLevel.stateIn(
        viewModelScope, SharingStarted.Eagerly, RetentionLevel.INDEFINITE
    )

    init {
        reload()
    }

    fun setRange(newRange: ReportRange) {
        range = newRange
        reload()
    }

    fun setRetentionLevel(level: RetentionLevel) {
        viewModelScope.launch {
            prefs.setRetentionLevel(level)
            sessionRepo.applyRetention(level)
            reload()
        }
    }

    /** Sessions that would be deleted by switching to [level]. */
    suspend fun countPrunedBy(level: RetentionLevel): Int = sessionRepo.countPrunedBy(level)

    suspend fun exportCsv(): String = sessionRepo.exportCsv(capResolver.load())

    private fun reload() {
        // Only the latest choice counts if ranges are tapped in quick succession
        reloadJob?.cancel()
        reloadJob = viewModelScope.launch { _report.value = buildReport(range) }
    }

    /** First day of the period [offsetPeriods] ranges back (0 = current). */
    internal fun periodStart(range: ReportRange, offsetPeriods: Long, today: LocalDate): LocalDate =
        when (range.bucket) {
            Bucket.DAY -> today.plusDays(1).minusDays(range.count * (offsetPeriods + 1))
            Bucket.WEEK -> today.plusDays(1).minusWeeks(range.count * (offsetPeriods + 1))
            Bucket.MONTH -> today.withDayOfMonth(1).minusMonths(range.count * (offsetPeriods + 1) - 1)
        }

    /** The day after the previous period ends. This month is only partly over,
     *  so its counterpart is cut at the same point to compare like with like. */
    internal fun prevPeriodEnd(range: ReportRange, today: LocalDate): LocalDate = when (range.bucket) {
        Bucket.MONTH -> today.plusDays(1).minusMonths(range.count)
        else -> periodStart(range, offsetPeriods = 0, today)
    }

    internal suspend fun buildReport(
        range: ReportRange,
        today: LocalDate = LocalDate.now(),
    ): Report {
        val zone = ZoneId.systemDefault()
        val firstDay = periodStart(range, offsetPeriods = 0, today)
        val prevFirstDay = periodStart(range, offsetPeriods = 1, today)
        val periodStart = firstDay.startMillis(zone)
        val prevPeriodStart = prevFirstDay.startMillis(zone)
        val prevPeriodEnd = prevPeriodEnd(range, today).startMillis(zone)
        val historyStart = sessionRepo.getFirstStartTime()
            ?.let { Instant.ofEpochMilli(it).atZone(zone).toLocalDate() }
        val now = System.currentTimeMillis()

        // Counted time per row: open rows run to now, stale never-closed rows
        // are dropped, paused time is left out and each row is capped at its
        // limit (issue #60). Stored as endTime so the buckets below just sum.
        val counted = capResolver.counter(now)
        val sessions = sessionRepo.getSessionsSince(prevPeriodStart)
            .mapNotNull { s ->
                if (s.endTime == 0L && now - s.startTime >= SessionDuration.STALE_OPEN_SESSION_MS) {
                    return@mapNotNull null
                }
                s.copy(endTime = s.startTime + counted(s), pausedMs = 0L)
            }

        val current = sessions.filter { it.startTime >= periodStart }
        val previous = sessions.filter { it.startTime < prevPeriodEnd }

        val perApp = current
            .groupBy { it.packageName }
            .map { (pkg, list) ->
                AppUsage(
                    packageName = pkg,
                    label = labelFor(pkg),
                    minutes = list.sumOf { it.durationMs() } / 60_000,
                    sessionCount = list.size,
                )
            }
            .sortedByDescending { it.minutes }

        val series = buildSeries(current, today, range, zone)

        return Report(
            range = range,
            firstDay = firstDay,
            lastDay = today,
            historyStart = historyStart,
            totalMinutes = current.sumOf { it.durationMs() } / 60_000,
            totalMinutesPrevPeriod = (previous.sumOf { it.durationMs() } / 60_000)
                .takeIf { historyStart != null && historyStart <= prevFirstDay },
            totalOpens = current.size,
            perApp = perApp,
            series = series,
            justifications = sessionRepo.getExtensionJustificationsSince(periodStart)
                .map { Justification(labelFor(it.packageName), it.reason, it.timestamp) },
        )
    }

    internal fun buildSeries(
        sessions: List<SessionEntity>,
        today: LocalDate,
        range: ReportRange,
        zone: ZoneId,
    ): List<UsagePoint> {
        val first = periodStart(range, offsetPeriods = 0, today)
        return (0 until range.count).map { i ->
            val start = range.bucket.advance(first, i)
            val startMs = start.startMillis(zone)
            val endMs = range.bucket.advance(first, i + 1).startMillis(zone)
            val inBucket = sessions.filter { it.startTime in startMs until endMs }
            UsagePoint(
                bucketStart = start,
                minutes = inBucket.sumOf { it.durationMs() } / 60_000,
                opens = inBucket.size,
            )
        }
    }

    private fun LocalDate.startMillis(zone: ZoneId): Long =
        atStartOfDay(zone).toInstant().toEpochMilli()

    // Uninstalled apps have no name left: com.instagram.android → instagram
    private suspend fun labelFor(pkg: String): String =
        appConfigRepo.getConfig(pkg)?.appLabel ?: pkg.removeSuffix(".android").substringAfterLast('.')

    private fun SessionEntity.durationMs(): Long = endTime - startTime

}
