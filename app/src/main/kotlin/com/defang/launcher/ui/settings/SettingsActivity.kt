package com.defang.launcher.ui.settings

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.defang.launcher.R
import com.defang.launcher.domain.model.HomeScreenMode
import com.defang.launcher.domain.model.QrScanMode
import com.defang.launcher.service.nfc.NfcUnlock
import com.defang.launcher.service.nfc.NfcUnlockActivity
import com.defang.launcher.service.qr.QrUnlock
import com.defang.launcher.service.qr.QrUnlockActivity
import com.defang.launcher.ui.theme.DefangAlertDialog
import com.defang.launcher.util.MathProblemGenerator
import kotlin.math.roundToInt
import com.defang.launcher.ui.onboarding.OnboardingActivity
import com.defang.launcher.ui.settings.apptier.AppTierScreen
import com.defang.launcher.ui.settings.awareness.AwarenessLibraryScreen
import com.defang.launcher.ui.theme.DefangTheme
import com.defang.launcher.util.AccessibilityServiceHelper
import com.defang.launcher.util.ContactNameCache
import com.defang.launcher.util.NotificationListenerHelper
import dagger.hilt.android.AndroidEntryPoint
import kotlin.math.roundToInt

private enum class SettingsPage { Menu, Timing, Apps, Sites, WorkProfile, AppDrawer, Library, Tasks, Usage }

@AndroidEntryPoint
class SettingsActivity : ComponentActivity() {

    private val globalVm: GlobalSettingsViewModel by viewModels()

    // Refreshed on resume and shortly after a grant/rebind attempt
    private var notifAccessStatus by mutableStateOf(NotificationListenerHelper.Status.RUNNING)

    private var hasContactsPermission by mutableStateOf(false)

