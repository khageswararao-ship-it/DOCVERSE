package com.docverse.app.ui.screens

import android.app.Activity
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteForever
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Label
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.PermMedia
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.RestoreFromTrash
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.docverse.app.core.device.DeleteDeviceResult
import com.docverse.app.core.device.DeviceFileCategory
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.device.PureDeviceFileClassifier
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultFolder
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultSortOrder
import com.docverse.app.core.vault.VaultTypeFilter
import com.docverse.app.core.vault.VaultUiState
import kotlinx.coroutines.launch

enum class VaultTabMode {
    DEVICE, LIBRARY, FAVORITES, DUPLICATES, TRASH
}

private enum class DeviceCleanupMode(val label: String) {
    ALL("All"),
    LARGE("Large >50 MB"),
    DUPLICATES("Duplicate Media/Files")
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun VaultScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    initialTab: VaultTabMode = VaultTabMode.DEVICE,
    onExternalIntentLaunched: () -> Unit,
    onOpenDocument: (VaultDocument) -> Unit,
    onOpenDeviceFile: (DeviceFileItem) -> Unit,
    onQuickShareDevice: (DeviceFileItem) -> Unit = {},
    onQuickShareVault: (VaultDocument) -> Unit = {}
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var tabMode by remember(initialTab) { mutableStateOf(initialTab) }
    var currentFolderId by remember { mutableStateOf<String?>(null) }
    var searchQuery by remember { mutableStateOf("") }
    var typeFilter by remember { mutableStateOf(VaultTypeFilter.ALL) }
    var deviceCategory by remember { mutableStateOf(DeviceFileCategory.ALL) }
    var deviceCleanupMode by remember { mutableStateOf(DeviceCleanupMode.ALL) }
    var sortOrder by remember { mutableStateOf(VaultSortOrder.DATE_DESC) }
    var selectedDocIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var isImporting by remember { mutableStateOf(false) }

    var permissionStatus by remember { mutableStateOf(DeviceFilesScanner.checkPermissions(context)) }
    var deviceFiles by remember { mutableStateOf<List<DeviceFileItem>>(emptyList()) }
    var isScanningDevice by remember { mutableStateOf(false) }
    var pendingDeleteDeviceFile by remember { mutableStateOf<DeviceFileItem?>(null) }
    var pendingDeleteVaultDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var rescanNonce by remember { mutableIntStateOf(0) }

