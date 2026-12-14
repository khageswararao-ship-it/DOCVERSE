package com.docverse.app.ui.screens

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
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
import com.docverse.app.R
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.security.AppLockManager
import com.docverse.app.core.security.AppLockUiState
import com.docverse.app.core.security.OnboardingPolicy
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.workspace.WorkspaceRepository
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
    onExternalViewConsumed: () -> Unit = {}
) {
    var currentRoute by remember { mutableStateOf(DocverseRoute.HOME) }
    var activeDocument by remember { mutableStateOf<VaultDocument?>(null) }
    var activeDeviceFile by remember { mutableStateOf<DeviceFileItem?>(null) }
    var showMoreSheet by remember { mutableStateOf(false) }
    var showAboutDialog by remember { mutableStateOf(false) }
    var showBackupSync by remember { mutableStateOf(false) }
    var insightsInitialTab by remember { mutableStateOf<InsightsAutomationTab?>(null) }
    var vaultInitialTab by remember { mutableStateOf(VaultTabMode.DEVICE) }
    var quickShareTarget by remember { mutableStateOf<QuickShareTarget?>(null) }
    var connectSeedDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var connectSeedTab by remember { mutableStateOf(0) }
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
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(Unit) {
        vaultRepo.purgeExpiredRecentlyDeleted(30)
    }

    LaunchedEffect(externalViewUri) {
        if (externalViewUri != null) {
            activeDeviceFile = DeviceFilesScanner.buildItemFromViewUri(context, externalViewUri)
            onExternalViewConsumed()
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
                        onShareApk = shareApkAction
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
                        onShareApk = shareApkAction
                    )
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
                        text = "DOCVERSE v1.0",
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
}
