package com.defang.launcher.service.accessibility

import android.accessibilityservice.AccessibilityService
import android.app.ActivityManager
import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityWindowInfo
import com.defang.launcher.data.local.datastore.PreferencesDataStore
import com.defang.launcher.data.repository.AdaptiveGateRepository
import com.defang.launcher.data.repository.AppConfigRepository
import com.defang.launcher.data.repository.WatchedUrlRepository
import com.defang.launcher.domain.model.AppConfig
import com.defang.launcher.domain.model.AppTier
import com.defang.launcher.domain.model.ContentTrack
import com.defang.launcher.domain.model.WatchedUrl
import com.defang.launcher.domain.model.toDomain
import com.defang.launcher.domain.usecase.GetDailyExtensionStatusUseCase
import com.defang.launcher.domain.usecase.GetPersonalUsageUseCase
import com.defang.launcher.domain.usecase.GetTodayOpenCountUseCase
import com.defang.launcher.domain.usecase.RecordSessionUseCase
import com.defang.launcher.domain.usecase.SelectContentTrackUseCase
import com.defang.launcher.service.overlay.CooldownOverlay
import com.defang.launcher.service.overlay.EndCardOverlay
import com.defang.launcher.service.overlay.IntentGateOverlay
import com.defang.launcher.service.nfc.NfcUnlock
import com.defang.launcher.service.nfc.NfcUnlockActivity
import com.defang.launcher.service.qr.QrUnlock
import com.defang.launcher.service.qr.QrUnlockActivity
import com.defang.launcher.domain.model.QrScanMode
import com.defang.launcher.domain.model.SessionDuration
import com.defang.launcher.service.overlay.OverlayManager
import com.defang.launcher.service.overlay.SessionTimerOverlay
import com.defang.launcher.ui.widget.UsageWidgetProvider
import com.defang.launcher.util.BrowserUrlExtractor
import com.defang.launcher.util.GrayscaleController
import com.defang.launcher.util.OfflinePromptSelector
import com.defang.launcher.util.TidbitSelector
import com.defang.launcher.util.UsageStatsHelper
import com.defang.launcher.util.withAppLanguage
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import javax.inject.Inject

/**
 * Core of Defang's Phase 1 behaviour.
 *
 * Lifecycle per watched-app open:
 * 1. TYPE_WINDOW_STATE_CHANGED fires for a watched package or a browser.
 * 2. For browsers: URL is read from the address bar. If it matches an adult
 *    domain the gate fires, same as for any other watched app.
 * 3. If in cool-down → show cool-down lockout screen.
 * 4. Otherwise → show IntentGateOverlay.
 *    a. User taps declared intent or waits out countdown → dismiss gate, launch app,
 *       start SessionTimerOverlay + record session in DB.
 *    b. User taps "Go back" → dismiss gate, go to launcher.
 * 5. When session timer expires → cancel HUD, show EndCardOverlay.
 *    a. User requests extension (with friction) → add 10 min, mark extension used.
 *    b. User taps "Go home" → dismiss end card, go to launcher, start cool-down.
 * 6. User navigates away from watched app mid-session → end session in DB.
 */
@AndroidEntryPoint
class DefangAccessibilityService : AccessibilityService() {

    @Inject lateinit var overlayManager: OverlayManager
    @Inject lateinit var appConfigRepo: AppConfigRepository
    @Inject lateinit var recordSession: RecordSessionUseCase
    @Inject lateinit var getTodayOpenCount: GetTodayOpenCountUseCase
    @Inject lateinit var getPersonalUsage: GetPersonalUsageUseCase
    @Inject lateinit var getDailyExtensionStatus: GetDailyExtensionStatusUseCase
    @Inject lateinit var selectContentTrack: SelectContentTrackUseCase
    @Inject lateinit var tidbitSelector: TidbitSelector
    @Inject lateinit var offlinePromptSelector: OfflinePromptSelector
    @Inject lateinit var browserUrlExtractor: BrowserUrlExtractor
    @Inject lateinit var watchedUrlRepo: WatchedUrlRepository
    @Inject lateinit var adaptiveGateRepo: AdaptiveGateRepository
    @Inject lateinit var grayscale: GrayscaleController
    @Inject lateinit var prefs: PreferencesDataStore

    private val serviceScope = CoroutineScope(Dispatchers.Main + Job())

    // Reactive in-memory cache of user-configured watched websites. Read on the
    // event thread for every browser URL, so kept off the DB — collected once
    // from Room and updated live when the user edits the list.
    @Volatile private var watchedUrls: List<WatchedUrl> = emptyList()
    @Volatile private var builtinAdultListEnabled = true

    // Current session state
    private var currentWatchedPackage: String? = null
    // For browser-domain sessions, the matched watch key (pattern); null for apps.
    private var currentWatchedPattern: String? = null
    private var currentSessionId: Long? = null
    private var sessionStartMs: Long = 0L
    private var currentTimerOverlay: SessionTimerOverlay? = null
    private var currentGateOverlay: IntentGateOverlay? = null
    private var currentEndCard: EndCardOverlay? = null
    private var currentCooldownOverlay: CooldownOverlay? = null
    private var extensionUsedThisSession = false

    // Session pause (issue #60). Screen-off, Home and leaving an evasive app
    // pause the session instead of counting it as use. Coming back within
    // PAUSE_GRACE_MS resumes without a new gate; otherwise the session ends at
    // the moment it was paused. pausedTotalMs is the closed pause time of the
    // current row (persisted on each resume); the open pause starts at pausedAtMs.
    private var pausedAtMs: Long? = null
    private var pausedTotalMs: Long = 0L
    private var pauseExpiryJob: Job? = null

    // Saves the running session's lastSeenAt, see [sessionHeartbeatLoop].
    private var heartbeatJob: Job? = null

    // Set when the limit ran out and the end card is up: time spent behind the
    // end card isn't use, so the row ends here, not when "Go home" is tapped.
    private var sessionExpiredAtMs: Long? = null

    // Packages currently showing the intent gate (prevents re-trigger on internal windows)
    private val pendingGate = mutableSetOf<String>()

    // The gate key whose gate is genuinely live right now — overlay up, or handed
    // off to the NFC scan. Cleared the instant the gate resolves or is abandoned.
    // A pendingGate entry that isn't this key is stale (a gate left unresolved,
    // e.g. the user backgrounded the NFC scan) and must not suppress a re-gate.
    private var activeGateKey: String? = null

    // Gate key → suppress-gate deadline set when the user taps "Go back" on the
    // gate. Covers only the trailing events of the browser leaving for Home.
    private val gateSuppressedUntilMs = mutableMapOf<String, Long>()

    // Browser currently being navigated off a blocked page by [leaveBlockedPage];
    // its URLs must not raise gates while the Back presses are in flight.
    private var leavingBrowserPkg: String? = null

    // Fallback for watched apps that never deliver a TYPE_WINDOW_STATE_CHANGED
    // event at all (observed with Snapchat — window is structurally normal,
    // no FLAG_SECURE, but the event simply never arrives; likely an
    // anti-accessibility-service measure on the app's part). Polls
    // UsageStatsManager for the current foreground package as a backstop.
    // Routed through the same handleForegroundChange as real accessibility
    // events — that function already de-dupes via pendingGate/currentWatchedPackage,
    // so firing on both paths for apps that DO deliver events is harmless.
    //
    // Also covers a second, unrelated gap: swiping a watched app away in the
    // task switcher removes its task without any new, different app ever
    // coming to the foreground in a way accessibility events (or the poll's
    // own MOVE_TO_FOREGROUND tracking) would catch — the session would
    // otherwise survive indefinitely. Task removal still stops the app's
    // activity, which reliably emits MOVE_TO_BACKGROUND for that specific
    // package regardless of what (if anything) becomes foreground next, so
    // that's checked for directly rather than inferred from a foreground change.
    private var foregroundPollJob: Job? = null
    private var lastUsageEventQueryMs: Long = 0L