    private val contactsPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            hasContactsPermission = granted
        }

    override fun onResume() {
        super.onResume()
        refreshNotifAccessStatus()
        hasContactsPermission = ContactNameCache.hasPermission(this)
    }

    private fun refreshNotifAccessStatus() {
        notifAccessStatus = NotificationListenerHelper.status(this)
    }

    /** Grant or rebind, then re-read the status once the binding had time to land. */
    private fun requestNotificationAccess() {
        NotificationListenerHelper.ensureEnabled(this)
        window.decorView.postDelayed({ refreshNotifAccessStatus() }, 1_500)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val focusPackage = intent.getStringExtra(EXTRA_OPEN_APP_SETUP)
        val initialPage = when {
            focusPackage != null -> SettingsPage.Apps
            intent.getBooleanExtra(EXTRA_OPEN_USAGE, false) -> SettingsPage.Usage
            else -> SettingsPage.Menu
        }
        setContent {
            DefangTheme {
                var page by remember { mutableStateOf(initialPage) }

                // Back from a sub-page returns to the menu, not out of settings
                BackHandler(enabled = page != SettingsPage.Menu) {
                    page = SettingsPage.Menu
                }

                when (page) {
                    SettingsPage.Menu -> {
                        val grayscaleOn by globalVm.grayscaleEnabled.collectAsStateWithLifecycle()
                        val sanitizeOn by globalVm.notificationSanitizeEnabled
                            .collectAsStateWithLifecycle()
                        val contactBypassOn by globalVm.notificationContactBypass
                            .collectAsStateWithLifecycle()
                        val grayscaleSetupNeeded = remember {
                            checkSelfPermission(
                                android.Manifest.permission.WRITE_SECURE_SETTINGS
                            ) != android.content.pm.PackageManager.PERMISSION_GRANTED
                        }
                        val homeMode by globalVm.homeScreenMode.collectAsStateWithLifecycle()
                        val batchWindow1 by globalVm.batchWindow1.collectAsStateWithLifecycle()
                        val batchWindow2 by globalVm.batchWindow2.collectAsStateWithLifecycle()
                        val homeUsageOn by globalVm.homeUsageEnabled.collectAsStateWithLifecycle()
                        val foldersOn by globalVm.foldersEnabled.collectAsStateWithLifecycle()
                        val swipeLeftLabel by globalVm.swipeLeftLabel.collectAsStateWithLifecycle()
                        val swipeRightLabel by globalVm.swipeRightLabel.collectAsStateWithLifecycle()
                        val nfcEnabled by globalVm.nfcUnlockEnabled.collectAsStateWithLifecycle()
                        val nfcTagUid by globalVm.nfcTagUid.collectAsStateWithLifecycle()
                        val hasNfc = remember { NfcUnlock.hasHardware(this) }
                        val qrEnabled by globalVm.qrUnlockEnabled.collectAsStateWithLifecycle()
                        val qrValue by globalVm.qrValue.collectAsStateWithLifecycle()
                        val qrScanMode by globalVm.qrScanMode.collectAsStateWithLifecycle()
                        val hasCamera = remember { QrUnlock.hasCamera(this) }
                        val mathEnabled by globalVm.mathUnlockEnabled.collectAsStateWithLifecycle()
                        val mathDifficulty by globalVm.mathDifficulty.collectAsStateWithLifecycle()
                        val adaptiveEnabled by globalVm.adaptiveGateEnabled.collectAsStateWithLifecycle()
                        val personalOn by globalVm.personalTidbitsEnabled.collectAsStateWithLifecycle()
                        val adaptiveStrength by globalVm.adaptiveGateStrength.collectAsStateWithLifecycle()
                        SettingsMenuScreen(
                            homeMode = homeMode,
                            onHomeModeChange = globalVm::setHomeScreenMode,
                            homeUsageOn = homeUsageOn,
                            onHomeUsageChange = globalVm::setHomeUsageEnabled,
                            foldersOn = foldersOn,
                            onFoldersChange = globalVm::setFoldersEnabled,
                            swipeLeftLabel = swipeLeftLabel,
                            swipeRightLabel = swipeRightLabel,
                            onSwipeLeftChange = globalVm::setSwipeLeftPackage,
                            onSwipeRightChange = globalVm::setSwipeRightPackage,
                            loadSwipeApps = globalVm::launchableApps,
                            hasNfc = hasNfc,
                            nfcEnabled = nfcEnabled,
                            onNfcEnabledChange = globalVm::setNfcUnlockEnabled,
                            nfcTagUid = nfcTagUid,
                            onRegisterNfcTag = {
                                startActivity(
                                    Intent(this, NfcUnlockActivity::class.java)
                                        .putExtra(NfcUnlock.EXTRA_MODE, NfcUnlock.MODE_REGISTER)
                                )
                            },
                            onForgetNfcTag = globalVm::forgetNfcTag,
                            hasCamera = hasCamera,
                            qrEnabled = qrEnabled,
                            onQrEnabledChange = globalVm::setQrUnlockEnabled,
                            qrRegistered = qrValue != null,
                            onRegisterQrCode = {
                                startActivity(
                                    Intent(this, QrUnlockActivity::class.java)
                                        .putExtra(QrUnlock.EXTRA_MODE, QrUnlock.MODE_REGISTER)
                                )
                            },
                            onForgetQrCode = globalVm::forgetQrCode,
                            qrScanMode = qrScanMode,
                            onQrScanModeChange = globalVm::setQrScanMode,
                            mathEnabled = mathEnabled,
                            onMathEnabledChange = globalVm::setMathUnlockEnabled,
                            mathDifficulty = mathDifficulty,
                            onMathDifficultyChange = globalVm::setMathDifficulty,
                            adaptiveEnabled = adaptiveEnabled,
                            personalOn = personalOn,
                            onPersonalChange = globalVm::setPersonalTidbitsEnabled,
                            onAdaptiveEnabledChange = globalVm::setAdaptiveGateEnabled,
                            adaptiveStrength = adaptiveStrength,
                            onAdaptiveStrengthChange = globalVm::setAdaptiveGateStrength,
                            onAdaptiveReset = globalVm::resetAdaptiveLevels,
                            grayscaleOn = grayscaleOn,
                            onGrayscaleChange = globalVm::setGrayscaleEnabled,
                            grayscaleSetupNeeded = grayscaleSetupNeeded,
                            sanitizeOn = sanitizeOn,
                            onSanitizeChange = { on ->
                                globalVm.setNotificationSanitizeEnabled(on)
                                // Turning it on is pointless without the listener
                                if (on) requestNotificationAccess()
                            },
                            contactBypassOn = contactBypassOn,
                            onContactBypassChange = { on ->
                                globalVm.setNotificationContactBypass(on)
                                if (on && !hasContactsPermission) {
                                    contactsPermissionLauncher.launch(
                                        android.Manifest.permission.READ_CONTACTS
                                    )
                                }
                            },
                            contactsPermissionMissing = !hasContactsPermission,
                            onGrantContacts = {
                                contactsPermissionLauncher.launch(
                                    android.Manifest.permission.READ_CONTACTS
                                )
                            },
                            notifAccessStatus = notifAccessStatus,
                            batchWindow1 = batchWindow1,
                            batchWindow2 = batchWindow2,
                            onBatchWindow1Change = globalVm::setBatchWindow1,
                            onBatchWindow2Change = globalVm::setBatchWindow2,
                            onTiming = { page = SettingsPage.Timing },
                            onApps = { page = SettingsPage.Apps },
                            onSites = { page = SettingsPage.Sites },
                            onWorkProfile = { page = SettingsPage.WorkProfile },
                            onAppDrawer = { page = SettingsPage.AppDrawer },
                            onLibrary = { page = SettingsPage.Library },
                            onTasks = { page = SettingsPage.Tasks },
                            onUsage = { page = SettingsPage.Usage },
                            onReplayOnboarding = {
                                startActivity(Intent(this, OnboardingActivity::class.java))
                            },
                            onAccessibility = {
                                when {
                                    AccessibilityServiceHelper.isEnabled(this) -> {
                                        // Already on — say so and land the user on the
                                        // system row where it can be turned off.
                                        android.widget.Toast.makeText(
                                            this,
                                            R.string.accessibility_already_on,
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()
                                        AccessibilityServiceHelper.openAccessibilitySettings(this)
                                    }

                                    AccessibilityServiceHelper.tryEnableSelf(this) ->
                                        android.widget.Toast.makeText(
                                            this,
                                            R.string.accessibility_now_on,
                                            android.widget.Toast.LENGTH_SHORT,
                                        ).show()

                                    else ->
                                        AccessibilityServiceHelper.openAccessibilitySettings(this)
                                }
                            },
                            onNotificationAccess = {
                                if (notifAccessStatus == NotificationListenerHelper.Status.RUNNING) {
                                    // Already working: show the system page so it can be revoked
                                    NotificationListenerHelper.openNotificationAccessSettings(this)
                                } else {
                                    requestNotificationAccess()
                                }
                            },
                        )
                    }

                    SettingsPage.Timing -> {
                        val gateDelay by globalVm.gateDelay.collectAsStateWithLifecycle()
                        val sessionLimit by globalVm.sessionLimit.collectAsStateWithLifecycle()
                        val cooldown by globalVm.cooldown.collectAsStateWithLifecycle()

                        TimingSettingsScreen(
                            gateDelay = gateDelay,
                            sessionLimit = sessionLimit,
                            cooldown = cooldown,
                            onGateDelayChange = globalVm::setGateDelay,
                            onSessionLimitChange = globalVm::setSessionLimit,
                            onCooldownChange = globalVm::setCooldown,
                            onBack = { page = SettingsPage.Menu },
                        )
                    }

                    SettingsPage.Apps -> {
                        // Opened from the drawer's long-press menu: back returns to
                        // the drawer, not the settings menu the user never saw.
                        val deepLinked = focusPackage != null
                        BackHandler(enabled = deepLinked) { finish() }
                        AppTierSettingsScreen(
                            focusPackage = focusPackage,
                            onBack = { if (deepLinked) finish() else page = SettingsPage.Menu },
                        )
                    }

                    SettingsPage.Sites ->
                        com.defang.launcher.ui.settings.sites.WatchedSitesScreen(
                            onBack = { page = SettingsPage.Menu },
                        )

                    SettingsPage.WorkProfile -> {
                        val workProfileOn by globalVm.workProfileAppsEnabled
                            .collectAsStateWithLifecycle()
                        val notDetected by globalVm.workProfileNotDetected
                            .collectAsStateWithLifecycle()
                        com.defang.launcher.ui.settings.workprofile.WorkProfileSettingsScreen(
                            enabled = workProfileOn,
                            notDetected = notDetected,
                            onEnabledChange = globalVm::setWorkProfileAppsEnabled,
                            onBack = { page = SettingsPage.Menu },
                        )
                    }

                    SettingsPage.AppDrawer -> {
                        val letterRailScale by globalVm.letterRailScale.collectAsStateWithLifecycle()
                        val letterRailXOffsetDp by globalVm.letterRailXOffsetDp
                            .collectAsStateWithLifecycle()
                        AppDrawerSettingsScreen(
                            letterRailScale = letterRailScale,
                            letterRailXOffsetDp = letterRailXOffsetDp,
                            onLetterRailScaleChange = globalVm::setLetterRailScale,
                            onLetterRailXOffsetDpChange = globalVm::setLetterRailXOffsetDp,
                            onBack = { page = SettingsPage.Menu },
                        )
                    }

                    SettingsPage.Library -> AwarenessLibraryScreen(
                        onBack = { page = SettingsPage.Menu },
                    )

                    SettingsPage.Tasks -> {
                        val tasks by globalVm.customTasks.collectAsStateWithLifecycle()
                        CustomTasksScreen(
                            tasks = tasks,
                            onAdd = globalVm::addCustomTask,
                            onRemove = globalVm::removeCustomTask,
                            onBack = { page = SettingsPage.Menu },
                        )
                    }

                    SettingsPage.Usage -> com.defang.launcher.ui.settings.usage.UsageReportScreen(
                        onBack = { page = SettingsPage.Menu },
                    )
                }
            }
        }
    }

    companion object {
        /** Intent extra: open directly on the usage report page (widget tap). */
        const val EXTRA_OPEN_USAGE = "open_usage"

        /** Intent extra (package name): open App setup scrolled to that app. */
        const val EXTRA_OPEN_APP_SETUP = "open_app_setup"
    }
}

