package com.defang.launcher.ui.settings.usage

import com.defang.launcher.data.local.datastore.PreferencesDataStore
import com.defang.launcher.data.local.db.entity.SessionEntity
import com.defang.launcher.data.repository.AppConfigRepository
import com.defang.launcher.data.repository.FakeSessionDao
import com.defang.launcher.data.repository.FakeSessionExtensionDao
import com.defang.launcher.data.repository.SessionRepository
import com.defang.launcher.domain.model.RetentionLevel
import com.defang.launcher.domain.model.SessionDuration
import com.defang.launcher.domain.usecase.SessionCapResolver
import io.mockk.coEvery
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

@OptIn(ExperimentalCoroutinesApi::class)
class UsageReportViewModelTest {

    private val zone: ZoneId = ZoneId.systemDefault()
    private val sessionDao = FakeSessionDao()
    private val extensionDao = FakeSessionExtensionDao()
    private val prefs = mockk<PreferencesDataStore>()
    private val appConfigRepo = mockk<AppConfigRepository>()

    private lateinit var sessionRepo: SessionRepository
    private lateinit var viewModel: UsageReportViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        every { prefs.retentionLevel } returns flowOf(RetentionLevel.INDEFINITE)
        every { prefs.sessionLimitMinutes } returns flowOf(15)
        coEvery { appConfigRepo.getConfig(any()) } returns null
        every { appConfigRepo.observeAll() } returns flowOf(emptyList())
        sessionRepo = SessionRepository(sessionDao, extensionDao, prefs)
        viewModel = UsageReportViewModel(
            sessionRepo, appConfigRepo, prefs, SessionCapResolver(appConfigRepo, prefs),
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun millisAt(date: LocalDate, hour: Long = 0): Long =
        date.atStartOfDay(zone).plusHours(hour).toInstant().toEpochMilli()

    private fun session(id: Long, date: LocalDate, minutes: Long, pkg: String = "com.a") = SessionEntity(
        id = id, packageName = pkg, startTime = millisAt(date), endTime = millisAt(date) + minutes * 60_000,
    )

    // ── periods ─────────────────────────────────────────────────────────────

    @Test
    fun `periods are whole buckets ending today`() {
        val today = LocalDate.of(2026, 12, 29)

        assertEquals(LocalDate.of(2026, 12, 23), viewModel.periodStart(ReportRange.LAST_7_DAYS, 0, today))
        assertEquals(LocalDate.of(2026, 9, 30), viewModel.periodStart(ReportRange.LAST_3_MONTHS, 0, today))
        assertEquals(LocalDate.of(2026, 7, 1), viewModel.periodStart(ReportRange.LAST_6_MONTHS, 0, today))
        assertEquals(LocalDate.of(2026, 1, 1), viewModel.periodStart(ReportRange.LAST_12_MONTHS, 0, today))
    }

    @Test
    fun `previous period is the same stretch one period earlier`() {
        val today = LocalDate.of(2026, 12, 29)

        assertEquals(LocalDate.of(2026, 12, 16), viewModel.periodStart(ReportRange.LAST_7_DAYS, 1, today))
        assertEquals(LocalDate.of(2026, 12, 23), viewModel.prevPeriodEnd(ReportRange.LAST_7_DAYS, today))
        // Up to and including 29 June, as this December is only counted to the 29th
        assertEquals(LocalDate.of(2026, 1, 1), viewModel.periodStart(ReportRange.LAST_6_MONTHS, 1, today))
        assertEquals(LocalDate.of(2026, 6, 30), viewModel.prevPeriodEnd(ReportRange.LAST_6_MONTHS, today))
    }

    @Test
    fun `chart bars add up to the total in every range`() = runTest {
        val today = LocalDate.of(2026, 12, 29)
        // One minute on each of the last 400 days
        repeat(400) { sessionDao.rows += session(it + 1L, today.minusDays(it.toLong()), minutes = 1) }

        for (range in ReportRange.entries) {
            val report = viewModel.buildReport(range, today)
            assertEquals("$range", range.count.toInt(), report.series.size)
            assertEquals("$range", report.totalMinutes, report.series.sumOf { it.minutes })
            assertEquals("$range", report.totalOpens, report.series.sumOf { it.opens })
        }
    }

    @Test
    fun `no comparison when the log does not cover the previous period`() = runTest {
        val today = LocalDate.of(2026, 12, 29)
        sessionDao.rows += session(1, today, minutes = 5)
        sessionDao.rows += session(2, today.minusDays(9), minutes = 5)

        val report = viewModel.buildReport(ReportRange.LAST_7_DAYS, today)

        assertNull(report.totalMinutesPrevPeriod)
        assertEquals(today.minusDays(9), report.historyStart)
    }

    // ── buildSeries / day bucketing ──────────────────────────────────────────

    @Test
    fun `DAY bucket for a 7-day range produces exactly 7 points`() {
        val today = LocalDate.now(zone)
        val series = viewModel.buildSeries(emptyList(), today, ReportRange.LAST_7_DAYS, zone)

        assertEquals(7, series.size)
    }

    @Test
    fun `sessions land in the correct day bucket and sum minutes and opens`() {
        val today = LocalDate.now(zone)
        val threeDaysAgo = today.minusDays(3)
        val sessions = listOf(
            // Two sessions on the same day: 10 + 20 = 30 minutes, 2 opens.
            SessionEntity(
                id = 1, packageName = "a", startTime = millisAt(threeDaysAgo, hour = 1),
                endTime = millisAt(threeDaysAgo, hour = 1) + 10 * 60_000,
            ),
            SessionEntity(
                id = 2, packageName = "a", startTime = millisAt(threeDaysAgo, hour = 2),
                endTime = millisAt(threeDaysAgo, hour = 2) + 20 * 60_000,
            ),
            // A session on a different day must not bleed into that bucket.
            SessionEntity(
                id = 3, packageName = "a", startTime = millisAt(today),
                endTime = millisAt(today) + 5 * 60_000,
            ),
        )

        val series = viewModel.buildSeries(sessions, today, ReportRange.LAST_7_DAYS, zone)
        val bucket = series.single { it.bucketStart == threeDaysAgo }

        assertEquals(30L, bucket.minutes)
        assertEquals(2, bucket.opens)
    }

    // ── buildReport: current vs previous period, per-app, stale-open filter ──

    @Test
    fun `buildReport separates current and previous period and sums per app`() = runTest {
        val today = LocalDate.now(zone)
        sessionDao.rows += SessionEntity(
            id = 1, packageName = "com.a", startTime = millisAt(today, hour = 1),
            endTime = millisAt(today, hour = 1) + 15 * 60_000,
        )
        sessionDao.rows += SessionEntity(
            id = 2, packageName = "com.b", startTime = millisAt(today, hour = 2),
            endTime = millisAt(today, hour = 2) + 5 * 60_000,
        )
        // 10 days ago: inside the previous 7-day period, not the current one.
        sessionDao.rows += SessionEntity(
            id = 3, packageName = "com.a", startTime = millisAt(today.minusDays(10)),
            endTime = millisAt(today.minusDays(10)) + 12 * 60_000,
        )
        // Older than both periods: not counted, but shows the log covers them.
        sessionDao.rows += session(4, today.minusDays(20), minutes = 9)

        val report = viewModel.buildReport(ReportRange.LAST_7_DAYS)

        assertEquals(20L, report.totalMinutes) // 15 + 5, current period only
        assertEquals(12L, report.totalMinutesPrevPeriod)
        assertEquals(2, report.totalOpens)
        assertEquals(listOf("com.a", "com.b"), report.perApp.map { it.packageName }) // sorted by minutes desc
        assertEquals(15L, report.perApp[0].minutes)
        assertEquals(5L, report.perApp[1].minutes)
    }

    @Test
    fun `buildReport keeps a recently-opened still-open session, running until now`() = runTest {
        val now = System.currentTimeMillis()
        sessionDao.rows += SessionEntity(
            id = 1, packageName = "com.a", startTime = now - 10 * 60_000, endTime = 0L,
        )

        val report = viewModel.buildReport(ReportRange.LAST_7_DAYS)

        assertEquals(1, report.totalOpens)
        assertEquals(10L, report.totalMinutes)
    }

    @Test
    fun `buildReport caps a row left open for hours at the limit and leaves out paused time`() = runTest {
        val today = LocalDate.now(zone)
        // Pre-#60 leak: Snapchat row ran 8 h behind a locked screen
        sessionDao.rows += SessionEntity(
            id = 1, packageName = "com.a", startTime = millisAt(today),
            endTime = millisAt(today) + 8 * 60 * 60_000,
        )
        // 14 min row, 6 min of it paused → 8 min
        sessionDao.rows += SessionEntity(
            id = 2, packageName = "com.b", startTime = millisAt(today, hour = 1),
            endTime = millisAt(today, hour = 1) + 14 * 60_000, pausedMs = 6 * 60_000,
        )

        val report = viewModel.buildReport(ReportRange.LAST_7_DAYS)

        assertEquals(16L, report.perApp.single { it.packageName == "com.a" }.minutes) // 15 + 1 slack
        assertEquals(8L, report.perApp.single { it.packageName == "com.b" }.minutes)
    }

    @Test
    fun `buildReport drops a stale open session older than 24h`() = runTest {
        val now = System.currentTimeMillis()
        sessionDao.rows += SessionEntity(
            id = 1, packageName = "com.a",
            startTime = now - (SessionDuration.STALE_OPEN_SESSION_MS + 60_000), endTime = 0L,
        )

        val report = viewModel.buildReport(ReportRange.LAST_7_DAYS)

        assertEquals(0, report.totalOpens)
        assertEquals(0L, report.totalMinutes)
    }
}
