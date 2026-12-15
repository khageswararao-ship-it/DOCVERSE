package com.docverse.app.ui.screens

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.BuildConfig
import com.docverse.app.R
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.security.AppLockManager
import com.docverse.app.core.security.AppLockUiState
import com.docverse.app.core.security.OnboardingPolicy
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.update.AppUpdateManager
import com.docverse.app.core.update.AvailableAppUpdate
import com.docverse.app.core.update.UpdateInstallEvent
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.workspace.WorkspaceRepository
import com.docverse.app.widget.DocverseWidgetProvider
import kotlinx.coroutines.launch

enum class DocverseRoute(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Rounded.Home),
    VAULT("Vault", Icons.Rounded.Folder),
    STUDIO("Studio", Icons.Rounded.AutoAwesomeMosaic),
    CONNECT("Connect", Icons.Rounded.WifiTethering),
    SCHEDULE("Schedule", Icons.Rounded.Schedule),
    WORKSPACE("Workspace", Icons.Rounded.Groups),
    SETTINGS("Settings", Icons.Rounded.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MainShellScreen(
    lockManager: AppLockManager,
    lockState: AppLockUiState,
    vaultRepo: VaultRepository,
    externalViewUri: Uri? = null,
    onExternalViewConsumed: () -> Unit = {},
    initialShortcutAction: String? = null,
    onShortcutActionConsumed: () -> Unit = {}
) {
    var currentRoute by remember { mutableStateOf(DocverseRoute.HOME) }
    var activeDocument by remember { mutableStateOf<VaultDocument?>(null) }
    var activeDeviceFile by remember { mutableStateOf<DeviceFileItem?>(null) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showUserManual by remember { mutableStateOf(false) }
    var showBackupSync by remember { mutableStateOf(false) }
    var insightsInitialTab by remember { mutableStateOf<InsightsAutomationTab?>(null) }
    var vaultInitialTab by remember { mutableStateOf(VaultTabMode.DEVICE) }
    var quickShareTarget by remember { mutableStateOf<QuickShareTarget?>(null) }
    var connectSeedDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var connectSeedTab by remember { mutableStateOf(0) }
    var availableUpdate by remember { mutableStateOf<AvailableAppUpdate?>(null) }
    var showVersionUpdateDialog by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateProgress by remember { mutableFloatStateOf(0f) }
    var downloadedApkFile by remember { mutableStateOf<java.io.File?>(null) }
    var pendingAutoInstallAfterPermission by remember { mutableStateOf(false) }
    var updateError by remember { mutableStateOf<String?>(null) }
    var isCheckingUpdate by remember { mutableStateOf(false) }
    val vaultState by vaultRepo.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val workspaceRepo = remember { WorkspaceRepository(context) }
    val workspaceState by workspaceRepo.state.collectAsStateWithLifecycle()

    var storageStatus by remember { mutableStateOf(DeviceFilesScanner.checkPermissions(context)) }
    var showPermissionPrompt by remember { mutableStateOf(!storageStatus.hasAllFilesAccess && !storageStatus.hasMediaAccess) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        storageStatus = DeviceFilesScanner.checkPermissions(context)
        if (storageStatus.hasAllFilesAccess) {
            showPermissionPrompt = false
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                storageStatus = DeviceFilesScanner.checkPermissions(context)
                if (storageStatus.hasAllFilesAccess) {
                    showPermissionPrompt = false
                }
                val pendingApk = downloadedApkFile
                if (pendingAutoInstallAfterPermission && pendingApk != null && pendingApk.exists() && AppUpdateManager.canInstallDirectly(context)) {
                    pendingAutoInstallAfterPermission = false
                    scope.launch {
                        lockManager.markExternalIntentLaunched()
                        AppUpdateManager.launchApkInstaller(context, pendingApk).onFailure { err ->
                            updateError = "Install failed: ${err.message}"
                        }
                    }
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        AppUpdateManager.installEvents.collect { evt ->
            when (evt) {
                UpdateInstallEvent.Succeeded -> {
                    availableUpdate = null
                    downloadedApkFile = null
                    showVersionUpdateDialog = false
                    updateError = null
                    snackbarHostState.showSnackbar("DOCVERSE updated successfully!")
                }
                UpdateInstallEvent.Cancelled -> {
                    snackbarHostState.showSnackbar("Update cancelled. Tap Update at the top whenever ready.")
                }
                is UpdateInstallEvent.Failed -> {
                    updateError = evt.reason
                    showVersionUpdateDialog = true
                }
            }
        }
    }

    val startDirectInAppUpdate: (AvailableAppUpdate) -> Unit = { upd ->
        if (!updateDownloading) {
            updateError = null
            val cachedApk = downloadedApkFile
            if (cachedApk != null && cachedApk.exists() && cachedApk.length() > 100_000L) {
                if (!AppUpdateManager.canInstallDirectly(context) && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    pendingAutoInstallAfterPermission = true
                    lockManager.markExternalIntentLaunched()
                    context.startActivity(
                        Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                            data = Uri.parse("package:${context.packageName}")
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                    )
                } else {
                    scope.launch {
                        lockManager.markExternalIntentLaunched()
                        AppUpdateManager.launchApkInstaller(context, cachedApk).onFailure { err ->
                            updateError = "Install launch failed: ${err.message}"
                        }
                    }
                }
            } else {
                updateDownloading = true
                updateProgress = 0f
                scope.launch {
                    AppUpdateManager.downloadUpdateApk(context, upd.downloadUrl) { pct ->
                        updateProgress = pct
                    }.onSuccess { apk ->
                        updateDownloading = false
                        downloadedApkFile = apk
                        if (AppUpdateManager.canInstallDirectly(context)) {
                            lockManager.markExternalIntentLaunched()
                            AppUpdateManager.launchApkInstaller(context, apk).onFailure { err ->
                                updateError = "Install launch failed: ${err.message}"
                            }
                        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                            pendingAutoInstallAfterPermission = true
                            lockManager.markExternalIntentLaunched()
                            snackbarHostState.showSnackbar("Turn ON 'Allow from this source' once — DOCVERSE will install right after.")
                            context.startActivity(
                                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
                                    data = Uri.parse("package:${context.packageName}")
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                            )
                        }
                    }.onFailure { err ->
                        updateDownloading = false
                        updateError = "Download failed: ${err.message}"
                        showVersionUpdateDialog = true
                    }
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        vaultRepo.purgeExpiredRecentlyDeleted(30)
        AppUpdateManager.checkForUpdate().onSuccess { update ->
            if (update != null) {
                availableUpdate = update
                postUpdateNotification(context, update.versionName, update.releaseNotes)
            }
        }
    }

    val openVersionUpdateCenter: () -> Unit = {
        showVersionUpdateDialog = true
        if (availableUpdate == null && !isCheckingUpdate && !updateDownloading) {
            isCheckingUpdate = true
            updateError = null
            scope.launch {
                AppUpdateManager.checkForUpdate()
                    .onSuccess { upd ->
                        isCheckingUpdate = false
                        availableUpdate = upd
                    }
                    .onFailure { err ->
                        isCheckingUpdate = false
                        updateError = "Could not check updates: ${err.message ?: "Check internet connection"}"
                    }
            }
        }
    }

    LaunchedEffect(externalViewUri) {
        if (externalViewUri != null) {
            activeDeviceFile = DeviceFilesScanner.buildItemFromViewUri(context, externalViewUri)
            onExternalViewConsumed()
        }
    }

    LaunchedEffect(initialShortcutAction) {
        when (initialShortcutAction) {
            DocverseWidgetProvider.ACTION_SCAN -> {
                activeDocument = null
                activeDeviceFile = null
                currentRoute = DocverseRoute.STUDIO
                onShortcutActionConsumed()
            }
            DocverseWidgetProvider.ACTION_QUICK_SHARE -> {
                activeDocument = null
                activeDeviceFile = null
                connectSeedTab = 1
                currentRoute = DocverseRoute.CONNECT
                onShortcutActionConsumed()
            }
            DocverseWidgetProvider.ACTION_VAULT -> {
                activeDocument = null
                activeDeviceFile = null
                currentRoute = DocverseRoute.VAULT
                onShortcutActionConsumed()
            }
            "open_updates" -> {
                activeDocument = null
                activeDeviceFile = null
                openVersionUpdateCenter()
                onShortcutActionConsumed()
            }
        }
    }

    val viewingDeviceFile = activeDeviceFile
    if (viewingDeviceFile != null) {
        BackHandler { activeDeviceFile = null }
        DeviceFileViewerScreen(
            item = viewingDeviceFile,
            vaultRepo = vaultRepo,
            onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
            onClose = { activeDeviceFile = null }
        )
        return
    }

    val viewingDoc = activeDocument
    if (viewingDoc != null) {
        BackHandler { activeDocument = null }
        DocumentViewerScreen(
            doc = viewingDoc,
            vaultRepo = vaultRepo,
            onClose = { activeDocument = null }
        )
        return
    }

    if (showUserManual) {
        BackHandler { showUserManual = false }
        UserManualScreen(
            onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
            onBack = { showUserManual = false }
        )
        return
    }

    if (showBackupSync) {
        BackHandler { showBackupSync = false }
        BackupAndSyncScreen(
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
            onBack = { showBackupSync = false }
        )
        return
    }

    insightsInitialTab?.let { startTab ->
        BackHandler { insightsInitialTab = null }
        InsightsAndAutomationScreen(
            vaultRepo = vaultRepo,
            vaultState = vaultState,
            workspaceState = workspaceState,
            initialTab = startTab,
            onOpenRecentlyDeleted = {
                insightsInitialTab = null
                vaultInitialTab = VaultTabMode.TRASH
                currentRoute = DocverseRoute.VAULT
            },
            onOpenBackupSync = {
                insightsInitialTab = null
                showBackupSync = true
            },
            onOpenSchedule = {
                insightsInitialTab = null
                currentRoute = DocverseRoute.SCHEDULE
            },
            onBack = { insightsInitialTab = null }
        )
        return
    }

    val isTabletOrWide = LocalConfiguration.current.screenWidthDp >= 600

    val shareApkAction: () -> Unit = {
        AppShareHelper.shareOfflineApk(context) {
            lockManager.markExternalIntentLaunched()
        }.onSuccess {
            lockManager.logShareApkEvent()
        }.onFailure { err ->
            scope.launch {
                snackbarHostState.showSnackbar("Unable to share APK: ${err.message}")
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        topBar = {
            if (!isTabletOrWide) {
                TopAppBar(
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Image(
                                painter = painterResource(R.drawable.docverse_icon),
                                contentDescription = null,
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(RoundedCornerShape(8.dp))
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(currentRoute.label, fontWeight = FontWeight.Bold)
                        }
                    },
                    actions = {
                        val topUpd = availableUpdate
                        if (topUpd != null || updateDownloading) {
                            Surface(
                                onClick = {
                                    if (topUpd != null && !updateDownloading) {
                                        startDirectInAppUpdate(topUpd)
                                    } else {
                                        showVersionUpdateDialog = true
                                    }
                                },
                                shape = RoundedCornerShape(16.dp),
                                color = DocverseColors.EmeraldOk.copy(alpha = 0.16f),
                                border = BorderStroke(1.dp, DocverseColors.EmeraldOk),
                                modifier = Modifier.padding(end = 4.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                                ) {
                                    Icon(
                                        Icons.Rounded.SystemUpdate,
                                        contentDescription = "Update DOCVERSE",
                                        tint = DocverseColors.EmeraldOk,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = when {
                                            updateDownloading -> "${(updateProgress * 100).toInt()}%"
                                            topUpd != null -> "Update"
                                            else -> "Update"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = DocverseColors.EmeraldOk
                                    )
                                }
                            }
                        }
                        IconButton(onClick = { showMoreSheet = true }) {
                            Icon(Icons.Rounded.Menu, contentDescription = "More Sections")
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (!isTabletOrWide) {
                NavigationBar {
                    listOf(
                        DocverseRoute.HOME,
                        DocverseRoute.VAULT,
                        DocverseRoute.STUDIO,
                        DocverseRoute.CONNECT
                    ).forEach { route ->
                        NavigationBarItem(
                            selected = currentRoute == route,
                            onClick = {
                                if (route == DocverseRoute.VAULT) {
                                    vaultInitialTab = VaultTabMode.DEVICE
                                }
                                currentRoute = route
                            },
                            icon = { Icon(route.icon, contentDescription = route.label) },
                            label = { Text(route.label) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
            if (isTabletOrWide) {
                NavigationRail {
                    DocverseRoute.entries.forEach { route ->
                        NavigationRailItem(
                            selected = currentRoute == route,
                            onClick = {
                                if (route == DocverseRoute.VAULT) {
                                    vaultInitialTab = VaultTabMode.DEVICE
                                }
                                currentRoute = route
                            },
                            icon = { Icon(route.icon, contentDescription = route.label) },
                            label = { Text(route.label) }
                        )
                    }
                }
            }

            Column(modifier = Modifier.weight(1f)) {
                val bannerUpd = availableUpdate
                if (bannerUpd != null || updateDownloading) {
                    Surface(
                        color = DocverseColors.ElectricBlue.copy(alpha = 0.10f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                                    Icon(
                                        Icons.Rounded.SystemUpdate,
                                        contentDescription = null,
                                        tint = DocverseColors.ElectricBlue,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = when {
                                            updateDownloading -> "Updating inside DOCVERSE… ${(updateProgress * 100).toInt()}%"
                                            downloadedApkFile != null -> "v${bannerUpd?.versionName.orEmpty()} ready — tap Install"
                                            else -> "New DOCVERSE v${bannerUpd?.versionName.orEmpty()} available"
                                        },
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                                if (bannerUpd != null && !updateDownloading) {
                                    DocverseGradientButton(
                                        onClick = { startDirectInAppUpdate(bannerUpd) }
                                    ) {
                                        Text(
                                            if (downloadedApkFile != null) "Install" else "Update",
                                            style = MaterialTheme.typography.labelMedium
                                        )
                                    }
                                }
                            }
                            if (updateDownloading) {
                                Spacer(modifier = Modifier.height(6.dp))
                                LinearProgressIndicator(
                                    progress = { updateProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }
                }
                Box(modifier = Modifier.weight(1f)) {
                    when (currentRoute) {
                    DocverseRoute.HOME -> HomeScreen(
                        lockState = lockState,
                        vaultState = vaultState,
                        onNavigate = {
                            if (it == DocverseRoute.VAULT) {
                                vaultInitialTab = VaultTabMode.LIBRARY
                            }
                            currentRoute = it
                        },
                        onOpenDocument = { doc -> activeDocument = doc },
                        onLockNow = { lockManager.lockNow() },
                        onOpenAllMobileFiles = {
                            vaultInitialTab = VaultTabMode.DEVICE
                            currentRoute = DocverseRoute.VAULT
                        },
                        onOpenRecentlyDeleted = {
                            vaultInitialTab = VaultTabMode.TRASH
                            currentRoute = DocverseRoute.VAULT
                        },
                        onOpenBackupSync = { showBackupSync = true },
                        onOpenInsights = { insightsInitialTab = InsightsAutomationTab.INSIGHTS },
                        onOpenAutomation = { insightsInitialTab = InsightsAutomationTab.AUTOMATION },
                        onQuickShareVault = { doc -> quickShareTarget = QuickShareTarget.Vault(doc) },
                        onShareApk = shareApkAction,
                        latestUpdate = availableUpdate,
                        isCheckingUpdate = isCheckingUpdate,
                        onOpenVersionUpdateDialog = {
                            val u = availableUpdate
                            if (u != null && !updateDownloading) startDirectInAppUpdate(u)
                            else openVersionUpdateCenter()
                        }
                    )
                    DocverseRoute.VAULT -> VaultScreen(
                        vaultRepo = vaultRepo,
                        vaultState = vaultState,
                        onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
                        onOpenDocument = { doc -> activeDocument = doc },
                        onOpenDeviceFile = { item -> activeDeviceFile = item },
                        onQuickShareDevice = { item -> quickShareTarget = QuickShareTarget.Device(item) },
                        onQuickShareVault = { doc -> quickShareTarget = QuickShareTarget.Vault(doc) },
                        initialTab = vaultInitialTab
                    )
                    DocverseRoute.STUDIO -> StudioScreen(
                        vaultRepo = vaultRepo,
                        vaultState = vaultState,
                        onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() }
                    )
                    DocverseRoute.CONNECT -> ConnectScreen(
                        vaultRepo = vaultRepo,
                        vaultState = vaultState,
                        initialQuickDoc = connectSeedDoc,
                        initialTabIndex = connectSeedTab,
                        onQuickSeedConsumed = { connectSeedDoc = null; connectSeedTab = 0 },
                        onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() }
                    )
                    DocverseRoute.SCHEDULE -> ScheduleScreen(
                        vaultRepo = vaultRepo,
                        vaultState = vaultState,
                        onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
                        onGoToConnect = { currentRoute = DocverseRoute.CONNECT }
                    )
                    DocverseRoute.WORKSPACE -> WorkspaceScreen(
                        workspaceRepo = workspaceRepo,
                        vaultState = vaultState,
                        onOpenVaultDocument = { doc -> activeDocument = doc },
                        onOpenDeviceFile = { item -> activeDeviceFile = item }
                    )
                    DocverseRoute.SETTINGS -> SettingsScreen(
                        lockState = lockState,
                        trashedCount = vaultState.documents.count { it.isTrashed },
                        onToggleTheme = { lockManager.setDarkTheme(it) },
                        onChangeLockDelay = { lockManager.setLockDelaySeconds(it) },
                        onToggleBiometrics = { lockManager.setBiometricEnabled(it) },
                        onChangePassword = { c, n -> lockManager.changePassword(c, n) },
                        onRegenerateRecoveryKey = { lockManager.regenerateRecoveryKey() },
                        onLockNow = { lockManager.lockNow() },
                        onOpenBackupSync = { showBackupSync = true },
                        onOpenRecentlyDeleted = {
                            vaultInitialTab = VaultTabMode.TRASH
                            currentRoute = DocverseRoute.VAULT
                        },
                        onOpenInsightsAndAutomation = { insightsInitialTab = InsightsAutomationTab.INSIGHTS },
                        onSubmitFriendReceipt = { code -> lockManager.submitFriendReferralReceipt(code) },
                        onUpdateUserName = { name -> lockManager.updateUserName(name) },
                        onShareApk = shareApkAction,
                        isCheckingUpdate = isCheckingUpdate,
                        onCheckForUpdates = {
                            if (!isCheckingUpdate) {
                                isCheckingUpdate = true
                                updateError = null
                                scope.launch {
                                    AppUpdateManager.checkForUpdate()
                                        .onSuccess { upd ->
                                            isCheckingUpdate = false
                                            availableUpdate = upd
                                            if (upd != null) {
                                                downloadedApkFile = null
                                                showVersionUpdateDialog = true
                                            } else {
                                                snackbarHostState.showSnackbar("DOCVERSE v${BuildConfig.VERSION_NAME} is already up to date.")
                                            }
                                        }
                                        .onFailure { err ->
                                            isCheckingUpdate = false
                                            snackbarHostState.showSnackbar("Update check failed: ${err.message ?: "Offline"}")
                                        }
                                }
                            }
                        }
                    )
                }
                }
            }
        }
    }

    if (showMoreSheet) {
        ModalBottomSheet(onDismissRequest = { showMoreSheet = false }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = "More DOCVERSE Sections",
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp)
                )
                listOf(
                    DocverseRoute.SCHEDULE,
                    DocverseRoute.WORKSPACE,
                    DocverseRoute.SETTINGS
                ).forEach { route ->
                    ListItem(
                        headlineContent = { Text(route.label, fontWeight = FontWeight.SemiBold) },
                        leadingContent = { Icon(route.icon, contentDescription = route.label) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                currentRoute = route
                                showMoreSheet = false
                            }
                    )
                }
                ListItem(
                    headlineContent = { Text("Backup, .pdfvault & Sync", fontWeight = FontWeight.SemiBold) },
                    leadingContent = { Icon(Icons.Rounded.Backup, contentDescription = "Backup & Sync") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            showBackupSync = true
                        }
                )
                ListItem(
                    headlineContent = { Text("Private Insights", fontWeight = FontWeight.SemiBold) },
                    leadingContent = { Icon(Icons.Rounded.Analytics, contentDescription = "Private Insights") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            insightsInitialTab = InsightsAutomationTab.INSIGHTS
                        }
                )
                ListItem(
                    headlineContent = { Text("Automation Workflows", fontWeight = FontWeight.SemiBold) },
                    leadingContent = { Icon(Icons.Rounded.AutoFixHigh, contentDescription = "Automation") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            insightsInitialTab = InsightsAutomationTab.AUTOMATION
                        }
                )
                ListItem(
                    headlineContent = {
                        Text(
                            "Recently Deleted (${vaultState.documents.count { it.isTrashed }})",
                            fontWeight = FontWeight.SemiBold
                        )
                    },
                    leadingContent = { Icon(Icons.Rounded.DeleteOutline, contentDescription = "Recently Deleted") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            vaultInitialTab = VaultTabMode.TRASH
                            currentRoute = DocverseRoute.VAULT
                        }
                )
                ListItem(
                    headlineContent = { Text("User Manual (Illustrated Guide)", fontWeight = FontWeight.SemiBold) },
                    leadingContent = { Icon(Icons.Rounded.MenuBook, contentDescription = "User Manual") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            showUserManual = true
                        }
                )
                ListItem(
                    headlineContent = { Text("App Version & Updates", fontWeight = FontWeight.SemiBold) },
                    supportingContent = {
                        Text(
                            if (availableUpdate != null) {
                                "Installed v${BuildConfig.VERSION_NAME} • Update v${availableUpdate!!.versionName} available!"
                            } else {
                                "Installed v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE}) • Check & install updates"
                            }
                        )
                    },
                    leadingContent = {
                        Icon(
                            Icons.Rounded.SystemUpdate,
                            contentDescription = "App Version & Updates",
                            tint = if (availableUpdate != null) DocverseColors.EmeraldOk else MaterialTheme.colorScheme.onSurface
                        )
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            openVersionUpdateCenter()
                        }
                )
                ListItem(
                    headlineContent = { Text("About DOCVERSE & Creator", fontWeight = FontWeight.SemiBold) },
                    leadingContent = { Icon(Icons.Rounded.Info, contentDescription = "About DOCVERSE") },
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            showMoreSheet = false
                            showAboutDialog = true
                        }
                )
            }
        }
    }

    if (showAboutDialog) {
        val creatorDisplay = OnboardingPolicy.CREATOR_NAME
        val aboutShareText = buildString {
            appendLine("DOCVERSE — Your Documents. Your Space. Your Control.")
            appendLine("Created by: $creatorDisplay")
            appendLine()
            appendLine(OnboardingPolicy.ABOUT_DETAILED_TEXT)
        }

        AlertDialog(
            onDismissRequest = { showAboutDialog = false },
            title = { Text("About DOCVERSE & Creator") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "DOCVERSE v${BuildConfig.VERSION_NAME}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = DocverseColors.ElectricBlue
                    )
                    Text(
                        text = "Created by: $creatorDisplay",
                        fontWeight = FontWeight.Bold,
                        color = DocverseColors.CyanAccent
                    )
                    Text(
                        text = OnboardingPolicy.ABOUT_DETAILED_TEXT,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    OutlinedButton(
                        onClick = {
                            lockManager.markExternalIntentLaunched()
                            val send = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "DOCVERSE by $creatorDisplay")
                                putExtra(Intent.EXTRA_TEXT, aboutShareText)
                            }
                            context.startActivity(
                                Intent.createChooser(send, "Share Creator & DOCVERSE Info")
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share Creator & App Info")
                    }
                    DocverseGradientButton(
                        onClick = {
                            showAboutDialog = false
                            shareApkAction()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Share DOCVERSE Installer (.apk)")
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showAboutDialog = false }) { Text("Close") }
            }
        )
    }

    if (showPermissionPrompt) {
        AlertDialog(
            onDismissRequest = { showPermissionPrompt = false },
            title = { Text("Allow DOCVERSE to Access Mobile Files & Media") },
            text = {
                Column {
                    Text("So you don't have to manually import every document, allow DOCVERSE to browse your phone's PDFs, Downloads, Office docs, Photos, and Videos directly:")
                    Spacer(modifier = Modifier.height(10.dp))
                    if (!storageStatus.hasMediaAccess) {
                        OutlinedButton(
                            onClick = {
                                mediaPermissionLauncher.launch(DeviceFilesScanner.requiredRuntimePermissions())
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Allow Photos & Videos Access")
                        }
                        Spacer(modifier = Modifier.height(8.dp))
                    }
                    if (!storageStatus.hasAllFilesAccess) {
                        DocverseGradientButton(
                            onClick = {
                                lockManager.markExternalIntentLaunched()
                                context.startActivity(DeviceFilesScanner.buildAllFilesAccessIntent(context))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Allow All Files Access (PDFs & Docs)")
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showPermissionPrompt = false }) {
                    Text(if (storageStatus.hasAnyReadAccess) "Done" else "Not Now")
                }
            }
        )
    }

    quickShareTarget?.let { target ->
        QuickShareModalSheet(
            target = target,
            vaultRepo = vaultRepo,
            onExternalIntentLaunched = { lockManager.markExternalIntentLaunched() },
            onOpenConnectNearby = { doc ->
                connectSeedDoc = doc
                connectSeedTab = 2 // ConnectTab.NEARBY
                currentRoute = DocverseRoute.CONNECT
            },
            onOpenConnectInternet = { doc ->
                connectSeedDoc = doc
                connectSeedTab = 1 // ConnectTab.SEND
                currentRoute = DocverseRoute.CONNECT
            },
            onDismiss = { quickShareTarget = null }
        )
    }

    if (showVersionUpdateDialog) {
        val upd = availableUpdate
        AlertDialog(
            onDismissRequest = { if (!updateDownloading) showVersionUpdateDialog = false },
            title = {
                Text(
                    if (upd != null) "DOCVERSE Update Available (v${upd.versionName})"
                    else "DOCVERSE Version Details"
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Installed Version: v${BuildConfig.VERSION_NAME} (Build ${BuildConfig.VERSION_CODE})",
                        fontWeight = FontWeight.SemiBold,
                        color = DocverseColors.ElectricBlue
                    )
                    when {
                        isCheckingUpdate -> {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text(
                                text = "Checking online server for new version…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        upd != null -> {
                            Text(upd.releaseNotes.ifBlank { "A newer version of DOCVERSE is ready to install." })
                            if (updateDownloading) {
                                Spacer(modifier = Modifier.height(4.dp))
                                LinearProgressIndicator(
                                    progress = { updateProgress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    text = "Downloading update… ${(updateProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DocverseColors.CyanAccent
                                )
                            } else if (downloadedApkFile != null) {
                                Text(
                                    text = if (AppUpdateManager.canInstallDirectly(context)) {
                                        "Update package ready! Tap Install Update Now to upgrade."
                                    } else {
                                        "Update downloaded! Allow 'Install unknown apps' once for DOCVERSE, then tap Install Update Now."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DocverseColors.EmeraldOk
                                )
                            }
                        }
                        else -> {
                            Text(
                                text = "You are running the latest installed version on this device. Tap Check Again anytime internet is on.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (!updateError.isNullOrBlank()) {
                        Text(
                            text = updateError!!,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                when {
                    isCheckingUpdate -> {
                        TextButton(onClick = {}, enabled = false) { Text("Checking…") }
                    }
                    updateDownloading -> {
                        TextButton(onClick = {}, enabled = false) { Text("Downloading…") }
                    }
                    upd != null && downloadedApkFile != null -> {
                        DocverseGradientButton(onClick = { startDirectInAppUpdate(upd) }) {
                            Text(
                                if (AppUpdateManager.canInstallDirectly(context)) "Install Update Now"
                                else "Allow & Install"
                            )
                        }
                    }
                    upd != null && upd.downloadUrl.isNotBlank() -> {
                        DocverseGradientButton(onClick = { startDirectInAppUpdate(upd) }) {
                            Text("Update Now (In-App)")
                        }
                    }
                    else -> {
                        DocverseGradientButton(onClick = {
                            isCheckingUpdate = true
                            updateError = null
                            scope.launch {
                                AppUpdateManager.checkForUpdate()
                                    .onSuccess { nextUpd ->
                                        isCheckingUpdate = false
                                        availableUpdate = nextUpd
                                        if (nextUpd == null) {
                                            snackbarHostState.showSnackbar("DOCVERSE v${BuildConfig.VERSION_NAME} is up to date!")
                                        }
                                    }
                                    .onFailure { err ->
                                        isCheckingUpdate = false
                                        updateError = "Update check failed: ${err.message ?: "Offline"}"
                                    }
                            }
                        }) { Text("Check for Updates") }
                    }
                }
            },
            dismissButton = {
                if (!updateDownloading) {
                    TextButton(onClick = { showVersionUpdateDialog = false }) { Text("Close") }
                }
            }
        )
    }
}

private fun postUpdateNotification(
    context: Context,
    versionName: String,
    notes: String
) {
    runCatching {
        val mgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channelId = "docverse_updates"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            mgr.createNotificationChannel(
                NotificationChannel(channelId, "App Updates", NotificationManager.IMPORTANCE_DEFAULT)
            )
        }
        val tapIntent = (context.packageManager.getLaunchIntentForPackage(context.packageName) ?: Intent()).apply {
            putExtra(DocverseWidgetProvider.EXTRA_WIDGET_ACTION, "open_updates")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }

        val pi = PendingIntent.getActivity(
            context,
            901,
            tapIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notif = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.drawable.docverse_icon)
            .setContentTitle("DOCVERSE v$versionName Update Available")
            .setContentText(notes.ifBlank { "Tap to update DOCVERSE to the latest version." })
            .setAutoCancel(true)
            .setContentIntent(pi)
            .build()
        mgr.notify(901, notif)
    }
}