// ── Menu ──────────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsMenuScreen(
    homeMode: HomeScreenMode,
    onHomeModeChange: (HomeScreenMode) -> Unit,
    homeUsageOn: Boolean,
    onHomeUsageChange: (Boolean) -> Unit,
    foldersOn: Boolean,
    onFoldersChange: (Boolean) -> Unit,
    swipeLeftLabel: String?,
    swipeRightLabel: String?,
    onSwipeLeftChange: (String?) -> Unit,
    onSwipeRightChange: (String?) -> Unit,
    loadSwipeApps: suspend () -> List<Pair<String, String>>,
    hasNfc: Boolean,
    nfcEnabled: Boolean,
    onNfcEnabledChange: (Boolean) -> Unit,
    nfcTagUid: String?,
    onRegisterNfcTag: () -> Unit,
    onForgetNfcTag: () -> Unit,
    hasCamera: Boolean,
    qrEnabled: Boolean,
    onQrEnabledChange: (Boolean) -> Unit,
    qrRegistered: Boolean,
    onRegisterQrCode: () -> Unit,
    onForgetQrCode: () -> Unit,
    qrScanMode: QrScanMode,
    onQrScanModeChange: (QrScanMode) -> Unit,
    mathEnabled: Boolean,
    onMathEnabledChange: (Boolean) -> Unit,
    mathDifficulty: Int,
    onMathDifficultyChange: (Int) -> Unit,
    adaptiveEnabled: Boolean,
    personalOn: Boolean,
    onPersonalChange: (Boolean) -> Unit,
    onAdaptiveEnabledChange: (Boolean) -> Unit,
    adaptiveStrength: Int,
    onAdaptiveStrengthChange: (Int) -> Unit,
    onAdaptiveReset: () -> Unit,
    grayscaleOn: Boolean,
    onGrayscaleChange: (Boolean) -> Unit,
    grayscaleSetupNeeded: Boolean,
    sanitizeOn: Boolean,
    onSanitizeChange: (Boolean) -> Unit,
    contactBypassOn: Boolean,
    onContactBypassChange: (Boolean) -> Unit,
    contactsPermissionMissing: Boolean,
    onGrantContacts: () -> Unit,
    notifAccessStatus: NotificationListenerHelper.Status,
    batchWindow1: Int,
    batchWindow2: Int,
    onBatchWindow1Change: (Int) -> Unit,
    onBatchWindow2Change: (Int) -> Unit,
    onTiming: () -> Unit,
    onApps: () -> Unit,
    onSites: () -> Unit,
    onWorkProfile: () -> Unit,
    onAppDrawer: () -> Unit,
    onLibrary: () -> Unit,
    onTasks: () -> Unit,
    onUsage: () -> Unit,
    onReplayOnboarding: () -> Unit,
    onAccessibility: () -> Unit,
    onNotificationAccess: () -> Unit,
) {
    // (title, body) of the currently open "Why?" explanation, or null
    var whyDialog by remember { mutableStateOf<Pair<String, String>?>(null) }
    var showHomeModeDialog by remember { mutableStateOf(false) }
    var showAdaptiveConfirm by remember { mutableStateOf(false) }
    // Which swipe slot's app picker is open: true = left, false = right
    var swipePickerLeft by remember { mutableStateOf<Boolean?>(null) }

    swipePickerLeft?.let { left ->
        SwipeAppPickerDialog(
            title = stringResource(
                if (left) R.string.settings_swipe_left else R.string.settings_swipe_right
            ),
            loadApps = loadSwipeApps,
            onPick = { pkg ->
                if (left) onSwipeLeftChange(pkg) else onSwipeRightChange(pkg)
                swipePickerLeft = null
            },
            onDismiss = { swipePickerLeft = null },
        )
    }

    if (showAdaptiveConfirm) {
        DefangAlertDialog(
            onDismissRequest = { showAdaptiveConfirm = false },
            title = { Text(stringResource(R.string.settings_adaptive_confirm_title)) },
            text = { Text(stringResource(R.string.settings_adaptive_confirm_body)) },
            confirmButton = {
                TextButton(onClick = {
                    onAdaptiveEnabledChange(true)
                    showAdaptiveConfirm = false
                }) { Text(stringResource(R.string.settings_adaptive_title)) }
            },
            dismissButton = {
                TextButton(onClick = { showAdaptiveConfirm = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            },
        )
    }

    if (showHomeModeDialog) {
        DefangAlertDialog(
            onDismissRequest = { showHomeModeDialog = false },
            title = { Text(stringResource(R.string.settings_home_mode)) },
            text = {
                Column {
                    HomeScreenMode.entries.forEach { mode ->
                        val (label, desc) = homeModeStrings(mode)
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onHomeModeChange(mode)
                                    showHomeModeDialog = false
                                }
                                .padding(vertical = 8.dp),
                        ) {
                            RadioButton(
                                selected = mode == homeMode,
                                onClick = {
                                    onHomeModeChange(mode)
                                    showHomeModeDialog = false
                                },
                            )
                            Column {
                                Text(label, style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    desc,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.6f),
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showHomeModeDialog = false }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
        )
    }

    whyDialog?.let { (title, body) ->
        DefangAlertDialog(
            onDismissRequest = { whyDialog = null },
            title = { Text(title) },
            text = { Text(body, modifier = Modifier.verticalScroll(rememberScrollState())) },
            confirmButton = {
                TextButton(onClick = { whyDialog = null }) {
                    Text(stringResource(R.string.action_ok))
                }
            },
        )
    }

    val lockdownInfo = stringResource(R.string.lockdown_title) to
        stringResource(R.string.lockdown_body)
    val translateInfo = stringResource(R.string.settings_translate) to
        stringResource(R.string.translate_body)
    val grayscaleWhy = stringResource(R.string.settings_grayscale_why_title) to
        stringResource(R.string.settings_grayscale_why_body)
    val sanitizeWhy = stringResource(R.string.settings_sanitize_why_title) to
        stringResource(R.string.settings_sanitize_why_body)
    val nfcWhy = stringResource(R.string.settings_nfc_why_title) to
        stringResource(R.string.settings_nfc_why_body)
    val qrWhy = stringResource(R.string.settings_qr_why_title) to
        stringResource(R.string.settings_qr_why_body)
    val mathWhy = stringResource(R.string.settings_math_why_title) to
        stringResource(R.string.settings_math_why_body)
    val adaptiveWhy = stringResource(R.string.settings_adaptive_why_title) to
        stringResource(R.string.settings_adaptive_why_body)
    val packageName = androidx.compose.ui.platform.LocalContext.current.packageName
    val grayscaleSetup = stringResource(R.string.settings_grayscale_setup_title) to
        stringResource(R.string.settings_grayscale_setup_body, packageName)

    Scaffold(
        topBar = {
            TopAppBar(title = { Text(stringResource(R.string.settings_title)) })
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_timing_title)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_timing_desc))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTiming() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.tier_config_title)) },
                supportingContent = { Text(stringResource(R.string.tier_config_subtitle)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onApps() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sites_title)) },
                supportingContent = { Text(stringResource(R.string.settings_sites_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onSites() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_workprofile_title)) },
                supportingContent = { Text(stringResource(R.string.settings_workprofile_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onWorkProfile() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_appdrawer_title)) },
                supportingContent = { Text(stringResource(R.string.settings_appdrawer_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAppDrawer() },
            )
            HorizontalDivider()

            // NFC tag unlock — only shown on devices that have NFC hardware.
            if (hasNfc) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_nfc_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_nfc_desc)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WhyButton { whyDialog = nfcWhy }
                            Switch(
                                checked = nfcEnabled,
                                // Can't require a tag that hasn't been registered.
                                enabled = nfcTagUid != null,
                                onCheckedChange = onNfcEnabledChange,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                ListItem(
                    headlineContent = {
                        Text(
                            if (nfcTagUid != null)
                                stringResource(R.string.settings_nfc_change)
                            else
                                stringResource(R.string.settings_nfc_register)
                        )
                    },
                    supportingContent = {
                        Text(
                            if (nfcTagUid != null)
                                stringResource(
                                    R.string.settings_nfc_registered,
                                    nfcTagUid.takeLast(4),
                                )
                            else
                                stringResource(R.string.settings_nfc_none)
                        )
                    },
                    trailingContent = if (nfcTagUid != null) {
                        {
                            IconButton(onClick = onForgetNfcTag) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.settings_nfc_forget),
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onRegisterNfcTag() },
                )
                HorizontalDivider()
            }

            // QR / barcode unlock — only shown on devices that have a camera.
            if (hasCamera) {
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_qr_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_qr_desc)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WhyButton { whyDialog = qrWhy }
                            Switch(
                                checked = qrEnabled,
                                // Can't require a code that hasn't been registered.
                                enabled = qrRegistered,
                                onCheckedChange = onQrEnabledChange,
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                ListItem(
                    headlineContent = {
                        Text(
                            if (qrRegistered)
                                stringResource(R.string.settings_qr_change)
                            else
                                stringResource(R.string.settings_qr_register)
                        )
                    },
                    supportingContent = {
                        Text(
                            if (qrRegistered)
                                stringResource(R.string.settings_qr_registered)
                            else
                                stringResource(R.string.settings_qr_none)
                        )
                    },
                    trailingContent = if (qrRegistered) {
                        {
                            IconButton(onClick = onForgetQrCode) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.settings_qr_forget),
                                    tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                )
                            }
                        }
                    } else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onRegisterQrCode() },
                )
                // Scan mode: off = scan after the countdown (default, keeps the
                // wait as friction); on = scan immediately, bypassing the wait.
                // Hidden while math unlock is also on — immediate scan bypasses
                // the overlay entirely, so it can't also host a math problem.
                if (qrRegistered && !mathEnabled) {
                    ListItem(
                        headlineContent = {
                            Text(stringResource(R.string.settings_qr_skip_wait_title))
                        },
                        supportingContent = {
                            Text(stringResource(R.string.settings_qr_skip_wait_desc))
                        },
                        trailingContent = {
                            Switch(
                                checked = qrScanMode == QrScanMode.IMMEDIATE,
                                onCheckedChange = { on ->
                                    onQrScanModeChange(
                                        if (on) QrScanMode.IMMEDIATE
                                        else QrScanMode.AFTER_COUNTDOWN
                                    )
                                },
                            )
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (qrRegistered && mathEnabled) {
                    Text(
                        text = stringResource(R.string.settings_qr_math_combo_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
                HorizontalDivider()
            }

            // Math-problem unlock — available on every device (no hardware).
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_math_title)) },
                supportingContent = { Text(stringResource(R.string.settings_math_desc)) },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WhyButton { whyDialog = mathWhy }
                        Switch(checked = mathEnabled, onCheckedChange = onMathEnabledChange)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (mathEnabled) {
                ListItem(
                    headlineContent = {
                        Text(
                            stringResource(
                                R.string.settings_math_difficulty,
                                mathDifficultyLabel(mathDifficulty),
                            )
                        )
                    },
                    supportingContent = {
                        Slider(
                            value = mathDifficulty.toFloat(),
                            onValueChange = { onMathDifficultyChange(it.roundToInt()) },
                            valueRange = MathProblemGenerator.MIN_LEVEL.toFloat()..
                                MathProblemGenerator.MAX_LEVEL.toFloat(),
                            steps = MathProblemGenerator.MAX_LEVEL -
                                MathProblemGenerator.MIN_LEVEL - 1,
                        )
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (nfcEnabled || qrEnabled) {
                    Text(
                        text = stringResource(R.string.settings_math_combo_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_personal_title)) },
                supportingContent = { Text(stringResource(R.string.settings_personal_desc)) },
                trailingContent = {
                    Switch(checked = personalOn, onCheckedChange = onPersonalChange)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider()

            // Adaptive gate threshold (issue #16) — opt-in, off by default.
            // Turning it on requires an explicit acknowledgement dialog (below)
            // since it compounds with whatever delay/unlock method is already
            // configured and can become real friction on its own.
            run {
                val adaptiveContext = androidx.compose.ui.platform.LocalContext.current
                val resetDoneMessage = stringResource(R.string.settings_adaptive_reset_done)
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_adaptive_title)) },
                    supportingContent = { Text(stringResource(R.string.settings_adaptive_desc)) },
                    trailingContent = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            WhyButton { whyDialog = adaptiveWhy }
                            Switch(
                                checked = adaptiveEnabled,
                                onCheckedChange = { on ->
                                    if (on) showAdaptiveConfirm = true else onAdaptiveEnabledChange(false)
                                },
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                )
                if (adaptiveEnabled) {
                    SettingSlider(
                        label = stringResource(R.string.settings_adaptive_strength),
                        value = adaptiveStrength,
                        valueLabel = stringResource(R.string.unit_seconds, adaptiveStrength),
                        valueRange = 1f..15f,
                        steps = 12,
                        onValueChange = { onAdaptiveStrengthChange(it.roundToInt().coerceIn(1, 15)) },
                    )
                    ListItem(
                        headlineContent = {
                            Text(
                                text = stringResource(R.string.settings_adaptive_reset),
                                color = MaterialTheme.colorScheme.primary,
                            )
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onAdaptiveReset()
                                android.widget.Toast.makeText(
                                    adaptiveContext, resetDoneMessage, android.widget.Toast.LENGTH_SHORT,
                                ).show()
                            },
                    )
                }
            }
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_home_mode)) },
                supportingContent = { Text(homeModeStrings(homeMode).first) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { showHomeModeDialog = true },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_home_usage)) },
                supportingContent = { Text(stringResource(R.string.settings_home_usage_desc)) },
                trailingContent = {
                    Switch(checked = homeUsageOn, onCheckedChange = onHomeUsageChange)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_folders)) },
                supportingContent = { Text(stringResource(R.string.settings_folders_desc)) },
                trailingContent = {
                    Switch(checked = foldersOn, onCheckedChange = onFoldersChange)
                },
                modifier = Modifier.fillMaxWidth(),
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_swipe_left)) },
                supportingContent = {
                    Text(swipeLeftLabel ?: stringResource(R.string.settings_swipe_off))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { swipePickerLeft = true },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_swipe_right)) },
                supportingContent = {
                    Text(swipeRightLabel ?: stringResource(R.string.settings_swipe_off))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { swipePickerLeft = false },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_tasks_title)) },
                supportingContent = { Text(stringResource(R.string.settings_tasks_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onTasks() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.usage_report_title)) },
                supportingContent = { Text(stringResource(R.string.usage_report_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onUsage() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_awareness_library)) },
                supportingContent = {
                    Text(stringResource(R.string.settings_awareness_library_desc))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onLibrary() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_onboarding_replay)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onReplayOnboarding() },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_lockdown)) },
                supportingContent = { Text(stringResource(R.string.settings_lockdown_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { whyDialog = lockdownInfo },
            )
            HorizontalDivider()
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_translate)) },
                supportingContent = { Text(stringResource(R.string.settings_translate_desc)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { whyDialog = translateInfo },
            )
            HorizontalDivider()

            // PERMISSIONS
            Text(
                text = stringResource(R.string.settings_permissions_section),
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_grayscale)) },
                supportingContent = {
                    Text(
                        if (grayscaleSetupNeeded)
                            stringResource(R.string.settings_grayscale_setup)
                        else
                            stringResource(R.string.settings_grayscale_desc)
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WhyButton { whyDialog = grayscaleWhy }
                        if (!grayscaleSetupNeeded) {
                            Switch(checked = grayscaleOn, onCheckedChange = onGrayscaleChange)
                        }
                    }
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .then(
                        if (grayscaleSetupNeeded)
                            Modifier.clickable { whyDialog = grayscaleSetup }
                        else Modifier
                    ),
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_sanitize)) },
                supportingContent = {
                    Text(
                        if (sanitizeOn &&
                            notifAccessStatus != NotificationListenerHelper.Status.RUNNING
                        )
                            stringResource(R.string.settings_sanitize_inactive)
                        else
                            stringResource(R.string.settings_sanitize_desc),
                        color = if (sanitizeOn &&
                            notifAccessStatus != NotificationListenerHelper.Status.RUNNING
                        )
                            MaterialTheme.colorScheme.error
                        else
                            androidx.compose.ui.graphics.Color.Unspecified,
                    )
                },
                trailingContent = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        WhyButton { whyDialog = sanitizeWhy }
                        Switch(checked = sanitizeOn, onCheckedChange = onSanitizeChange)
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (sanitizeOn) {
                BatchWindowRow(
                    label = stringResource(R.string.settings_batch_window_1),
                    minutesOfDay = batchWindow1,
                    onChange = onBatchWindow1Change,
                )
                BatchWindowRow(
                    label = stringResource(R.string.settings_batch_window_2),
                    minutesOfDay = batchWindow2,
                    onChange = onBatchWindow2Change,
                )
                ListItem(
                    headlineContent = { Text(stringResource(R.string.settings_contact_bypass)) },
                    supportingContent = {
                        Text(
                            stringResource(
                                if (contactBypassOn && contactsPermissionMissing)
                                    R.string.settings_contact_bypass_no_permission
                                else
                                    R.string.settings_contact_bypass_desc
                            )
                        )
                    },
                    trailingContent = {
                        Switch(checked = contactBypassOn, onCheckedChange = onContactBypassChange)
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(
                            if (contactBypassOn && contactsPermissionMissing)
                                Modifier.clickable { onGrantContacts() }
                            else Modifier
                        ),
                )
            }
            ListItem(
                headlineContent = { Text(stringResource(R.string.settings_notification_access)) },
                supportingContent = {
                    Text(
                        stringResource(
                            when (notifAccessStatus) {
                                NotificationListenerHelper.Status.RUNNING ->
                                    R.string.settings_notification_access_running
                                NotificationListenerHelper.Status.NOT_RUNNING ->
                                    R.string.settings_notification_access_not_running
                                NotificationListenerHelper.Status.NOT_GRANTED ->
                                    R.string.settings_notification_access_desc
                            }
                        )
                    )
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onNotificationAccess() },
            )
            ListItem(
                headlineContent = { Text(stringResource(R.string.perm_accessibility_title)) },
                supportingContent = { Text(stringResource(R.string.perm_accessibility_body)) },
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { onAccessibility() },
            )
        }
    }
}