    val mediaPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        permissionStatus = DeviceFilesScanner.checkPermissions(context)
        rescanNonce++
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val updated = DeviceFilesScanner.checkPermissions(context)
                if (updated != permissionStatus) {
                    permissionStatus = updated
                    rescanNonce++
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(tabMode, permissionStatus, rescanNonce) {
        if (tabMode == VaultTabMode.DEVICE && permissionStatus.hasAnyReadAccess) {
            isScanningDevice = true
            deviceFiles = DeviceFilesScanner.scanDeviceFiles(context)
            isScanningDevice = false
        }
    }

    // Dialog states
    var showCreateFolderDialog by remember { mutableStateOf(false) }
    var renamingFolder by remember { mutableStateOf<VaultFolder?>(null) }
    var renamingDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var taggingDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var moveTargetDocs by remember { mutableStateOf<List<VaultDocument>?>(null) }
    var pendingExportDoc by remember { mutableStateOf<VaultDocument?>(null) }
    var showSortMenu by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val deleteConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            rescanNonce++
            scope.launch { snackbarHostState.showSnackbar("File permanently deleted from device") }
        }
    }
    val colors = MaterialTheme.colorScheme

    val importPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments()
    ) { uris: List<Uri> ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        scope.launch {
            isImporting = true
            var okCount = 0
            var lastErr: String? = null
            val folderDest = if (tabMode == VaultTabMode.LIBRARY) currentFolderId else null
            uris.forEach { uri ->
                vaultRepo.importDocument(uri, folderDest)
                    .onSuccess { okCount++ }
                    .onFailure { lastErr = it.message }
            }
            isImporting = false
            val msg = if (lastErr != null && okCount == 0) {
                "Import failed: $lastErr"
            } else if (lastErr != null) {
                "Imported $okCount file(s); 1 error: $lastErr"
            } else {
                "Encrypted & saved $okCount file(s) in Vault"
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val exportPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("*/*")
    ) { destUri: Uri? ->
        val doc = pendingExportDoc
        pendingExportDoc = null
        if (destUri != null && doc != null) {
            scope.launch {
                vaultRepo.exportDocumentToUri(doc, destUri)
                    .onSuccess { snackbarHostState.showSnackbar("Exported copy of ${doc.originalFilename}") }
                    .onFailure { snackbarHostState.showSnackbar("Export failed: ${it.message}") }
            }
        }
    }

    // Build folder breadcrumb path
    val folderBreadcrumbs = remember(vaultState.folders, currentFolderId) {
        val byId = vaultState.folders.associateBy { it.id }
        val chain = mutableListOf<VaultFolder>()
        var cursor = currentFolderId?.let { byId[it] }
        val visited = mutableSetOf<String>()
        while (cursor != null && visited.add(cursor.id)) {
            chain.add(cursor)
            cursor = cursor.parentId?.let { byId[it] }
        }
        chain.reversed()
    }

    val childFolders = remember(vaultState.folders, currentFolderId, tabMode, searchQuery) {
        if (tabMode != VaultTabMode.LIBRARY || searchQuery.isNotBlank()) {
            emptyList()
        } else {
            vaultState.folders.filter { it.parentId == currentFolderId }
        }
    }

    val largeDeviceFiles = remember(deviceFiles) { PureDeviceFileClassifier.findLargeFiles(deviceFiles) }
    val duplicateDeviceFiles = remember(deviceFiles) { PureDeviceFileClassifier.findPotentialDuplicates(deviceFiles) }

    val filteredDeviceFiles = remember(deviceFiles, largeDeviceFiles, duplicateDeviceFiles, searchQuery, deviceCategory, deviceCleanupMode, sortOrder) {
        val q = searchQuery.trim().lowercase()
        val cleanupBase = when (deviceCleanupMode) {
            DeviceCleanupMode.ALL -> deviceFiles
            DeviceCleanupMode.LARGE -> largeDeviceFiles
            DeviceCleanupMode.DUPLICATES -> duplicateDeviceFiles
        }
        val byCat = if (deviceCategory == DeviceFileCategory.ALL) {
            cleanupBase
        } else {
            cleanupBase.filter { it.category == deviceCategory }
        }
        val searched = if (q.isBlank()) byCat else byCat.filter { item ->
            item.name.lowercase().contains(q) ||
                item.folderLabel.lowercase().contains(q) ||
                item.extension.lowercase().contains(q)
        }
        when (sortOrder) {
            VaultSortOrder.DATE_DESC -> searched.sortedByDescending { it.lastModifiedMs }
            VaultSortOrder.NAME_ASC -> searched.sortedBy { it.name.lowercase() }
            VaultSortOrder.SIZE_DESC -> searched.sortedByDescending { it.sizeBytes }
        }
    }

    val filteredDocs = remember(vaultState.documents, tabMode, currentFolderId, searchQuery, typeFilter, sortOrder) {
        val q = searchQuery.trim().lowercase()
        val base = when (tabMode) {
            VaultTabMode.DEVICE -> emptyList()
            VaultTabMode.LIBRARY -> vaultState.documents.filter {
                !it.isTrashed && (q.isNotBlank() || it.folderId == currentFolderId)
            }
            VaultTabMode.FAVORITES -> vaultState.documents.filter { !it.isTrashed && it.isFavorite }
            VaultTabMode.DUPLICATES -> vaultState.duplicateGroups.flatten()
            VaultTabMode.TRASH -> vaultState.documents.filter { it.isTrashed }
        }

        val searched = if (q.isBlank()) base else base.filter { doc ->
            doc.title.lowercase().contains(q) ||
                doc.originalFilename.lowercase().contains(q) ||
                doc.fileExtension.lowercase().contains(q) ||
                doc.tags.any { it.lowercase().contains(q) } ||
                (doc.ocrText?.lowercase()?.contains(q) == true)
        }

        val typed = when (typeFilter) {
            VaultTypeFilter.ALL -> searched
            VaultTypeFilter.PDF -> searched.filter { it.fileExtension == "pdf" }
            VaultTypeFilter.IMAGES -> searched.filter { it.fileExtension in listOf("jpg", "jpeg", "png") }
            VaultTypeFilter.DOCS -> searched.filter { it.fileExtension in listOf("docx", "xlsx", "pptx") }
            VaultTypeFilter.TEXT -> searched.filter { it.fileExtension == "txt" }
        }

        when (sortOrder) {
            VaultSortOrder.DATE_DESC -> typed.sortedByDescending { it.updatedAtMs }
            VaultSortOrder.NAME_ASC -> typed.sortedBy { it.title.lowercase() }
            VaultSortOrder.SIZE_DESC -> typed.sortedByDescending { it.sizeBytes }
        }
    }

    val trashedCount = remember(vaultState.documents) { vaultState.documents.count { it.isTrashed } }
    val dupeCount = remember(vaultState.duplicateGroups) { vaultState.duplicateGroups.sumOf { it.size } }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        floatingActionButton = {
            if (tabMode == VaultTabMode.LIBRARY && selectedDocIds.isEmpty()) {
                FloatingActionButton(
                    onClick = {
                        onExternalIntentLaunched()
                        importPicker.launch(
                            arrayOf(
                                "application/pdf",
                                "image/*",
                                "text/plain",
                                "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
                                "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
                                "application/vnd.openxmlformats-officedocument.presentationml.presentation"
                            )
                        )
                    },
                    containerColor = DocverseColors.ElectricBlue,
                    contentColor = colors.onPrimary
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Import Document")
                }
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            // Bulk selection toolbar or Search bar
            if (selectedDocIds.isNotEmpty()) {
                val chosenDocs = vaultState.documents.filter { it.id in selectedDocIds }
                DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedDocIds = emptySet() }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Clear Selection")
                            }
                            Text("${selectedDocIds.size} selected", fontWeight = FontWeight.Bold)
                        }
                        Row {
                            if (tabMode == VaultTabMode.TRASH) {
                                IconButton(onClick = {
                                    vaultRepo.restoreFromTrash(selectedDocIds.toList())
                                    selectedDocIds = emptySet()
                                }) {
                                    Icon(Icons.Rounded.RestoreFromTrash, contentDescription = "Restore")
                                }
                                IconButton(onClick = {
                                    vaultRepo.deleteForever(chosenDocs)
                                    selectedDocIds = emptySet()
                                }) {
                                    Icon(Icons.Rounded.DeleteForever, contentDescription = "Delete Forever", tint = DocverseColors.CrimsonDanger)
                                }
                            } else {
                                IconButton(onClick = {
                                    moveTargetDocs = chosenDocs
                                }) {
                                    Icon(Icons.AutoMirrored.Rounded.DriveFileMove, contentDescription = "Move")
                                }
                                IconButton(onClick = {
                                    vaultRepo.setFavorite(selectedDocIds.toList(), true)
                                    selectedDocIds = emptySet()
                                }) {
                                    Icon(Icons.Rounded.Star, contentDescription = "Favorite", tint = DocverseColors.AmberWarn)
                                }
                                IconButton(onClick = {
                                    vaultRepo.moveToTrash(selectedDocIds.toList())
                                    selectedDocIds = emptySet()
                                }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Move to Recycle Bin")
                                }
                            }
                        }
                    }
                }
            } else {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    placeholder = { Text("Search encrypted Vault, tags, extensions...") },
                    leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                    trailingIcon = {
                        Row {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { searchQuery = "" }) {
                                    Icon(Icons.Rounded.Close, contentDescription = "Clear")
                                }
                            }
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.Rounded.FilterList, contentDescription = "Sort")
                                }
                                DropdownMenu(expanded = showSortMenu, onDismissRequest = { showSortMenu = false }) {
                                    VaultSortOrder.entries.forEach { order ->
                                        DropdownMenuItem(
                                            text = { Text("Sort: ${order.label}") },
                                            onClick = {
                                                sortOrder = order
                                                showSortMenu = false
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (isImporting) {
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }

            Spacer(modifier = Modifier.height(10.dp))

            // Mode Tabs
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = tabMode == VaultTabMode.DEVICE,
                    onClick = { tabMode = VaultTabMode.DEVICE; selectedDocIds = emptySet() },
                    label = { Text("All Mobile (${deviceFiles.size})") }
                )
                FilterChip(
                    selected = tabMode == VaultTabMode.LIBRARY,
                    onClick = { tabMode = VaultTabMode.LIBRARY; selectedDocIds = emptySet() },
                    label = { Text("Encrypted Vault") }
                )
                FilterChip(
                    selected = tabMode == VaultTabMode.FAVORITES,
                    onClick = { tabMode = VaultTabMode.FAVORITES; selectedDocIds = emptySet() },
                    label = { Text("Favorites") }
                )
                FilterChip(
                    selected = tabMode == VaultTabMode.DUPLICATES,
                    onClick = { tabMode = VaultTabMode.DUPLICATES; selectedDocIds = emptySet() },
                    label = { Text("Duplicates ($dupeCount)") }
                )
                FilterChip(
                    selected = tabMode == VaultTabMode.TRASH,
                    onClick = { tabMode = VaultTabMode.TRASH; selectedDocIds = emptySet() },
                    label = { Text("Recently Deleted ($trashedCount)") }
                )
            }

            // Type Filter Chips
            if (tabMode == VaultTabMode.DEVICE) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    DeviceFileCategory.entries.forEach { cat ->
                        AssistChip(
                            onClick = { deviceCategory = cat },
                            label = {
                                Text(
                                    cat.label,
                                    color = if (deviceCategory == cat) DocverseColors.ElectricBlue else colors.onSurfaceVariant,
                                    fontWeight = if (deviceCategory == cat) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    FilterChip(
                        selected = deviceCleanupMode == DeviceCleanupMode.ALL,
                        onClick = { deviceCleanupMode = DeviceCleanupMode.ALL },
                        label = { Text("Storage Cleaner: All") }
                    )
                    FilterChip(
                        selected = deviceCleanupMode == DeviceCleanupMode.LARGE,
                        onClick = { deviceCleanupMode = DeviceCleanupMode.LARGE },
                        label = {
                            val totalBig = largeDeviceFiles.sumOf { it.sizeBytes }
                            Text("Large (${largeDeviceFiles.size} • ${AppShareHelper.formatBytes(totalBig)})")
                        }
                    )
                    FilterChip(
                        selected = deviceCleanupMode == DeviceCleanupMode.DUPLICATES,
                        onClick = { deviceCleanupMode = DeviceCleanupMode.DUPLICATES },
                        label = { Text("Duplicates (${duplicateDeviceFiles.size})") }
                    )
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    VaultTypeFilter.entries.forEach { filter ->
                        AssistChip(
                            onClick = { typeFilter = filter },
                            label = {
                                Text(
                                    filter.label,
                                    color = if (typeFilter == filter) DocverseColors.ElectricBlue else colors.onSurfaceVariant,
                                    fontWeight = if (typeFilter == filter) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        )
                    }
                }
            }

            // Breadcrumbs + New Folder button
            if (tabMode == VaultTabMode.LIBRARY) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (currentFolderId != null) {
                            IconButton(
                                onClick = {
                                    val curr = vaultState.folders.find { it.id == currentFolderId }
                                    currentFolderId = curr?.parentId
                                },
                                modifier = Modifier.size(32.dp)
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                            }
                        }
                        TextButton(onClick = { currentFolderId = null }) {
                            Text("Root", fontWeight = if (currentFolderId == null) FontWeight.Bold else FontWeight.Normal)
                        }
                        folderBreadcrumbs.forEach { folder ->
                            Text("/", color = colors.onSurfaceVariant)
                            TextButton(onClick = { currentFolderId = folder.id }) {
                                Text(
                                    folder.name,
                                    fontWeight = if (folder.id == currentFolderId) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        }
                    }
                    TextButton(onClick = { showCreateFolderDialog = true }) {
                        Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Folder")
                    }
                }
            } else if (tabMode == VaultTabMode.TRASH && filteredDocs.isNotEmpty()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = {
                        vaultRepo.restoreFromTrash(filteredDocs.map { it.id })
                    }) {
                        Icon(Icons.Rounded.RestoreFromTrash, contentDescription = null, tint = DocverseColors.EmeraldOk)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Restore All", color = DocverseColors.EmeraldOk)
                    }
                    TextButton(onClick = { vaultRepo.deleteForever(filteredDocs) }) {
                        Icon(Icons.Rounded.DeleteForever, contentDescription = null, tint = DocverseColors.CrimsonDanger)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Empty All", color = DocverseColors.CrimsonDanger)
                    }
                }
            }

            // Document + Folder list
            if (tabMode == VaultTabMode.DEVICE) {
                if (!permissionStatus.hasAllFilesAccess) {
                    DocverseGlassCard(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 6.dp),
                        highlightBorder = !permissionStatus.hasAnyReadAccess
                    ) {
                        Column(modifier = Modifier.padding(14.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = DocverseColors.ElectricBlue)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(
                                    text = if (!permissionStatus.hasAnyReadAccess) {
                                        "Allow Access to Read Mobile Files"
                                    } else {
                                        "Enable All Files Access for PDFs & Docs"
                                    },
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = "DOCVERSE can read PDFs, Documents, Downloads, Photos, Videos, and Archives directly from your mobile storage without manual import.",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                if (!permissionStatus.hasMediaAccess) {
                                    OutlinedButton(
                                        onClick = {
                                            mediaPermissionLauncher.launch(DeviceFilesScanner.requiredRuntimePermissions())
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.PermMedia, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Photos & Videos")
                                    }
                                }
                                DocverseGradientButton(
                                    onClick = {
                                        onExternalIntentLaunched()
                                        context.startActivity(DeviceFilesScanner.buildAllFilesAccessIntent(context))
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Allow All Files")
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${filteredDeviceFiles.size} file(s) visible on mobile storage",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                        TextButton(onClick = { rescanNonce++ }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(modifier = Modifier.width(4.dp))
                            Text("Rescan")
                        }
                    }
                }

                if (isScanningDevice) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    Spacer(modifier = Modifier.height(8.dp))
                }

                if (permissionStatus.hasAnyReadAccess && filteredDeviceFiles.isEmpty() && !isScanningDevice) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                modifier = Modifier.padding(24.dp),
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(Icons.Rounded.PhoneAndroid, contentDescription = null, tint = DocverseColors.ElectricBlue, modifier = Modifier.size(40.dp))
                                Spacer(modifier = Modifier.height(8.dp))
                                Text("No matching mobile files found", fontWeight = FontWeight.Bold)
                                Text(
                                    text = if (!permissionStatus.hasAllFilesAccess) {
                                        "Tap 'Allow All Files' above to index PDFs, Downloads, and Office documents across internal storage."
                                    } else {
                                        "Try clearing your search or selecting 'All Mobile'."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = colors.onSurfaceVariant
                                )
                            }
                        }
                    }
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        items(filteredDeviceFiles, key = { it.id }) { item ->
                            DeviceFileRowCard(
                                item = item,
                                onOpen = { onOpenDeviceFile(item) },
                                onProtectInVault = {
                                    scope.launch {
                                        isImporting = true
                                        vaultRepo.importDeviceItem(item, null)
                                            .onSuccess { snackbarHostState.showSnackbar("Saved copy into Vault") }
                                            .onFailure { snackbarHostState.showSnackbar("Failed: ${it.message}") }
                                        isImporting = false
                                    }
                                },
                                onQuickShare = { onQuickShareDevice(item) },
                                onDeletePermanently = { pendingDeleteDeviceFile = item }
                            )
                        }
                    }
                }
            } else if (childFolders.isEmpty() && filteredDocs.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(24.dp),
                    contentAlignment = Alignment.Center
                ) {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(
                            modifier = Modifier.padding(24.dp),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                Icons.Rounded.UploadFile,
                                contentDescription = null,
                                tint = DocverseColors.ElectricBlue,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = when (tabMode) {
                                    VaultTabMode.DEVICE -> ""
                                    VaultTabMode.LIBRARY -> "This Vault folder is empty"
                                    VaultTabMode.FAVORITES -> "No favorite documents yet"
                                    VaultTabMode.DUPLICATES -> "No duplicate files detected"
                                    VaultTabMode.TRASH -> "Recently Deleted is empty"
                                },
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (tabMode == VaultTabMode.LIBRARY) {
                                    "Tap + to add PDFs, images, or documents into your private Vault offline."
                                } else {
                                    "Files matching this filter will appear here."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(childFolders, key = { "folder_${it.id}" }) { folder ->
                        FolderRowCard(
                            folder = folder,
                            onOpen = { currentFolderId = folder.id },
                            onRename = { renamingFolder = folder },
                            onDelete = { vaultRepo.deleteFolder(folder.id) }
                        )
                    }

                    items(filteredDocs, key = { it.id }) { doc ->
                        val isSelected = doc.id in selectedDocIds
                        DocumentRowCard(
                            doc = doc,
                            isSelected = isSelected,
                            isTrashMode = tabMode == VaultTabMode.TRASH,
                            onClick = {
                                if (selectedDocIds.isNotEmpty()) {
                                    selectedDocIds = if (isSelected) selectedDocIds - doc.id else selectedDocIds + doc.id
                                } else if (!doc.isTrashed) {
                                    onOpenDocument(doc)
                                }
                            },
                            onLongClick = {
                                selectedDocIds = if (isSelected) selectedDocIds - doc.id else selectedDocIds + doc.id
                            },
                            onToggleFav = { vaultRepo.setFavorite(listOf(doc.id), !doc.isFavorite) },
                            onRename = { renamingDoc = doc },
                            onManageTags = { taggingDoc = doc },
                            onCopy = {
                                scope.launch {
                                    vaultRepo.copyDocument(doc, doc.folderId)
                                        .onSuccess { snackbarHostState.showSnackbar("Created encrypted copy") }
                                        .onFailure { snackbarHostState.showSnackbar("Copy failed: ${it.message}") }
                                }
                            },
                            onMove = { moveTargetDocs = listOf(doc) },
                            onExport = {
                                pendingExportDoc = doc
                                onExternalIntentLaunched()
                                exportPicker.launch(doc.originalFilename)
                            },
                            onTrash = { vaultRepo.moveToTrash(listOf(doc.id)) },
                            onRestore = { vaultRepo.restoreFromTrash(listOf(doc.id)) },
                            onQuickShare = { onQuickShareVault(doc) },
                            onDeleteForever = { pendingDeleteVaultDoc = doc }
                        )
                    }

                    item { Spacer(modifier = Modifier.height(76.dp)) }
                }
            }
        }
    }

    if (showCreateFolderDialog) {
        FolderNameDialog(
            title = "New Folder",
            initialName = "",
            onDismiss = { showCreateFolderDialog = false },
            onConfirm = { name ->
                vaultRepo.createFolder(name, currentFolderId)
                showCreateFolderDialog = false
            }
        )
    }

    renamingFolder?.let { folder ->
        FolderNameDialog(
            title = "Rename Folder",
            initialName = folder.name,
            onDismiss = { renamingFolder = null },
            onConfirm = { name ->
                vaultRepo.renameFolder(folder.id, name)
                renamingFolder = null
            }
        )
    }

    renamingDoc?.let { doc ->
        FolderNameDialog(
            title = "Rename Document",
            initialName = doc.title,
            onDismiss = { renamingDoc = null },
            onConfirm = { name ->
                vaultRepo.renameDocument(doc.id, name)
                renamingDoc = null
            }
        )
    }

    taggingDoc?.let { doc ->
        val freshDoc = vaultState.documents.find { it.id == doc.id } ?: doc
        TagManagerDialog(
            doc = freshDoc,
            onDismiss = { taggingDoc = null },
            onAddTag = { tag -> vaultRepo.addTag(freshDoc.id, tag) },
            onRemoveTag = { tag -> vaultRepo.removeTag(freshDoc.id, tag) }
        )
    }

    moveTargetDocs?.let { docsToMove ->
        MoveFolderDialog(
            folders = vaultState.folders,
            onDismiss = { moveTargetDocs = null },
            onSelectFolder = { targetId ->
                vaultRepo.moveDocuments(docsToMove.map { it.id }, targetId)
                moveTargetDocs = null
                selectedDocIds = emptySet()
            }
        )
    }

    pendingDeleteDeviceFile?.let { target ->
        AlertDialog(
            onDismissRequest = { pendingDeleteDeviceFile = null },
            title = { Text("Delete File Permanently?") },
            text = {
                Text("This permanently removes '${target.name}' (${AppShareHelper.formatBytes(target.sizeBytes)}) from your phone storage and cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    val fileItem = target
                    pendingDeleteDeviceFile = null
                    scope.launch {
                        when (val res = DeviceFilesScanner.deleteDeviceFilePermanently(context, fileItem)) {
                            DeleteDeviceResult.Deleted -> {
                                deviceFiles = deviceFiles.filterNot { it.id == fileItem.id }
                                snackbarHostState.showSnackbar("Deleted '${fileItem.name}' permanently")
                            }
                            is DeleteDeviceResult.RequiresConsent -> {
                                onExternalIntentLaunched()
                                deleteConsentLauncher.launch(IntentSenderRequest.Builder(res.intentSender).build())
                            }
                            is DeleteDeviceResult.Failed -> {
                                snackbarHostState.showSnackbar(res.reason)
                            }
                        }
                    }
                }) {
                    Text("Delete Forever", color = DocverseColors.CrimsonDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteDeviceFile = null }) { Text("Cancel") }
            }
        )
    }

    pendingDeleteVaultDoc?.let { targetDoc ->
        AlertDialog(
            onDismissRequest = { pendingDeleteVaultDoc = null },
            title = { Text("Delete Forever?") },
            text = {
                Text("Permanently erase '${targetDoc.originalFilename}' from Vault storage? This cannot be undone.")
            },
            confirmButton = {
                TextButton(onClick = {
                    vaultRepo.deleteForever(listOf(targetDoc))
                    pendingDeleteVaultDoc = null
                    scope.launch { snackbarHostState.showSnackbar("Permanently deleted '${targetDoc.originalFilename}'") }
                }) {
                    Text("Delete Forever", color = DocverseColors.CrimsonDanger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteVaultDoc = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun FolderRowCard(
    folder: VaultFolder,
    onOpen: () -> Unit,
    onRename: () -> Unit,
    onDelete: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }

    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onOpen)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(
                    Icons.Rounded.Folder,
                    contentDescription = null,
                    tint = DocverseColors.GlowingViolet,
                    modifier = Modifier.size(30.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = folder.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Folder Actions")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    DropdownMenuItem(text = { Text("Rename") }, onClick = { menuExpanded = false; onRename() })
                    DropdownMenuItem(text = { Text("Delete Folder") }, onClick = { menuExpanded = false; onDelete() })
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
private fun DocumentRowCard(
    doc: VaultDocument,
    isSelected: Boolean,
    isTrashMode: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onToggleFav: () -> Unit,
    onRename: () -> Unit,
    onManageTags: () -> Unit,
    onCopy: () -> Unit,
    onMove: () -> Unit,
    onExport: () -> Unit,
    onTrash: () -> Unit,
    onRestore: () -> Unit,
    onQuickShare: () -> Unit,
    onDeleteForever: () -> Unit
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme

    val typeIcon = when (doc.fileExtension) {
        "pdf" -> Icons.Rounded.PictureAsPdf
        "jpg", "jpeg", "png" -> Icons.Rounded.Image
        else -> Icons.Rounded.Description
    }
    val typeColor = when (doc.fileExtension) {
        "pdf" -> DocverseColors.ElectricBlue
        "jpg", "jpeg", "png" -> DocverseColors.CyanAccent
        else -> DocverseColors.GlowingViolet
    }

    DocverseGlassCard(
        modifier = Modifier.fillMaxWidth(),
        highlightBorder = isSelected
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else typeIcon,
                contentDescription = null,
                tint = if (isSelected) DocverseColors.EmeraldOk else typeColor,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = doc.title,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                val meta = buildString {
                    append(doc.fileExtension.uppercase().ifBlank { "FILE" })
                    append(" • ")
                    append(AppShareHelper.formatBytes(doc.sizeBytes))
                    if (doc.pageCount > 0) append(" • ${doc.pageCount}p")
                    if (doc.lastReadPage > 1) append(" (p.${doc.lastReadPage})")
                    if (doc.isPdfPasswordLocked) append(" • PDF Locked")
                    if (!doc.ocrText.isNullOrBlank()) append(" • OCR")
                    if (isTrashMode && doc.trashedAtMs != null) {
                        val elapsedDays = ((System.currentTimeMillis() - doc.trashedAtMs) / (24L * 60L * 60L * 1000L)).coerceAtLeast(0L)
                        val daysLeft = (30L - elapsedDays).coerceAtLeast(0L)
                        append(" • ${daysLeft}d left")
                    }
                }
                Text(
                    text = meta,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                if (doc.tags.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        doc.tags.take(3).forEach { tag ->
                            Text(
                                text = "#$tag",
                                style = MaterialTheme.typography.labelSmall,
                                color = DocverseColors.CyanAccent
                            )
                        }
                    }
                }
            }

            if (!isTrashMode) {
                IconButton(onClick = onToggleFav) {
                    Icon(
                        imageVector = if (doc.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Favorite",
                        tint = if (doc.isFavorite) DocverseColors.AmberWarn else colors.onSurfaceVariant
                    )
                }
            } else {
                IconButton(onClick = onRestore) {
                    Icon(
                        imageVector = Icons.Rounded.RestoreFromTrash,
                        contentDescription = "Restore Document",
                        tint = DocverseColors.EmeraldOk
                    )
                }
            }

            Box {
                IconButton(onClick = { menuExpanded = true }) {
                    Icon(Icons.Rounded.MoreVert, contentDescription = "Document Options")
                }
                DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                    if (isTrashMode) {
                        DropdownMenuItem(
                            text = { Text("Restore") },
                            leadingIcon = { Icon(Icons.Rounded.RestoreFromTrash, null) },
                            onClick = { menuExpanded = false; onRestore() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Forever") },
                            leadingIcon = { Icon(Icons.Rounded.DeleteForever, null) },
                            onClick = { menuExpanded = false; onDeleteForever() }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text("Rename") },
                            leadingIcon = { Icon(Icons.Rounded.Edit, null) },
                            onClick = { menuExpanded = false; onRename() }
                        )
                        DropdownMenuItem(
                            text = { Text("Tags") },
                            leadingIcon = { Icon(Icons.Rounded.Label, null) },
                            onClick = { menuExpanded = false; onManageTags() }
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Folder") },
                            leadingIcon = { Icon(Icons.AutoMirrored.Rounded.DriveFileMove, null) },
                            onClick = { menuExpanded = false; onMove() }
                        )
                        DropdownMenuItem(
                            text = { Text("Duplicate in Vault") },
                            leadingIcon = { Icon(Icons.Rounded.FileCopy, null) },
                            onClick = { menuExpanded = false; onCopy() }
                        )
                        DropdownMenuItem(
                            text = { Text("Quick Share") },
                            leadingIcon = { Icon(Icons.Rounded.Share, null) },
                            onClick = { menuExpanded = false; onQuickShare() }
                        )
                        DropdownMenuItem(
                            text = { Text("Export Copy") },
                            leadingIcon = { Icon(Icons.Rounded.Download, null) },
                            onClick = { menuExpanded = false; onExport() }
                        )
                        DropdownMenuItem(
                            text = { Text("Move to Recently Deleted") },
                            leadingIcon = { Icon(Icons.Rounded.Delete, null) },
                            onClick = { menuExpanded = false; onTrash() }
                        )
                        DropdownMenuItem(
                            text = { Text("Delete Forever", color = DocverseColors.CrimsonDanger) },
                            leadingIcon = { Icon(Icons.Rounded.DeleteForever, null, tint = DocverseColors.CrimsonDanger) },
                            onClick = { menuExpanded = false; onDeleteForever() }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FolderNameDialog(
    title: String,
    initialName: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var name by remember { mutableStateOf(initialName) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            DocverseGradientButton(onClick = { onConfirm(name) }, enabled = name.isNotBlank()) {
                Text("Save")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagManagerDialog(
    doc: VaultDocument,
    onDismiss: () -> Unit,
    onAddTag: (String) -> Unit,
    onRemoveTag: (String) -> Unit
) {
    var tagInput by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Tags • ${doc.title}") },
        text = {
            Column {
                OutlinedTextField(
                    value = tagInput,
                    onValueChange = { tagInput = it },
                    label = { Text("Add tag (e.g., Exam, Tax, ID)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = {
                        onAddTag(tagInput)
                        tagInput = ""
                    },
                    enabled = tagInput.isNotBlank()
                ) {
                    Text("Add Tag")
                }
                Spacer(modifier = Modifier.height(10.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    doc.tags.forEach { tag ->
                        AssistChip(
                            onClick = { onRemoveTag(tag) },
                            label = { Text("#$tag ×") }
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } }
    )
}

@Composable
private fun MoveFolderDialog(
    folders: List<VaultFolder>,
    onDismiss: () -> Unit,
    onSelectFolder: (String?) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Move to Folder") },
        text = {
            LazyColumn(modifier = Modifier.height(220.dp)) {
                item {
                    TextButton(
                        onClick = { onSelectFolder(null) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Root (Top Level)")
                    }
                }
                items(folders) { folder ->
                    TextButton(
                        onClick = { onSelectFolder(folder.id) },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(folder.name)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun DeviceFileRowCard(
    item: DeviceFileItem,
    onOpen: () -> Unit,
    onProtectInVault: () -> Unit,
    onQuickShare: () -> Unit,
    onDeletePermanently: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val icon = when (item.category) {
        DeviceFileCategory.PDF -> Icons.Rounded.PictureAsPdf
        DeviceFileCategory.PHOTOS -> Icons.Rounded.Image
        DeviceFileCategory.VIDEOS -> Icons.Rounded.VideoFile
        DeviceFileCategory.AUDIO -> Icons.Rounded.AudioFile
        DeviceFileCategory.ARCHIVES -> Icons.Rounded.FolderZip
        else -> Icons.Rounded.Description
    }
    DocverseGlassCard(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onOpen, onLongClick = onProtectInVault)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = DocverseColors.ElectricBlue,
                modifier = Modifier.size(32.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.name,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${item.folderLabel} • ${AppShareHelper.formatBytes(item.sizeBytes)} • ${item.extension.uppercase()}",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onQuickShare) {
                Icon(
                    imageVector = Icons.Rounded.Share,
                    contentDescription = "Quick Share",
                    tint = DocverseColors.CyanAccent
                )
            }
            IconButton(onClick = onProtectInVault) {
                Icon(
                    imageVector = Icons.Rounded.Shield,
                    contentDescription = "Protect Copy in Vault",
                    tint = DocverseColors.EmeraldOk
                )
            }
            IconButton(onClick = onDeletePermanently) {
                Icon(
                    imageVector = Icons.Rounded.DeleteForever,
                    contentDescription = "Delete Permanently",
                    tint = DocverseColors.CrimsonDanger
                )
            }
        }
    }
}