    // Debounce for same-package session teardown. Instagram opens reels and
    // DM-shared content in a SEPARATE task, so the usage poll sees a
    // MOVE_TO_BACKGROUND for the app immediately followed by a
    // MOVE_TO_FOREGROUND for the same app. Ending the session on the bare
    // background event tears the session down and re-arms the gate on every
    // such excursion (inbox → reel → back → gate, repeat). Defer the teardown;
    // if the app returns to the foreground within the grace window the pending
    // end is cancelled and the session survives. A genuine departure (task
    // swiped away, switched to home) sees no re-foreground and ends for real.
    //
    // Also used by handleForegroundChange's direct accessibility-event path
    // (issue #20): a share sheet, camera/media picker, or permission dialog
    // briefly taking the foreground delivers a real TYPE_WINDOW_STATE_CHANGED
    // for a different package too, not just usage-stats churn, so both paths
    // share this same debounce rather than the direct path tearing down
    // instantly.
    private var pendingEndJob: Job? = null

    // Set when an NFC-mode gate hands off to NfcUnlockActivity at countdown end;
    // the NFC result broadcast invokes one of these, then both are cleared. Only
    // one gate is ever active, so a single pair suffices.
    private var pendingNfcUnlock: (() -> Unit)? = null
    private var pendingNfcGoBack: (() -> Unit)? = null