// ── Timing sliders ────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimingSettingsScreen(
    gateDelay: Int,
    sessionLimit: Int,
    cooldown: Int,
    onGateDelayChange: (Int) -> Unit,
    onSessionLimitChange: (Int) -> Unit,
    onCooldownChange: (Int) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_timing_title)) },
                navigationIcon = { BackIcon(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(R.string.settings_timing_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            )

            SettingSlider(
                label = stringResource(R.string.settings_gate_delay),
                value = gateDelay,
                valueLabel = stringResource(R.string.unit_seconds, gateDelay),
                valueRange = 3f..30f,
                steps = 26,  // (30-3)/1 - 1 = 26 steps for step=1
                onValueChange = { onGateDelayChange(it.roundToInt().coerceIn(3, 30)) },
            )

            SettingSlider(
                label = stringResource(R.string.settings_session_limit),
                value = sessionLimit,
                valueLabel = stringResource(R.string.unit_minutes, sessionLimit),
                valueRange = 1f..60f,
                steps = 58,  // (60-1)/1 - 1 = 58 steps for step=1
                onValueChange = { onSessionLimitChange(it.roundToInt().coerceIn(1, 60)) },
            )

            SettingSlider(
                label = stringResource(R.string.settings_cooldown),
                value = cooldown,
                valueLabel = stringResource(R.string.unit_minutes, cooldown),
                valueRange = 10f..120f,
                steps = 10,  // (120-10)/10 - 1 = 10 steps for step=10
                onValueChange = { onCooldownChange(it.roundToInt() / 10 * 10) },
            )
        }
    }
}

