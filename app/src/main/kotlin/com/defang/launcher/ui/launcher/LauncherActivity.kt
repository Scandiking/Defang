package com.defang.launcher.ui.launcher

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.defang.launcher.R
import com.defang.launcher.data.local.datastore.PreferencesDataStore
import com.defang.launcher.domain.model.HomeScreenMode
import com.defang.launcher.ui.onboarding.OnboardingActivity
import com.defang.launcher.ui.settings.SettingsActivity
import com.defang.launcher.ui.theme.DefangAlertDialog
import com.defang.launcher.ui.theme.DefangTheme
import com.defang.launcher.util.AccessibilityServiceHelper
import com.defang.launcher.util.GatePermissionPolicy
import com.defang.launcher.util.NotificationListenerHelper
import com.defang.launcher.util.UsageStatsHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

@AndroidEntryPoint
class LauncherActivity : ComponentActivity() {

    private val viewModel: LauncherViewModel by viewModels()

    @Inject lateinit var prefs: PreferencesDataStore
    @Inject lateinit var gatePermissionPolicy: GatePermissionPolicy

    private var overlayPrompted = false

    // true = app drawer is visible, false = home screen is visible
    private var showDrawer by mutableStateOf(false)

    // Keeps the drawer live: package add/remove fires an instant re-scan even
    // while the drawer is open. Manifest-declared receivers don't get these
    // implicit broadcasts on Oreo+, so we register at runtime.
    private val packageChangeReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            viewModel.refresh()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        setContent {
            DefangTheme {
                val state by viewModel.uiState.collectAsState()

                // LaunchedEffect, not a bare call: startActivity during
                // composition re-fires on every recomposition and can stack
                // several OnboardingActivity instances.
                androidx.compose.runtime.LaunchedEffect(state.needsOnboarding) {
                    if (state.needsOnboarding) {
                        startActivity(Intent(this@LauncherActivity, OnboardingActivity::class.java))
                        viewModel.onOnboardingLaunched()
                    }
                }

                state.renamePrompt?.let { candidate ->
                    var renameText by remember(candidate.packageName) { mutableStateOf("") }
                    val installSource by androidx.compose.runtime.produceState(
                        initialValue = "",
                        candidate.packageName,
                    ) {
                        value = viewModel.installSourceLabel(candidate.packageName)
                    }
                    DefangAlertDialog(
                        onDismissRequest = { viewModel.dismissRenamePrompt(candidate.packageName) },
                        title = {
                            androidx.compose.material3.Text(
                                stringResource(R.string.duplicate_name_title)
                            )
                        },
                        text = {
                            androidx.compose.foundation.layout.Column {
                                androidx.compose.material3.Text(
                                    stringResource(R.string.duplicate_name_body, candidate.label)
                                )
                                androidx.compose.foundation.layout.Spacer(
                                    modifier = androidx.compose.ui.Modifier.height(8.dp)
                                )
                                if (installSource.isNotEmpty()) {
                                    androidx.compose.material3.Text(
                                        text = stringResource(
                                            R.string.rename_dialog_source,
                                            installSource,
                                            candidate.packageName,
                                        ),
                                        style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                                        color = androidx.compose.material3.MaterialTheme.colorScheme.onBackground
                                            .copy(alpha = 0.6f),
                                    )
                                }
                                androidx.compose.foundation.layout.Spacer(
                                    modifier = androidx.compose.ui.Modifier.height(12.dp)
                                )
                                androidx.compose.material3.OutlinedTextField(
                                    value = renameText,
                                    onValueChange = { renameText = it },
                                    placeholder = {
                                        androidx.compose.material3.Text(candidate.rawLabel)
                                    },
                                    singleLine = true,
                                )
                            }
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.renameApp(candidate.packageName, renameText) },
                            ) {
                                androidx.compose.material3.Text(
                                    stringResource(R.string.duplicate_name_rename)
                                )
                            }
                        },
                        dismissButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.dismissRenamePrompt(candidate.packageName) },
                            ) {
                                androidx.compose.material3.Text(
                                    stringResource(R.string.duplicate_name_not_now)
                                )
                            }
                        },
                    )
                }

                if (state.showLockdownWarning) {
                    DefangAlertDialog(
                        onDismissRequest = { viewModel.dismissLockdownWarning() },
                        title = {
                            androidx.compose.material3.Text(
                                stringResource(R.string.lockdown_title)
                            )
                        },
                        text = {
                            // Long text: scroll so it never clips on small screens
                            androidx.compose.material3.Text(
                                stringResource(R.string.lockdown_body),
                                modifier = androidx.compose.ui.Modifier
                                    .verticalScroll(rememberScrollState()),
                            )
                        },
                        confirmButton = {
                            androidx.compose.material3.TextButton(
                                onClick = { viewModel.dismissLockdownWarning() },
                            ) {
                                androidx.compose.material3.Text(
                                    stringResource(R.string.lockdown_dismiss)
                                )
                            }
                        },
                    )
                }

                val homeMode by viewModel.homeMode.collectAsState()

                if (showDrawer) {
                    val hiddenPackages by viewModel.hiddenPackages.collectAsState()
                    val letterRailScale by viewModel.letterRailScale.collectAsState()
                    val letterRailXOffsetDp by viewModel.letterRailXOffsetDp.collectAsState()
                    val foldersEnabled by viewModel.foldersEnabled.collectAsState()
                    val folders by viewModel.folders.collectAsState()
                    LauncherScreen(
                        apps = viewModel.filteredApps(hiddenPackages),
                        query = state.query,
                        ownPackageName = packageName,
                        onQueryChange = { viewModel.onQueryChange(it) },
                        onAppTap = { app -> launchApp(app) },
                        onAppInfo = { app -> openAppInfo(app) },
                        onUninstall = { app -> uninstallApp(app) },
                        onRename = { pkg, newLabel -> viewModel.renameApp(pkg, newLabel) },
                        getInstallSource = { pkg -> viewModel.installSourceLabel(pkg) },
                        onClose = { showDrawer = false },
                        onAppSetup = { app ->
                            startActivity(
                                Intent(this, SettingsActivity::class.java)
                                    .putExtra(SettingsActivity.EXTRA_OPEN_APP_SETUP, app.packageName)
                            )
                        },
                        searchOnOpen = homeMode.isSearchOnly,
                        hideListUntilTyping = homeMode == HomeScreenMode.SEARCH_ONLY,
                        letterRailScale = letterRailScale,
                        letterRailXOffsetDp = letterRailXOffsetDp,
                        foldersEnabled = foldersEnabled,
                        folders = folders,
                        onMoveToFolder = viewModel::moveToFolder,
                        onMoveToNewFolder = viewModel::moveToNewFolder,
                        onRenameFolder = viewModel::renameFolder,
                        onSetFolderIndicator = viewModel::setFolderIndicator,
                        onDeleteFolder = viewModel::deleteFolder,
                    )
                } else {
                    val homeUsage by viewModel.homeUsage.collectAsState()
                    val swipeLeftPkg by viewModel.swipeLeftPackage.collectAsState()
                    val swipeRightPkg by viewModel.swipeRightPackage.collectAsState()
                    HomeScreen(
                        tidbit = state.homeTidbit,
                        mode = homeMode,
                        usage = homeUsage,
                        onUsageTap = {
                            startActivity(
                                Intent(this, SettingsActivity::class.java)
                                    .putExtra(SettingsActivity.EXTRA_OPEN_USAGE, true)
                            )
                        },
                        onAppsTap = {
                            // Re-scan on open so freshly installed/removed apps show
                            // up without waiting for a process restart.
                            viewModel.refresh()
                            showDrawer = true
                        },
                        onSwipeLeft = { swipeLeftPkg?.let(::launchPackage) },
                        onSwipeRight = { swipeRightPkg?.let(::launchPackage) },
                    )
                }
            }
        }

        val packageFilter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(
            this,
            packageChangeReceiver,
            packageFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )

        // Needed to post the sanitized notification summaries on API 33+
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 0)
        }
    }

    /** Home button press while already in the launcher — return to home screen. */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        if (intent.action == Intent.ACTION_MAIN) {
            showDrawer = false
            viewModel.onQueryChange("") // clear any active search
        }
    }

    override fun onResume() {
        super.onResume()
        lifecycleScope.launch {
            // Nothing watched → plain launcher, so don't ask for permissions
            // that only the gate uses (#89)
            if (!gatePermissionPolicy.needsGatePermissions()) return@launch
            // Once per activity instance, as before: the overlay screen has no
            // "already granted" shortcut, so re-opening it every resume nags
            if (!overlayPrompted && !Settings.canDrawOverlays(this@LauncherActivity)) {
                overlayPrompted = true
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName"),
                    )
                )
            }
            // Self-enables silently if WRITE_SECURE_SETTINGS was granted via adb;
            // otherwise opens accessibility settings with our row highlighted.
            AccessibilityServiceHelper.ensureEnabled(this@LauncherActivity)
            // Powers the usage-stats foreground poll fallback (apps that evade the
            // accessibility event entirely). No silent-enable path exists for this
            // permission — sends to settings once, then leaves it alone.
            UsageStatsHelper.ensureEnabled(this@LauncherActivity)
        }
        // Neutral notifications need the listener bound; rebind or self-enable
        // without opening any screen (Settings shows the status).
        lifecycleScope.launch {
            if (prefs.notificationSanitizeEnabled.first()) {
                NotificationListenerHelper.ensureRunningSilently(this@LauncherActivity)
            }
        }
        viewModel.refreshHomeTidbit()
        viewModel.refreshHomeUsage()
    }

    override fun onDestroy() {
        super.onDestroy()
        unregisterReceiver(packageChangeReceiver)
    }

    /**
     * Swipe shortcut target. Silently a no-op if the app was uninstalled;
     * watched apps still go through the gate like any other launch.
     *
     * No animation (#72): Android always slides a launched app in from the
     * right and ignores a launcher's custom animations, which looked backwards
     * on a right swipe. Cutting straight to the app avoids that.
     */
    private fun launchPackage(pkg: String, animate: Boolean = false) {
        // PackageManager.getLaunchIntentForPackage returns null for apps whose
        // launcher activity isn't exported (Dolby, Game Space — #99), so go
        // through LauncherApps first and keep the PM intent as a fallback.
        val launcherApps = getSystemService(LauncherApps::class.java)
        val component = try {
            launcherApps?.getActivityList(pkg, Process.myUserHandle())
                ?.firstOrNull()?.componentName
        } catch (e: SecurityException) {
            null
        }
        if (component != null) {
            val options = if (animate) null else
                android.app.ActivityOptions.makeCustomAnimation(this, 0, 0).toBundle()
            try {
                launcherApps!!.startMainActivity(component, Process.myUserHandle(), null, options)
                return
            } catch (e: SecurityException) {
                // fall through to the PackageManager intent
            }
        }
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return
        intent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK or if (animate) 0 else Intent.FLAG_ACTIVITY_NO_ANIMATION
        )
        startActivity(intent)
    }

    private fun launchApp(app: AppInfo) {
        // Our own drawer entry opens settings — the launcher itself is already open.
        // Scoped to our own profile: a work-profile app can share our package name
        // (e.g. if Defang itself were installed there) without being us.
        if (app.packageName == this.packageName && app.userHandle == Process.myUserHandle()) {
            startActivity(Intent(this, SettingsActivity::class.java))
            return
        }
        // Work profile (or any other secondary user profile) app: same-package
        // lookups via PackageManager only ever resolve the calling profile, so
        // launching here needs LauncherApps with the target profile's handle.
        if (app.userHandle != Process.myUserHandle()) {
            val launcherApps = getSystemService(LauncherApps::class.java) ?: return
            try {
                val component = launcherApps.getActivityList(app.packageName, app.userHandle)
                    .firstOrNull()?.componentName ?: return
                launcherApps.startMainActivity(component, app.userHandle, null, null)
            } catch (e: SecurityException) {
                // Profile paused/removed between drawer refresh and this tap.
            }
            return
        }
        launchPackage(app.packageName, animate = true)
    }

    /**
     * Long-press → App info: the system's per-app details screen.
     * For a work app, the generic Settings intent + EXTRA_USER silently falls
     * back to showing the *personal* copy on some Android builds (verified by
     * comparing on-disk data sizes — the "EXTRA_USER" contract isn't honored
     * by every Settings implementation). LauncherApps.startAppDetailsActivity
     * is the API actually built for this — cross-profile app details from a
     * launcher, no extra permission needed beyond holding the launcher role —
     * and it reliably lands on the right profile, confirmed on-device via the
     * work-profile briefcase badge and matching storage figures.
     */
    private fun openAppInfo(app: AppInfo) {
        if (app.userHandle != Process.myUserHandle()) {
            val launcherApps = getSystemService(LauncherApps::class.java) ?: return
            try {
                val component = launcherApps.getActivityList(app.packageName, app.userHandle)
                    .firstOrNull()?.componentName ?: return
                launcherApps.startAppDetailsActivity(component, app.userHandle, null, null)
            } catch (e: SecurityException) {
                // Profile paused/removed between drawer refresh and this tap.
            }
            return
        }
        startActivity(
            Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:${app.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }

    /** Long-press → Uninstall: fires the standard uninstaller (scoped via
     *  EXTRA_USER for a work app), which shows its own confirmation dialog.
     *  The package-change receiver refreshes the drawer once it completes. */
    private fun uninstallApp(app: AppInfo) {
        startActivity(
            Intent(Intent.ACTION_DELETE, Uri.parse("package:${app.packageName}"))
                .putExtra(Intent.EXTRA_USER, app.userHandle)
                // Without this the uninstaller never launches from our singleTask
                // home activity — the menu just closes and nothing happens.
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