    private val nfcReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val unlock = pendingNfcUnlock
            val goBack = pendingNfcGoBack
            pendingNfcUnlock = null
            pendingNfcGoBack = null
            when (intent?.action) {
                NfcUnlock.ACTION_NFC_UNLOCKED -> unlock?.invoke()
                NfcUnlock.ACTION_NFC_GOBACK -> goBack?.invoke()
            }
        }
    }

    // Set when a QR-mode gate hands off to QrUnlockActivity (either at countdown
    // end, or immediately in bypass mode); the QR result broadcast invokes one of
    // these, then both are cleared. Only one gate is ever active, so a single
    // pair suffices. QR and NFC are mutually exclusive, so these never race the
    // NFC pair.
    private var pendingQrUnlock: (() -> Unit)? = null
    private var pendingQrGoBack: (() -> Unit)? = null

    private val qrReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            val unlock = pendingQrUnlock
            val goBack = pendingQrGoBack
            pendingQrUnlock = null
            pendingQrGoBack = null
            when (intent?.action) {
                QrUnlock.ACTION_QR_UNLOCKED -> unlock?.invoke()
                QrUnlock.ACTION_QR_GOBACK -> goBack?.invoke()
            }
        }
    }

    // Lock screen desaturation: gray goes on at screen-off so the lock screen
    // (and everything glanced at before unlocking) renders colorless; color
    // returns at unlock unless a session or gate is active.
    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            when (intent?.action) {
                Intent.ACTION_SCREEN_OFF -> serviceScope.launch {
                    grayscale.enable()
                    pauseSession("screen off")
                }
                Intent.ACTION_USER_PRESENT -> serviceScope.launch {
                    val focused = focusedAppPackage()
                    if (pausedAtMs != null && focused == currentWatchedPackage) {
                        // Unlocked straight back into the watched app
                        resumeSession()
                    } else if (currentWatchedPackage == null && pendingGate.isEmpty()) {
                        grayscale.disable()
                        // Unlocked into a watched app after its paused session
                        // expired: no window event fires for it, so gate it here.
                        if (focused != null && focused != packageName && !isTransientOverlay(focused)) {
                            handleForegroundChange(focused, null)
                        }
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        isRunning = true
        serviceScope.launch {
            // If we crashed mid-session with grayscale on, restore color now —
            // unless the device happens to be locked right now, in which case
            // recoverIfStale()'s disable() call already no-ops and this then
            // applies gray outright, so a service restart while locked can
            // never leave the lock screen in color.
            grayscale.recoverIfStale()
            if (grayscale.isDeviceLocked()) grayscale.enable()
            recoverOpenSession()
        }

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(screenReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(screenReceiver, filter)
        }

        val nfcFilter = IntentFilter().apply {
            addAction(NfcUnlock.ACTION_NFC_UNLOCKED)
            addAction(NfcUnlock.ACTION_NFC_GOBACK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(nfcReceiver, nfcFilter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(nfcReceiver, nfcFilter)
        }

        val qrFilter = IntentFilter().apply {
            addAction(QrUnlock.ACTION_QR_UNLOCKED)
            addAction(QrUnlock.ACTION_QR_GOBACK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(qrReceiver, qrFilter, RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            registerReceiver(qrReceiver, qrFilter)
        }

        lastUsageEventQueryMs = System.currentTimeMillis()
        foregroundPollJob = serviceScope.launch { pollForegroundAppLoop() }
        heartbeatJob?.cancel()
        heartbeatJob = serviceScope.launch { sessionHeartbeatLoop() }

        // Keep the watched-website cache live so edits in Settings take effect
        // without restarting the service.
        serviceScope.launch {
            watchedUrlRepo.observeAll().collect { watchedUrls = it }
        }
        serviceScope.launch {
            prefs.builtinAdultListEnabled.collect { builtinAdultListEnabled = it }
        }
    }

    override fun onUnbind(intent: Intent?): Boolean {
        isRunning = false
        foregroundPollJob?.cancel()
        foregroundPollJob = null
        return super.onUnbind(intent)
    }

    // ── Usage-stats foreground poll (fallback) ──────────────────────────────────

    private suspend fun pollForegroundAppLoop() {
        while (true) {
            delay(FOREGROUND_POLL_INTERVAL_MS)
            // Self-heals a missed SCREEN_OFF broadcast or an errant disable()
            // call: the lock screen must never sit in color for more than one
            // poll tick, independent of the usage-stats permission below.
            if (grayscale.isDeviceLocked()) grayscale.enable()
            checkEvasiveAppWindows()
            if (!UsageStatsHelper.isEnabled(this)) continue
            processUsageEventsSinceLastPoll()
        }
    }

    /**
     * Fallback for [EVASIVE_WINDOW_ONLY_PACKAGES] — apps that not only withhold
     * typeWindowStateChanged (the original Snapchat finding) but, as of writing,
     * have ALSO stopped appearing in UsageStatsManager.queryEvents() results for
     * third-party callers, despite the OS's own privileged usage-stats dump
     * (`dumpsys usagestats`) still recording their opens normally. Both prior
     * signals are self-reported/exposed at the app's discretion; getWindows()
     * is not — it reads the live window list the OS itself maintains for the
     * accessibility layer, which an app can't opt out of without breaking its
     * own rendering. Deliberately scoped to a small explicit set rather than
     * running for every app: normal apps are already covered more cheaply (and
     * with less latency) by the accessibility-event and usage-stats paths.
     */
    private fun checkEvasiveAppWindows() {
        val topPkg = focusedAppPackage() ?: return
        val current = currentWatchedPackage
        if (current in EVASIVE_WINDOW_ONLY_PACKAGES && topPkg != current && !isTransientOverlay(topPkg)) {
            // The evasive app lost focus. It sends no events of its own, so
            // without this its session ran until some other app sent one —
            // hours, or overnight (issue #60).
            if (topPkg == packageName) {
                serviceScope.launch { pauseSession("evasive app left for launcher") }
            } else if (pendingEndJob == null && pausedAtMs == null && current != null) {
                Log.d(TAG, "windowsPoll $current lost focus to $topPkg")
                scheduleSessionEnd(current)
            }
            return
        }
        if (topPkg == packageName || topPkg !in EVASIVE_WINDOW_ONLY_PACKAGES) return
        Log.d(TAG, "windowsPoll pkg=$topPkg")
        serviceScope.launch { handleForegroundChange(topPkg, null) }
    }

    /** Package of the focused app window in the OS's live window list, or null
     *  when none is focused (or window retrieval isn't available yet). */
    private fun focusedAppPackage(): String? {
        val windowList = windows
        try {
            return windowList
                .firstOrNull { it.isFocused && it.type == AccessibilityWindowInfo.TYPE_APPLICATION }
                ?.root?.packageName?.toString()
        } finally {
            windowList.forEach { it.recycle() }
        }
    }

    /**
     * Walks every usage event since the last poll tick, in order — not just the
     * final state — so a close-then-reopen of the same watched app within a
     * single poll window (e.g. swipe away in recents, immediately relaunch)
     * is seen as two distinct transitions rather than collapsed into "no change."
     */
    private suspend fun processUsageEventsSinceLastPoll() {
        val usageStatsManager =
            getSystemService(Context.USAGE_STATS_SERVICE) as? UsageStatsManager ?: return
        val now = System.currentTimeMillis()
        // Usage access can be revoked mid-loop (Settings toggle, OEM battery
        // cleanup); an uncaught exception here would kill pollForegroundAppLoop's
        // while(true) permanently, silently ending the whole fallback poll until
        // the service restarts. Skip this tick instead.
        val events = try {
            usageStatsManager.queryEvents(lastUsageEventQueryMs, now)
        } catch (e: SecurityException) {
            Log.w(TAG, "usageStatsPoll queryEvents SecurityException — usage access revoked?", e)
            return
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "usageStatsPoll queryEvents IllegalArgumentException", e)
            return
        }
        lastUsageEventQueryMs = now
        val event = UsageEvents.Event()
        while (events.hasNextEvent()) {
            events.getNextEvent(event)
            val pkg = event.packageName ?: continue
            when (event.eventType) {
                UsageEvents.Event.MOVE_TO_BACKGROUND -> {
                    // The watched app's task ending — including removal from the
                    // task switcher, which never fires a normal foreground-change
                    // event for anything else — reliably shows up here regardless
                    // of what (if anything) becomes foreground next.
                    // Paused (screen off, Home): the pause owns the ending, so a
                    // return within the grace resumes instead of re-gating.
                    if (pkg == currentWatchedPackage && pausedAtMs == null) {
                        Log.d(TAG, "usageStatsPoll backgrounded pkg=$pkg (debouncing end)")
                        scheduleSessionEnd(pkg)
                    }
                }
                UsageEvents.Event.MOVE_TO_FOREGROUND -> {
                    if (pkg == packageName) continue // our own UI, nothing to gate
                    // Volume panel, notification shade, keyboards: same transient
                    // overlays the accessibility-event path already ignores (see
                    // isTransientOverlay's call site above) — UsageStatsManager
                    // reports these as a real foreground change, which would
                    // otherwise end the session and re-arm the gate on return.
                    if (isTransientOverlay(pkg)) continue
                    Log.d(TAG, "usageStatsPoll pkg=$pkg")
                    handleForegroundChange(pkg, null)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        val pkg = event?.packageName?.toString() ?: return
        if (pkg == packageName) {
            // Ignore our own overlay windows — but when the *launcher activity*
            // comes to the foreground (user pressed home mid-session), lift
            // grayscale and pause the session (issue #60).
            if (event.eventType == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
                event.className?.toString()?.endsWith(".LauncherActivity") == true
            ) {
                serviceScope.launch {
                    pauseSession("home")
                    grayscale.disable()
                }
            }
            return
        }

        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                // Volume panel, notification shade, keyboards: windows that
                // float above the current app without it losing the foreground.
                // Treating them as app switches would end the session and lift
                // grayscale mid-use.
                if (isTransientOverlay(pkg)) return
                // The task switcher hovers over the session the same way — keep
                // the session alive and render it colorless while it's open.
                // Only when a session or gate exists — with nothing watched in
                // front, Recents stays in color (issue #101).
                if (event.className?.toString().orEmpty().contains("RecentsActivity")) {
                    if (currentWatchedPackage != null || pendingGate.isNotEmpty()) {
                        serviceScope.launch { grayscale.enable() }
                    }
                    return
                }
                Log.d(TAG, "windowState pkg=$pkg")
                val isBrowser = pkg in browserUrlExtractor.browserPackages
                // Extract URL synchronously while we still have the window context.
                // Reset the throttle so a fresh navigation always gets checked immediately.
                val browserUrl = if (isBrowser) {
                    browserUrlExtractor.resetThrottle(pkg)
                    browserUrlExtractor.extractUrl(this, pkg)
                } else null

                serviceScope.launch {
                    handleForegroundChange(pkg, browserUrl)
                    // If the URL bar wasn't populated yet (common — Chrome updates it
                    // asynchronously after the state-change event), retry once after 400 ms.
                    if (isBrowser && browserUrl == null) {
                        delay(400)
                        val retryUrl = browserUrlExtractor.extractUrl(
                            this@DefangAccessibilityService, pkg
                        )
                        if (retryUrl != null) handleBrowserUrl(pkg, retryUrl)
                    }
                }
            }

            AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED -> {
                if (pkg !in browserUrlExtractor.browserPackages) return
                // event.source is null for most WebView content changes — don't filter on it.
                // Instead, throttle: extract at most once per 600 ms.
                event.source?.recycle() // recycle if non-null, ignore otherwise
                if (browserUrlExtractor.isThrottled(pkg)) return

                val url = browserUrlExtractor.extractUrl(this, pkg)
                if (url != null) {
                    serviceScope.launch { handleBrowserUrl(pkg, url) }
                }
            }
        }
    }

    // ── Foreground change ─────────────────────────────────────────────────────

    private suspend fun handleForegroundChange(pkg: String, browserUrl: String?) {
        Log.d(TAG, "fgChange pkg=$pkg watched=$currentWatchedPackage pending=$pendingGate")
        // Lock screen / biometrics windows fire at screen-off. While paused and
        // locked they are not the user leaving the app; unlock decides.
        if (pausedAtMs != null && !isScreenUsable()) return
        // Navigating away from whatever we were watching — debounce the
        // teardown rather than ending immediately. A share sheet, camera/media
        // picker, permission dialog, etc. surfacing mid-session delivers a real
        // TYPE_WINDOW_STATE_CHANGED for a different package too; ending right
        // away tears the session down and re-arms the gate the instant it
        // returns. If the watched package comes back to the foreground within
        // the grace window, cancelPendingSessionEnd() (called below and from
        // handleBrowserUrl) drops this and the session survives.
        val leavingPkg = currentWatchedPackage
        if (pkg != leavingPkg && leavingPkg != null) {
            scheduleSessionEnd(leavingPkg)
        }

        // Browser: delegate to URL-based logic
        if (pkg in browserUrlExtractor.browserPackages) {
            if (browserUrl != null) handleBrowserUrl(pkg, browserUrl)
            return
        }

        // Regular app: look up config in DB, fall back to hardcoded default list
        val config = resolveConfig(pkg)
        if (config == null || config.tier != AppTier.WATCHED) {
            // Unwatched app in front, no session — clear any gray lingering
            // from an abandoned gate (left via notification or lock screen)
            grayscale.disable()
            if (config == null) Log.d(TAG, "no config for $pkg")
            return
        }
        if (pkg in pendingGate) {
            if (pkg == activeGateKey) { Log.d(TAG, "gate already pending for $pkg"); return }
            // Stale entry: a prior gate for this app was never resolved (typically
            // the NFC scan was backgrounded). Drop it so the gate can re-arm.
            Log.d(TAG, "clearing stale pending gate for $pkg")
            pendingGate.remove(pkg)
        }
        if (pkg == currentWatchedPackage) {
            // Session active — in-app navigation or return from home screen.
            // The app is back in front, so cancel any pending debounced teardown
            // from a separate-task excursion (Instagram reels, DM content).
            cancelPendingSessionEnd()
            if (pausedAtMs != null) resumeSession()
            // Re-apply grayscale in case the launcher lifted it.
            else grayscale.enable()
            return
        }

        val contentTrack = selectContentTrack.forPackage(pkg)

        if (config.isInCooldown) {
            Log.d(TAG, "cooldown active for $pkg until ${config.cooldownEndsAt}")
            showCooldownScreen(pkg, pattern = null, config.appLabel, contentTrack, config.cooldownEndsAt)
            return
        }

        // Adult content gets a hard short leash regardless of configured defaults
        val effectiveConfig = if (contentTrack == ContentTrack.ADULT) {
            config.copy(sessionLimitMinutes = ADULT_SESSION_LIMIT_MINUTES)
        } else config

        // A concurrent event may have claimed the gate while we were suspended
        if (pkg in pendingGate) return
        Log.d(TAG, "showing intent gate for $pkg")
        pendingGate.add(pkg)
        activeGateKey = pkg // before the async build, or the next event re-gates
        // Gray before the gate is even visible — otherwise the app flashes
        // in full color for the moment between app start and unlock
        grayscale.enable()
        showIntentGate(pkg, gateKey = pkg, pattern = null, contentTrack, effectiveConfig)
    }

    // ── Browser URL handling ──────────────────────────────────────────────────

    private suspend fun handleBrowserUrl(pkg: String, rawUrl: String) {
        if (pkg == leavingBrowserPkg) return
        val (host, path) = browserUrlExtractor.extractHostAndPath(rawUrl) ?: return

        // 1. User-configured watched sites.
        val match = matchWatchedSite(host, path)
        // 2. Built-in hardcoded adult domains — fallback, unless switched off (#90).
        val adultBuiltin = match == null && builtinAdultListEnabled &&
            selectContentTrack.forDomain(host) == ContentTrack.ADULT

        if (match == null && !adultBuiltin) {
            // Not a watched URL — end any active browser session on this browser
            if (currentWatchedPackage == pkg) endCurrentSession()
            return
        }

        val isAdult = match?.isAdult ?: true          // built-in fallback is always adult
        val watchKey = match?.pattern ?: "adult:$host"

        if (watchKey in pendingGate) {
            if (watchKey == activeGateKey) return      // gate genuinely still up
            pendingGate.remove(watchKey)               // stale — let it re-arm
        }
        if (currentWatchedPackage == pkg && currentWatchedPattern == watchKey) {
            // Same watched target still in front — keep the session and cancel any
            // debounced teardown from browser task churn.
            cancelPendingSessionEnd()
            if (pausedAtMs != null) resumeSession()
            return
        }
        if (System.currentTimeMillis() < (gateSuppressedUntilMs[watchKey] ?: 0L)) {
            // User just tapped "Go back" — the URL is still in the bar. Give them
            // time to navigate away without instantly re-firing the gate.
            return
        }

        // Switched to a different watched target inside the same browser — end old
        if (currentWatchedPackage == pkg) endCurrentSession()

        // Per-pattern cool-down (custom entries carry a real deadline)
        if (match != null && System.currentTimeMillis() < match.cooldownEndsAt) {
            Log.d(TAG, "cooldown active for $watchKey until ${match.cooldownEndsAt}")
            val track = if (isAdult) ContentTrack.ADULT else ContentTrack.GENERAL
            showCooldownScreen(pkg, watchKey, match.label, track, match.cooldownEndsAt)
            return
        }

        val track = if (isAdult) ContentTrack.ADULT else ContentTrack.GENERAL
        val sessionLimit = if (isAdult) ADULT_SESSION_LIMIT_MINUTES else 15
        val config = defaultBrowserConfig(pkg).copy(
            appLabel = match?.label ?: "Browser",
            sessionLimitMinutes = sessionLimit,
        )

        // A concurrent event may have claimed the gate while we were suspended
        if (watchKey in pendingGate) return
        Log.d(TAG, "showing intent gate for $watchKey (adult=$isAdult)")
        pendingGate.add(watchKey)
        activeGateKey = watchKey // before the async build, or the next event re-gates
        grayscale.enable() // gray before the gate is visible, as in the app path
        showIntentGate(pkg, gateKey = watchKey, pattern = watchKey, track, config)
    }

    /** The user's watched site for this address. When more than one matches, the
     *  most specific wins (longest path, then adult). */
    private fun matchWatchedSite(host: String, path: String): WatchedUrl? =
        watchedUrls
            .filter { it.enabled && it.matches(host, path) }
            .maxWithOrNull(compareBy({ it.pathPrefix.length }, { it.isAdult }))

    private fun isBlockedUrl(rawUrl: String): Boolean {
        val (host, path) = browserUrlExtractor.extractHostAndPath(rawUrl) ?: return false
        return matchWatchedSite(host, path) != null ||
            (builtinAdultListEnabled && selectContentTrack.forDomain(host) == ContentTrack.ADULT)
    }

    // ── Intent gate ───────────────────────────────────────────────────────────

    /**
     * [gateKey] identifies the gate for dedup/suppression — the package for apps,
     * the watch pattern for browser domains. [pattern] is the browser watch
     * pattern (null for apps) recorded on the session so cool-down is keyed
     * per-domain rather than per-browser-package.
     */
    private fun showIntentGate(
        pkg: String,
        gateKey: String,
        pattern: String?,
        contentTrack: ContentTrack,
        config: AppConfig,
    ) {
        serviceScope.launch {
            // NFC-tag unlock replaces the slide for app gates (not browser-URL
            // gates — relaunching a browser can't restore the page) when the user
            // has enabled it, registered a tag, and NFC is currently on.
            val nfcMode = pattern == null &&
                prefs.nfcUnlockEnabled.first() &&
                prefs.nfcTagUid.first() != null &&
                NfcUnlock.isUsable(this@DefangAccessibilityService)

            // QR/barcode unlock — mutually exclusive with NFC, same app-only
            // guard. The scan mode decides whether the scan waits out the
            // countdown (AFTER_COUNTDOWN) or replaces the wait entirely (IMMEDIATE).
            val qrEnabled = pattern == null &&
                prefs.qrUnlockEnabled.first() &&
                prefs.qrValue.first() != null &&
                QrUnlock.hasCamera(this@DefangAccessibilityService)
            val qrScanMode = prefs.qrScanMode.first()
            val qrAfterCountdown = qrEnabled && qrScanMode == QrScanMode.AFTER_COUNTDOWN
            val qrImmediate = qrEnabled && qrScanMode == QrScanMode.IMMEDIATE

            // Math-problem unlock — combines with NFC and/or QR (solve it, then
            // scan/tap) or stands alone. No hardware and no handoff of its own, so
            // it needs no app-only guard and covers browser-URL gates too.
            val mathMode = prefs.mathUnlockEnabled.first()
            val mathDifficulty = prefs.mathDifficulty.first()

            // Bypass mode: no countdown, no overlay — cover the screen with the
            // scanner straight away. Grayscale stays on so the feed never flashes.
            // Impossible when combined with math (nothing would host the problem);
            // the settings side already forces AFTER_COUNTDOWN in that case, this
            // is the defensive backstop.
            if (qrImmediate && !mathMode) {
                grayscale.enable()
                activeGateKey = gateKey
                handOffToQrUnlock(pkg, pattern, config, contentTrack, gateKey)
                Log.d(TAG, "qr immediate handoff for $gateKey")
                return@launch
            }

            // Adaptive gate threshold (issue #16, opt-in): reopening this gate
            // frequently raises its delay on top of the configured base, decaying
            // back down as reopening slows. Recorded on this attempt (gate
            // shown), not on a successful unlock — that's the reopening behavior
            // being targeted.
            val adaptiveOn = prefs.adaptiveGateEnabled.first()
            val adaptiveBonusSeconds = if (adaptiveOn) {
                val level = adaptiveGateRepo.recordOpenAndGetLevel(
                    gateKey, ADAPTIVE_ESCALATE_WINDOW_MS, ADAPTIVE_DECAY_INTERVAL_MS, ADAPTIVE_MAX_LEVEL,
                )
                level * prefs.adaptiveGateStrength.first()
            } else 0

            val opensToday = getTodayOpenCount.count()
            val personalLine = personalTidbit(pkg, pattern, config.appLabel)
            currentGateOverlay = IntentGateOverlay(
                context = this@DefangAccessibilityService.withAppLanguage(),
                contentTrack = contentTrack,
                tidbitSelector = tidbitSelector,
                offlinePrompt = offlinePromptSelector.next(),
                delaySeconds = config.gateDelaySeconds + adaptiveBonusSeconds,
                adaptiveBonusSeconds = adaptiveBonusSeconds,
                opensToday = opensToday,
                personalLine = personalLine,
                nfcMode = nfcMode,
                qrMode = qrAfterCountdown,
                mathMode = mathMode,
                mathDifficulty = mathDifficulty,
                onTimerFinished = {
                    // Re-assert grayscale the moment the wait ends, while the gate
                    // still fully covers the screen, so the feed is already gray
                    // when the app reveals it — no color flash on the way in.
                    serviceScope.launch { grayscale.enable() }
                    // When math is also enabled, the overlay reveals the keypad
                    // instead (see IntentGateOverlay.onTimerElapsed) and the
                    // handoff below waits for a correct answer via onIntentDeclared.
                    if (!mathMode) {
                        if (nfcMode) {
                            handOffToNfcUnlock(pkg, pattern, config, contentTrack, gateKey)
                        } else if (qrAfterCountdown) {
                            handOffToQrUnlock(pkg, pattern, config, contentTrack, gateKey)
                        }
                    }
                },
                onIntentDeclared = { intent ->
                    // A correct math answer, combined with NFC/QR, triggers the
                    // handoff rather than completing the gate directly.
                    when {
                        mathMode && nfcMode ->
                            handOffToNfcUnlock(pkg, pattern, config, contentTrack, gateKey)
                        mathMode && qrAfterCountdown ->
                            handOffToQrUnlock(pkg, pattern, config, contentTrack, gateKey)
                        else ->
                            completeGateUnlock(pkg, pattern, intent, config, contentTrack, gateKey)
                    }
                },
                onGoBack = { completeGateGoBack(gateKey, pkg, pattern) },
            )
            overlayManager.showFullscreen(currentGateOverlay!!.view)
            activeGateKey = gateKey
            Log.d(TAG, "gate overlay shown for $gateKey (nfc=$nfcMode qr=$qrAfterCountdown math=$mathMode)")
        }
    }

    /**
     * Hand off a gate to [NfcUnlockActivity]: arm the result callbacks, drop any
     * gate overlay, background the watched app, then launch the tag-scan screen.
     * Used both by the math-less NFC path (from onTimerFinished) and the
     * math+NFC combo (from onIntentDeclared, once the problem is solved). The
     * unlock relaunches the app afterwards ([completeGateUnlock] relaunchApp =
     * true) — the scan activity is on top, so the app is no longer foreground.
     */
    private fun handOffToNfcUnlock(
        pkg: String,
        pattern: String?,
        config: AppConfig,
        contentTrack: ContentTrack,
        gateKey: String,
    ) {
        pendingNfcUnlock = {
            completeGateUnlock(pkg, pattern, "nfc", config, contentTrack, gateKey,
                relaunchApp = true)
        }
        pendingNfcGoBack = { completeGateGoBack(gateKey, pkg, pattern) }
        overlayManager.dismissFullscreen()
        // Send the watched app to the background first. Some apps (Snapchat)
        // otherwise keep "top resumed activity" status, and the platform then
        // refuses our NFC reader mode even though our scan screen is on top
        // ("Reader mode Binder was never registered"). Home always wins;
        // launching the scanner from the home state gives it a clean foreground.
        // The unlock relaunches the app afterwards regardless.
        goHome()
        serviceScope.launch {
            delay(NFC_HANDOFF_HOME_SETTLE_MS)
            launchNfcUnlock(config.appLabel)
        }
    }

    /**
     * Hand off a QR gate to [QrUnlockActivity]: arm the result callbacks, drop any
     * gate overlay, background the watched app, then launch the scanner. Used both
     * by the bypass path (immediately) and the after-countdown path (from
     * onTimerFinished). The unlock relaunches the app afterwards
     * ([completeGateUnlock] relaunchApp = true) — the scan activity is on top, so
     * the app is no longer foreground. Reuses the NFC home-settle delay: same
     * purpose, letting Home settle so the scanner comes up as a clean foreground.
     */
    private fun handOffToQrUnlock(
        pkg: String,
        pattern: String?,
        config: AppConfig,
        contentTrack: ContentTrack,
        gateKey: String,
    ) {
        pendingQrUnlock = {
            completeGateUnlock(pkg, pattern, "qr", config, contentTrack, gateKey,
                relaunchApp = true)
        }
        pendingQrGoBack = { completeGateGoBack(gateKey, pkg, pattern) }
        overlayManager.dismissFullscreen()
        goHome()
        serviceScope.launch {
            delay(NFC_HANDOFF_HOME_SETTLE_MS)
            launchQrUnlock(config.appLabel)
        }
    }

    /**
     * Shared unlock path for both the slide gate and the NFC tag scan.
     *
     * [relaunchApp] is set for the NFC path: the tag-scan activity was on top, so
     * the watched app is no longer foreground and finishing the scan lands on the
     * home screen (seen on Samsung). Relaunch it explicitly. The slide path leaves
     * the app foreground under the overlay, so it must NOT relaunch (that would
     * reset the app to its launch screen). startSession sets currentWatchedPackage
     * first, so the relaunch's foreground event is treated as an active session,
     * not a fresh gate.
     */
    private fun completeGateUnlock(
        pkg: String,
        pattern: String?,
        intent: String?,
        config: AppConfig,
        contentTrack: ContentTrack,
        gateKey: String,
        relaunchApp: Boolean = false,
    ) {
        pendingGate.remove(gateKey)
        if (activeGateKey == gateKey) activeGateKey = null
        currentGateOverlay?.cancel()
        overlayManager.dismissFullscreen()
        serviceScope.launch {
            startSession(pkg, pattern, intent, config.sessionLimitMinutes,
                config.cooldownMinutes, contentTrack)
            if (relaunchApp) {
                packageManager.getLaunchIntentForPackage(pkg)?.let {
                    it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    startActivity(it)
                }
            }
        }
    }

    /** Shared "Go back" path for both the slide gate and the NFC tag scan. */
    private fun completeGateGoBack(gateKey: String, pkg: String, pattern: String?) {
        pendingGate.remove(gateKey)
        if (activeGateKey == gateKey) activeGateKey = null
        currentGateOverlay?.cancel()
        overlayManager.dismissAll()
        if (pattern == null) exitWatchedApp(pkg) else leaveBlockedPage(gateKey, pkg)
    }

    /**
     * "Go back" from a site gate (issue #105): going Home alone leaves the page in
     * the tab, one tap from the user. Press the system Back button until the
     * address bar no longer shows a blocked page, then exit the browser. Works in
     * any browser; the cap covers history that is blocked pages all the way down.
     */
    private fun leaveBlockedPage(gateKey: String, pkg: String) {
        leavingBrowserPkg = pkg
        serviceScope.launch {
            try {
                for (press in 1..MAX_BACK_PRESSES) {
                    delay(BACK_SETTLE_MS) // overlay gone / previous page loaded
                    // Back may have closed the tab and left the browser
                    if (focusedAppPackage() != pkg) break
                    // First press is unconditional: the gate proved the page is blocked
                    if (press > 1) {
                        val url = browserUrlExtractor.extractUrl(this@DefangAccessibilityService, pkg)
                        if (url == null || !isBlockedUrl(url)) break
                    }
                    performGlobalAction(GLOBAL_ACTION_BACK)
                }
                gateSuppressedUntilMs[gateKey] = System.currentTimeMillis() + GO_BACK_SUPPRESS_MS
                exitWatchedApp(pkg)
            } finally {
                leavingBrowserPkg = null
            }
        }
    }

    /** Launches the tag-scan screen; its result comes back via [nfcReceiver]. */
    private fun launchNfcUnlock(appLabel: String) {
        startActivity(
            Intent(this, NfcUnlockActivity::class.java).apply {
                putExtra(NfcUnlock.EXTRA_MODE, NfcUnlock.MODE_UNLOCK)
                putExtra(NfcUnlock.EXTRA_APP_LABEL, appLabel)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    /** Launches the QR scan screen; its result comes back via [qrReceiver]. */
    private fun launchQrUnlock(appLabel: String) {
        startActivity(
            Intent(this, QrUnlockActivity::class.java).apply {
                putExtra(QrUnlock.EXTRA_MODE, QrUnlock.MODE_UNLOCK)
                putExtra(QrUnlock.EXTRA_APP_LABEL, appLabel)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
        )
    }

    // ── Session ───────────────────────────────────────────────────────────────

    private suspend fun startSession(
        pkg: String,
        pattern: String?,
        intentDeclared: String?,
        sessionLimitMinutes: Int,
        cooldownMinutes: Int,
        contentTrack: ContentTrack,
    ) {
        // A→B faster than the end debounce (quick NFC/QR unlock, browser
        // target) leaves A's pending end skipping because B is now current —
        // close A here or its row stays open forever (issue #44).
        currentSessionId?.let {
            recordSession.end(it, extensionUsedThisSession, sessionEndTime(), pausedMsAtEnd())
        }
        clearPauseState()
        val sessionId = recordSession.start(pkg, intentDeclared, pattern)
        currentSessionId = sessionId
        currentWatchedPackage = pkg
        currentWatchedPattern = pattern
        sessionStartMs = System.currentTimeMillis()
        extensionUsedThisSession = false
        grayscale.enable()

        attachTimerOverlay(
            pkg, pattern, sessionId,
            remainingMs = sessionLimitMinutes * 60_000L,
            cooldownMinutes, contentTrack,
        )
    }

    /**
     * Builds and shows the session HUD, wired to end the session normally when
     * [remainingMs] elapses. Shared by [startSession] (full configured limit)
     * and [recoverOpenSession] (whatever time was left when the service died).
     */
    private fun attachTimerOverlay(
        pkg: String,
        pattern: String?,
        sessionId: Long,
        remainingMs: Long,
        cooldownMinutes: Int,
        contentTrack: ContentTrack,
    ) {
        currentTimerOverlay = SessionTimerOverlay(
            context = this.withAppLanguage(),
            sessionLimitMs = remainingMs,
            onSessionExpired = {
                serviceScope.launch {
                    onSessionExpired(pkg, pattern, sessionId, cooldownMinutes, contentTrack)
                }
            },
        )
        overlayManager.showHud(currentTimerOverlay!!.view)
    }

    /**
     * Recovers a session left open by an unexpected process death (issue #20):
     * without this, the service comes back with no in-memory session state,
     * the watched app is still in the foreground, and the next foreground
     * event re-gates from scratch with the full configured limit — the app
     * appears to "reset" mid-session, looping forever. Runs once per
     * onServiceConnected(); a no-op when there's nothing to recover (including
     * when retention is DONT_TRACK, since no row was ever written for such a
     * session — recovery has nothing to read).
     *
     * An open row alone doesn't mean the user is still in that app (issue
     * #44): the live focused window decides, see [SessionRecovery]. Older open
     * rows are leaks and are closed at their limit.
     */
    private suspend fun recoverOpenSession() {
        val openSessions = recordSession.getOpenSessions()
        val open = openSessions.firstOrNull() ?: return
        val now = System.currentTimeMillis()

        openSessions.drop(1).forEach { orphan ->
            val (orphanConfig, _) = recoveryConfig(orphan.packageName, orphan.watchedPattern)
            val endTime = SessionRecovery.cappedEnd(
                orphan.startTime, orphanConfig.sessionLimitMinutes * 60_000L, now, orphan.pausedMs,
                orphan.lastSeenAt,
            )
            Log.d(TAG, "closing leaked session id=${orphan.id} pkg=${orphan.packageName}")
            recordSession.end(orphan.id, orphan.extensionUsed, endTime)
        }

        val pkg = open.packageName
        val pattern = open.watchedPattern
        val (effectiveConfig, contentTrack) = recoveryConfig(pkg, pattern)
        val limitMs = effectiveConfig.sessionLimitMinutes * 60_000L
        // Unknown focus (null) counts as not in front: the worst case is one
        // fresh gate, never a bogus end card.
        val inFront = focusedAppPackage() == pkg

        val action = SessionRecovery.decide(
            open.startTime, limitMs, now, inFront, open.pausedMs, open.lastSeenAt, PAUSE_GRACE_MS,
        )
        when (action) {
            is RecoveryAction.Close -> {
                Log.d(TAG, "closing stale open session pkg=$pkg (inFront=$inFront)")
                recordSession.end(open.id, open.extensionUsed, action.endTime)
                // Still in the app after a long gap: no window event will fire
                // for it, so gate it here. If locked, the unlock does this.
                if (inFront && isScreenUsable()) {
                    if (pattern == null) {
                        handleForegroundChange(pkg, null)
                    } else {
                        browserUrlExtractor.extractUrl(this, pkg)?.let { handleBrowserUrl(pkg, it) }
                    }
                }
            }
            RecoveryAction.ExpireNow -> {
                // The limit was already used up when the service died — go
                // straight to the normal expiry flow instead of resuming a HUD
                // with negative/zero time on it. The end card shows at most
                // the limit, not however long the service was gone.
                currentSessionId = open.id
                currentWatchedPackage = pkg
                currentWatchedPattern = pattern
                sessionStartMs = open.startTime
                pausedTotalMs = open.pausedMs
                extensionUsedThisSession = open.extensionUsed
                onSessionExpired(
                    pkg, pattern, open.id, effectiveConfig.cooldownMinutes, contentTrack,
                    expiredAtMs = SessionRecovery.cappedEnd(
                        open.startTime, limitMs, now, open.pausedMs, open.lastSeenAt,
                    ),
                )
            }
            is RecoveryAction.Resume -> {
                Log.d(TAG, "recovered open session pkg=$pkg pattern=$pattern remainingMs=${action.remainingMs}")
                currentSessionId = open.id
                currentWatchedPackage = pkg
                currentWatchedPattern = pattern
                sessionStartMs = open.startTime
                pausedTotalMs = action.pausedMs
                extensionUsedThisSession = open.extensionUsed
                recordSession.saveProgress(open.id, now, pausedTotalMs)
                grayscale.enable()
                attachTimerOverlay(
                    pkg, pattern, open.id,
                    remainingMs = action.remainingMs,
                    effectiveConfig.cooldownMinutes, contentTrack,
                )
            }
        }
    }

    /** Session config and content track for a recovered row, matching what
     *  the gate would have applied when it was opened. */
    private suspend fun recoveryConfig(pkg: String, pattern: String?): Pair<AppConfig, ContentTrack> {
        val contentTrack = if (pattern == null) {
            selectContentTrack.forPackage(pkg)
        } else {
            val match = watchedUrlRepo.observeAll().first().firstOrNull { it.pattern == pattern }
            if (match?.isAdult == true || pattern.startsWith("adult:")) ContentTrack.ADULT
            else ContentTrack.GENERAL
        }

        val baseConfig = if (pattern == null) resolveConfig(pkg) else null
        val config = baseConfig ?: defaultBrowserConfig(pkg)
        val effectiveConfig = if (contentTrack == ContentTrack.ADULT) {
            config.copy(sessionLimitMinutes = ADULT_SESSION_LIMIT_MINUTES)
        } else config
        return effectiveConfig to contentTrack
    }

    private suspend fun onSessionExpired(
        pkg: String,
        pattern: String?,
        sessionId: Long,
        cooldownMinutes: Int,
        contentTrack: ContentTrack,
        expiredAtMs: Long = System.currentTimeMillis(),
    ) {
        currentTimerOverlay?.cancel()
        overlayManager.dismissHud()
        grayscale.disable() // end card and home screen render in color

        sessionExpiredAtMs = expiredAtMs
        recordSession.saveProgress(sessionId, expiredAtMs, pausedTotalMs)
        val durationMs = expiredAtMs - sessionStartMs - pausedTotalMs
        val config = resolveConfig(pkg) ?: defaultBrowserConfig(pkg)
        // No "more time" for the adult track — a 10-minute extension on a
        // 1-minute session would defeat the short leash entirely
        val extensionAvailable = contentTrack != ContentTrack.ADULT &&
            getDailyExtensionStatus.isExtensionAvailable()
        offlinePromptSelector.resetSession()

        currentEndCard = EndCardOverlay(
            context = this.withAppLanguage(),
            appLabel = config.appLabel,
            sessionDurationMs = durationMs,
            intentDeclared = null,
            tidbit = personalTidbit(pkg, pattern, config.appLabel)
                ?: tidbitSelector.next(contentTrack),
            offlinePrompt = offlinePromptSelector.next(),
            extensionAvailable = extensionAvailable,
            onRequestExtension = { reason ->
                serviceScope.launch {
                    handleExtensionRequest(pkg, pattern, sessionId, cooldownMinutes, contentTrack, reason)
                }
            },
            onGoHome = {
                serviceScope.launch {
                    endCurrentSession()
                    startCooldown(pkg, pattern, cooldownMinutes)
                    overlayManager.dismissAll()
                    goHome()
                }
            },
            onAnotherPrompt = {
                currentEndCard?.updateOfflinePrompt(offlinePromptSelector.next())
            },
        )
        overlayManager.showFullscreen(currentEndCard!!.view)
    }

    private suspend fun handleExtensionRequest(
        pkg: String,
        pattern: String?,
        sessionId: Long,
        cooldownMinutes: Int,
        contentTrack: ContentTrack,
        reason: String,
    ) {
        extensionUsedThisSession = true
        recordSession.end(sessionId, extensionUsed = true, sessionEndTime(), pausedMsAtEnd())
        clearPauseState()

        val newSessionId = recordSession.startExtension(pkg, sessionId, reason, pattern)
        currentSessionId = newSessionId
        sessionStartMs = System.currentTimeMillis()

        currentEndCard?.cancel()
        overlayManager.dismissFullscreen()
        grayscale.enable() // back into the watched app for the extension

        currentTimerOverlay = SessionTimerOverlay(
            context = this.withAppLanguage(),
            sessionLimitMs = EXTENSION_MS,
            onSessionExpired = {
                serviceScope.launch {
                    onSessionExpiredNoExtension(pkg, pattern, newSessionId, cooldownMinutes, contentTrack)
                }
            },
        )
        overlayManager.showHud(currentTimerOverlay!!.view)
    }

    /**
     * A line from the user's own numbers for this app/site (see
     * [TidbitSelector.personal]), or null — always when the setting is off,
     * most of the time otherwise — to show the usual tidbit. Sites are named by their watched-URL label, not "Browser".
     */
    private suspend fun personalTidbit(pkg: String, pattern: String?, fallbackLabel: String): String? {
        if (!prefs.personalTidbitsEnabled.first()) return null
        val label = pattern?.let { p ->
            watchedUrlRepo.observeAll().first().firstOrNull { it.pattern == p }?.label
        } ?: fallbackLabel
        return tidbitSelector.personal(label, getPersonalUsage.forKey(pkg, pattern))
    }

    private suspend fun onSessionExpiredNoExtension(
        pkg: String,
        pattern: String?,
        sessionId: Long,
        cooldownMinutes: Int,
        contentTrack: ContentTrack,
    ) {
        currentTimerOverlay?.cancel()
        overlayManager.dismissHud()
        grayscale.disable()
        val expiredAtMs = System.currentTimeMillis()
        sessionExpiredAtMs = expiredAtMs
        recordSession.saveProgress(sessionId, expiredAtMs, pausedTotalMs)
        val durationMs = expiredAtMs - sessionStartMs - pausedTotalMs
        val config = resolveConfig(pkg) ?: defaultBrowserConfig(pkg)
        offlinePromptSelector.resetSession()

        currentEndCard = EndCardOverlay(
            context = this.withAppLanguage(),
            appLabel = config.appLabel,
            sessionDurationMs = durationMs,
            intentDeclared = null,
            tidbit = personalTidbit(pkg, pattern, config.appLabel)
                ?: tidbitSelector.next(contentTrack),
            offlinePrompt = offlinePromptSelector.next(),
            extensionAvailable = false,
            onRequestExtension = {},
            onGoHome = {
                serviceScope.launch {
                    endCurrentSession()
                    startCooldown(pkg, pattern, cooldownMinutes)
                    overlayManager.dismissAll()
                    goHome()
                }
            },
            onAnotherPrompt = {
                currentEndCard?.updateOfflinePrompt(offlinePromptSelector.next())
            },
        )
        overlayManager.showFullscreen(currentEndCard!!.view)
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    // Installed keyboard packages — an IME opening inside a watched app fires
    // TYPE_WINDOW_STATE_CHANGED just like an app switch would
    private val imePackages: Set<String> by lazy {
        (getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager)
            .inputMethodList.map { it.packageName }.toSet()
    }

    private fun isTransientOverlay(pkg: String): Boolean =
        pkg == "com.android.systemui" || pkg in imePackages

    /**
     * Looks up app config in Room; falls back to the hardcoded default watched list
     * for packages not yet seeded (e.g. cold start before LauncherViewModel runs).
     */
    private suspend fun resolveConfig(pkg: String): AppConfig? {
        val fromDb = appConfigRepo.getConfig(pkg)?.toDomain()
        if (fromDb != null) return fromDb
        if (pkg in DEFAULT_WATCHED_PACKAGES) {
            return AppConfig(
                packageName = pkg,
                appLabel = pkg,
                tier = AppTier.WATCHED,
                sessionLimitMinutes = 15,
                cooldownMinutes = 30,
                gateDelaySeconds = 8,
                cooldownEndsAt = 0L,
            )
        }
        return null
    }

    /**
     * Synthetic config used when the "watched package" is a browser (built-in
     * adult domain or a user-configured watched site). Browsers never get an
     * AppConfigEntity row of their own, so this reads the same global defaults
     * the user edits in Settings instead of hardcoding them — otherwise a
     * changed gate-delay setting would silently never apply to sites.
     */
    private suspend fun defaultBrowserConfig(pkg: String) = AppConfig(
        packageName = pkg,
        appLabel = "Browser",
        tier = AppTier.WATCHED,
        sessionLimitMinutes = prefs.sessionLimitMinutes.first(),
        cooldownMinutes = prefs.cooldownMinutes.first(),
        gateDelaySeconds = prefs.gateDelaySeconds.first(),
        cooldownEndsAt = 0L,
    )

    /**
     * Defers a session teardown by [SESSION_END_DEBOUNCE_MS]. If the same app
     * comes back to the foreground within that window, [cancelPendingSessionEnd]
     * (called from handleForegroundChange) drops this and the session lives on.
     */
    private fun scheduleSessionEnd(pkg: String) {
        pendingEndJob?.cancel()
        pendingEndJob = serviceScope.launch {
            delay(SESSION_END_DEBOUNCE_MS)
            pendingEndJob = null
            // Still the watched app and it never returned to the foreground —
            // the app really left. End for real.
            if (pkg == currentWatchedPackage) {
                Log.d(TAG, "debounced session end pkg=$pkg")
                endCurrentSession()
            }
        }
    }

    private fun cancelPendingSessionEnd() {
        pendingEndJob?.cancel()
        pendingEndJob = null
    }

    private suspend fun endCurrentSession() {
        // Called from the debounce job (already nulled itself) and from every
        // other teardown path; clear any stale pending end so it can't fire late.
        cancelPendingSessionEnd()
        grayscale.disable()
        currentSessionId?.let { id ->
            recordSession.end(id, extensionUsedThisSession, sessionEndTime(), pausedMsAtEnd())
            UsageWidgetProvider.requestRefresh(this)
        }
        clearPauseState()
        currentSessionId = null
        currentWatchedPackage = null
        currentWatchedPattern = null
        currentTimerOverlay?.cancel()
        currentTimerOverlay = null
        currentGateOverlay?.cancel()
        currentGateOverlay = null
        currentEndCard?.cancel()
        currentEndCard = null
        currentCooldownOverlay?.cancel()
        currentCooldownOverlay = null
        overlayManager.dismissAll()
    }

    // ── Session pause (issue #60) ─────────────────────────────────────────────

    /** Where the current row ends: the pause moment if paused (the pause
     *  wasn't use), the expiry if the end card is up, else now. */
    private fun sessionEndTime(): Long =
        pausedAtMs ?: sessionExpiredAtMs ?: System.currentTimeMillis()

    /** Closed pause time to store on the row. An open pause needs no entry:
     *  the row ends at [pausedAtMs]. */
    private fun pausedMsAtEnd(): Long = pausedTotalMs

    private fun clearPauseState() {
        pauseExpiryJob?.cancel()
        pauseExpiryJob = null
        pausedAtMs = null
        pausedTotalMs = 0L
        sessionExpiredAtMs = null
    }

    /** Screen on and unlocked — the user can actually see the app. */
    private fun isScreenUsable(): Boolean {
        val power = getSystemService(POWER_SERVICE) as? PowerManager
        return power?.isInteractive != false && !grayscale.isDeviceLocked()
    }

    /**
     * Saves every [HEARTBEAT_INTERVAL_MS] that the current session is in use,
     * so that after a process death [recoverOpenSession] knows when the counting
     * stopped (issue #110). Silent while paused or behind the end card: those
     * already saved the moment use ended.
     */
    private suspend fun sessionHeartbeatLoop() {
        while (true) {
            delay(HEARTBEAT_INTERVAL_MS)
            val id = currentSessionId ?: continue
            if (pausedAtMs != null || sessionExpiredAtMs != null) continue
            recordSession.saveProgress(id, System.currentTimeMillis(), pausedTotalMs)
        }
    }

    private fun pauseSession(reason: String) {
        val sessionId = currentSessionId ?: return
        if (currentWatchedPackage == null) return
        // Behind the end card the row already stopped at the expiry
        if (pausedAtMs != null || sessionExpiredAtMs != null) return
        Log.d(TAG, "pause session pkg=$currentWatchedPackage ($reason)")
        val pausedAt = System.currentTimeMillis()
        pausedAtMs = pausedAt
        val pausedBefore = pausedTotalMs
        serviceScope.launch { recordSession.saveProgress(sessionId, pausedAt, pausedBefore) }
        cancelPendingSessionEnd()
        currentTimerOverlay?.pause()
        pauseExpiryJob?.cancel()
        pauseExpiryJob = serviceScope.launch {
            delay(PAUSE_GRACE_MS)
            pauseExpiryJob = null
            Log.d(TAG, "pause grace expired pkg=$currentWatchedPackage, ending at pause")
            endCurrentSession()
        }
    }

    private suspend fun resumeSession() {
        val pausedAt = pausedAtMs ?: return
        // The window poll still sees the app focused behind the lock screen
        if (!isScreenUsable()) return
        pauseExpiryJob?.cancel()
        pauseExpiryJob = null
        val now = System.currentTimeMillis()
        pausedTotalMs += now - pausedAt
        pausedAtMs = null
        Log.d(TAG, "resume session pkg=$currentWatchedPackage pausedTotalMs=$pausedTotalMs")
        currentSessionId?.let { recordSession.saveProgress(it, now, pausedTotalMs) }
        currentTimerOverlay?.resume()
        grayscale.enable()
    }

    /**
     * Writes the cool-down deadline. Browser-domain sessions ([pattern] set) key
     * it per-pattern in the watched-URL table; app sessions key it per-package.
     */
    private suspend fun startCooldown(pkg: String, pattern: String?, cooldownMinutes: Int) {
        val endsAt = System.currentTimeMillis() + cooldownMinutes * 60_000L
        if (pattern != null) watchedUrlRepo.setCooldown(pattern, endsAt)
        else appConfigRepo.setCooldown(pkg, endsAt)
    }

    /**
     * [pattern] is the browser watch pattern (null for apps): on expiry an app
     * re-runs the foreground flow, while a browser re-reads the current URL so
     * the gate can fire for the page still on screen.
     */
    private fun showCooldownScreen(
        pkg: String,
        pattern: String?,
        label: String,
        track: ContentTrack,
        cooldownEndsAt: Long,
    ) {
        serviceScope.launch {
            currentCooldownOverlay?.cancel()
            currentCooldownOverlay = CooldownOverlay(
                context = this@DefangAccessibilityService.withAppLanguage(),
                appLabel = label,
                cooldownEndsAt = cooldownEndsAt,
                tidbit = personalTidbit(pkg, pattern, label) ?: tidbitSelector.next(track),
                onGoHome = {
                    currentCooldownOverlay?.cancel()
                    currentCooldownOverlay = null
                    overlayManager.dismissFullscreen()
                    goHome()
                },
                onExpired = {
                    // Cool-down ran out while staring at the screen — drop the
                    // lockout and run the normal gate flow for what's beneath.
                    currentCooldownOverlay?.cancel()
                    currentCooldownOverlay = null
                    overlayManager.dismissFullscreen()
                    serviceScope.launch {
                        if (pattern != null) {
                            val url = browserUrlExtractor.extractUrl(
                                this@DefangAccessibilityService, pkg
                            )
                            if (url != null) handleBrowserUrl(pkg, url)
                        } else {
                            handleForegroundChange(pkg, null)
                        }
                    }
                },
            )
            overlayManager.showFullscreen(currentCooldownOverlay!!.view)
        }
    }

    private fun goHome() {
        startActivity(Intent(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        })
    }

    /**
     * "Go back" from the gate: the watched app is already in the foreground, so
     * leaving the gate has to actively exit it — otherwise it just sits behind
     * the launcher, still open and mid-feed for the next glance. Home moves it
     * to the back; killBackgroundProcesses (which only bites once a process is
     * backgrounded) then stops it, so returning to it starts fresh and re-arms
     * the gate rather than dropping the user back where they were.
     */
    private fun exitWatchedApp(pkg: String) {
        goHome()
        serviceScope.launch {
            delay(GO_HOME_SETTLE_MS)
            runCatching {
                (getSystemService(ACTIVITY_SERVICE) as ActivityManager)
                    .killBackgroundProcesses(pkg)
            }
        }
    }

    override fun onInterrupt() {
        overlayManager.dismissAll()
        // Overlays are gone — drop the gate bookkeeping too so a re-open re-arms.
        pendingGate.clear()
        activeGateKey = null
        pendingNfcUnlock = null
        pendingNfcGoBack = null
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        foregroundPollJob?.cancel()
        foregroundPollJob = null
        heartbeatJob?.cancel()
        heartbeatJob = null
        runCatching { unregisterReceiver(screenReceiver) }
        runCatching { unregisterReceiver(nfcReceiver) }
        runCatching { unregisterReceiver(qrReceiver) }
        runBlocking { endCurrentSession() }
    }

    companion object {
        private const val TAG = "DefangSvc"

        /** Cadence for the usage-stats foreground poll fallback. */
        const val FOREGROUND_POLL_INTERVAL_MS = 2_000L

        /**
         * Grace period before a usage-poll MOVE_TO_BACKGROUND actually tears
         * down a session. MUST exceed [FOREGROUND_POLL_INTERVAL_MS] so a
         * same-app re-foreground landing in the next poll batch can cancel the
         * teardown. Covers Instagram opening reels / DM content in a separate task.
         */
        const val SESSION_END_DEBOUNCE_MS = 3_000L

        /**
         * True while the system holds a live binding to this service. The
         * secure setting alone can lie: after an `adb install -r` the service
         * can be listed as enabled yet sit dead in the accessibility manager
         * ("Crashed services") until it is toggled off and on again.
         */
        @Volatile
        var isRunning: Boolean = false
            private set

        /** Hard session limit for adult content, overriding configured defaults. */
        const val ADULT_SESSION_LIMIT_MINUTES = 1

        /** Length of the one daily "more time" extension. */
        const val EXTENSION_MS = SessionDuration.EXTENSION_MS

        /** How long a paused session (screen off, Home) can wait for the user
         *  to come back before it ends, at the pause moment (issue #60). */
        const val PAUSE_GRACE_MS = 5 * 60_000L

        /** How often a running session saves that it is still in use. Also the
         *  most use that can be lost when the process dies (issue #110). */
        const val HEARTBEAT_INTERVAL_MS = 15_000L

        /**
         * Adaptive gate threshold (issue #16) tuning. Reopening a gate within
         * [ADAPTIVE_ESCALATE_WINDOW_MS] of the last open raises its level by
         * one; the level decays by one per [ADAPTIVE_DECAY_INTERVAL_MS] of
         * elapsed time since. [ADAPTIVE_MAX_LEVEL] combined with the user's
         * strength slider (1..15 seconds/level) caps the worst case at
         * ADAPTIVE_MAX_LEVEL * 15 seconds on top of the configured base delay.
         */
        const val ADAPTIVE_ESCALATE_WINDOW_MS = 20 * 60_000L
        const val ADAPTIVE_DECAY_INTERVAL_MS = 30 * 60_000L
        const val ADAPTIVE_MAX_LEVEL = 6

        /** After "Go back" on a site gate, ignore the URL while Home settles.
         *  Must stay short: anything longer is free browsing (issue #105). */
        const val GO_BACK_SUPPRESS_MS = 2_000L

        /** Wait before each Back press in [leaveBlockedPage], and its cap. */
        const val BACK_SETTLE_MS = 600L
        const val MAX_BACK_PRESSES = 5

        /**
         * Delay after Home before killing the watched app's process, so the app
         * is actually backgrounded first — killBackgroundProcesses is a no-op on
         * a still-foreground process.
         */
        const val GO_HOME_SETTLE_MS = 350L

        /**
         * Delay between backgrounding the watched app (Home) and launching the
         * NFC scan screen, so Home settles and the scan activity comes up as the
         * unambiguous foreground — the state the platform will grant reader mode.
         */
        const val NFC_HANDOFF_HOME_SETTLE_MS = 250L

        /**
         * Apps confirmed (via on-device logcat tracing) to withhold themselves
         * from both typeWindowStateChanged and UsageStatsManager.queryEvents(),
         * requiring the getWindows()-based fallback in [checkEvasiveAppWindows].
         * Snapchat added 2026-08-17 after the usage-stats poll fallback (which
         * fixed it 2026-07-14) stopped seeing it — see defang-launcher-prd.md.
         */
        val EVASIVE_WINDOW_ONLY_PACKAGES = setOf(
            "com.snapchat.android",
        )

        val DEFAULT_WATCHED_PACKAGES = setOf(
            "com.instagram.android",
            "com.snapchat.android",
            "com.zhiliaoapp.musically",
            "com.ss.android.ugc.trill",
            "com.reddit.frontpage",
            "com.twitter.android",
            "com.X.android",
            "com.facebook.katana",
            "com.facebook.lite",
            "com.google.android.youtube",
            "com.tinder",
            "com.bumble.app",
            "co.hinge.app",
            "com.okcupid.okcupid",
            "com.grindr.android",
            "com.badoo.mobile",
            "com.match.android",
            "com.poc.happn",
            "com.meetic.jconnecte",
            // Adult content (sideloaded)
            "com.pornhub.pornhub",
            "com.xvideos.app",
            "com.xhamster.android",
            "com.xnxx.app",
            "com.onlyfans.app",
            "com.fancentro.android",
        )
    }
}