// ── App drawer letter index (issue #18) ────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppDrawerSettingsScreen(
    letterRailScale: Float,
    letterRailXOffsetDp: Int,
    onLetterRailScaleChange: (Float) -> Unit,
    onLetterRailXOffsetDpChange: (Int) -> Unit,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_appdrawer_title)) },
                navigationIcon = { BackIcon(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            Text(
                text = stringResource(R.string.settings_appdrawer_scope),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            )

            val scalePercent = (letterRailScale * 100).roundToInt()
            SettingSlider(
                label = stringResource(R.string.settings_letter_size),
                value = scalePercent,
                valueLabel = stringResource(R.string.unit_percent, scalePercent),
                valueRange = 70f..160f,
                steps = 17,  // (160-70)/5 - 1 = 17 steps for step=5
                onValueChange = {
                    onLetterRailScaleChange((it.roundToInt() / 5 * 5) / 100f)
                },
            )

            SettingSlider(
                label = stringResource(R.string.settings_letter_offset),
                value = letterRailXOffsetDp,
                valueLabel = stringResource(R.string.unit_dp, letterRailXOffsetDp),
                valueRange = 0f..32f,
                steps = 15,  // (32-0)/2 - 1 = 15 steps for step=2
                onValueChange = { onLetterRailXOffsetDpChange(it.roundToInt() / 2 * 2) },
            )
        }
    }
}

// ── App tiers ─────────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppTierSettingsScreen(focusPackage: String? = null, onBack: () -> Unit) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.tier_config_title)) },
                navigationIcon = { BackIcon(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            AppTierScreen(focusPackage = focusPackage)
        }
    }
}

// ── Custom tasks ──────────────────────────────────────────────────────────────

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun CustomTasksScreen(
    tasks: List<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit,
    onBack: () -> Unit,
) {
    var input by remember { mutableStateOf("") }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.settings_tasks_title)) },
                navigationIcon = { BackIcon(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Text(
                text = stringResource(R.string.settings_tasks_desc),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.6f),
                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 12.dp),
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    placeholder = { Text(stringResource(R.string.tasks_hint)) },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Spacer(modifier = Modifier.width(8.dp))
                TextButton(
                    onClick = {
                        onAdd(input)
                        input = ""
                    },
                    enabled = input.isNotBlank(),
                ) {
                    Text(stringResource(R.string.tasks_add))
                }
            }

            if (tasks.isEmpty()) {
                Text(
                    text = stringResource(R.string.tasks_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    modifier = Modifier.padding(16.dp),
                )
            } else {
                LazyColumn(modifier = Modifier.fillMaxSize()) {
                    items(tasks) { task ->
                        ListItem(
                            headlineContent = { Text(task) },
                            trailingContent = {
                                IconButton(onClick = { onRemove(task) }) {
                                    Icon(
                                        imageVector = Icons.Outlined.Delete,
                                        contentDescription = stringResource(R.string.tasks_delete),
                                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                                    )
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                        )
                        HorizontalDivider()
                    }
                }
            }
        }
    }
}

// ── Shared pieces ─────────────────────────────────────────────────────────────

/** (label, description) for a home screen mode option. */
@Composable
private fun homeModeStrings(mode: HomeScreenMode): Pair<String, String> = when (mode) {
    HomeScreenMode.EMPTY ->
        stringResource(R.string.home_mode_empty) to
            stringResource(R.string.home_mode_empty_desc)
    HomeScreenMode.TIDBIT ->
        stringResource(R.string.home_mode_tidbit) to
            stringResource(R.string.home_mode_tidbit_desc)
    HomeScreenMode.CLOCK_AND_TIDBIT ->
        stringResource(R.string.home_mode_clock) to
            stringResource(R.string.home_mode_clock_desc)
    HomeScreenMode.SEARCH_ONLY ->
        stringResource(R.string.home_mode_search_only) to
            stringResource(R.string.home_mode_search_only_desc)
    HomeScreenMode.SEARCH_ONLY_WITH_LIST ->
        stringResource(R.string.home_mode_search_list) to
            stringResource(R.string.home_mode_search_list_desc)
}

/** Human-readable name for a 1..5 math difficulty level. */
@Composable
private fun mathDifficultyLabel(level: Int): String = stringResource(
    when (level.coerceIn(MathProblemGenerator.MIN_LEVEL, MathProblemGenerator.MAX_LEVEL)) {
        1 -> R.string.settings_math_level_1
        2 -> R.string.settings_math_level_2
        3 -> R.string.settings_math_level_3
        4 -> R.string.settings_math_level_4
        5 -> R.string.settings_math_level_5
        6 -> R.string.settings_math_level_6
        else -> R.string.settings_math_level_7
    }
)

/**
 * One notification delivery window. Tap to pick a time; the clear icon
 * turns the window off (-1). Without any window set, suppressed
 * notifications are summarized immediately instead of batched.
 */
@Composable
private fun BatchWindowRow(
    label: String,
    minutesOfDay: Int,
    onChange: (Int) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val isSet = minutesOfDay >= 0
    val timeLabel = if (isSet) {
        "%02d:%02d".format(minutesOfDay / 60, minutesOfDay % 60)
    } else {
        stringResource(R.string.batch_window_off)
    }

    ListItem(
        headlineContent = { Text(label) },
        supportingContent = { Text(timeLabel) },
        trailingContent = {
            if (isSet) {
                IconButton(onClick = { onChange(-1) }) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.batch_window_clear),
                        tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
                    )
                }
            }
        },
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                val initial = if (isSet) minutesOfDay else 12 * 60
                android.app.TimePickerDialog(
                    context,
                    { _, hour, minute -> onChange(hour * 60 + minute) },
                    initial / 60,
                    initial % 60,
                    true,
                ).show()
            },
    )
}

/** Picks the app a home swipe opens; "Off" (null) clears the slot. */
@Composable
private fun SwipeAppPickerDialog(
    title: String,
    loadApps: suspend () -> List<Pair<String, String>>,
    onPick: (String?) -> Unit,
    onDismiss: () -> Unit,
) {
    val apps by produceState(initialValue = emptyList<Pair<String, String>>()) {
        value = loadApps()
    }
    DefangAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                item {
                    Text(
                        stringResource(R.string.settings_swipe_off),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(null) }
                            .padding(vertical = 12.dp),
                    )
                }
                items(apps, key = { it.first }) { (pkg, label) ->
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onPick(pkg) }
                            .padding(vertical = 12.dp),
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        },
    )
}

@Composable
private fun WhyButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Icon(
            imageVector = Icons.Outlined.Info,
            contentDescription = stringResource(R.string.settings_why),
            tint = MaterialTheme.colorScheme.onBackground.copy(alpha = 0.5f),
        )
    }
}

@Composable
private fun BackIcon(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(
            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = stringResource(R.string.action_back),
        )
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Int,
    valueLabel: String,
    valueRange: ClosedFloatingPointRange<Float>,
    steps: Int,
    onValueChange: (Float) -> Unit,
) {
    Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = valueLabel,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Slider(
            value = value.toFloat(),
            onValueChange = onValueChange,
            valueRange = valueRange,
            steps = steps,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}
