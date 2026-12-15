package com.docverse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.AutoAwesomeMosaic
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Groups
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.docverse.app.BuildConfig
import com.docverse.app.R
import com.docverse.app.core.security.AppLockUiState
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.update.AvailableAppUpdate
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultUiState

@Composable
fun HomeScreen(
    lockState: AppLockUiState,
    vaultState: VaultUiState,
    onNavigate: (DocverseRoute) -> Unit,
    onOpenDocument: (VaultDocument) -> Unit,
    onLockNow: () -> Unit,
    onOpenAllMobileFiles: () -> Unit,
    onOpenRecentlyDeleted: () -> Unit,
    onOpenBackupSync: () -> Unit,
    onOpenInsights: () -> Unit,
    onOpenAutomation: () -> Unit,
    onQuickShareVault: (VaultDocument) -> Unit = {},
    onShareApk: () -> Unit,
    latestUpdate: AvailableAppUpdate? = null,
    isCheckingUpdate: Boolean = false,
    onOpenVersionUpdateDialog: () -> Unit = {}
) {
    val colors = MaterialTheme.colorScheme
    val (freeBytes, totalBytes) = remember { AppShareHelper.getDeviceFreeSpaceSummary() }
    val usedBytes = (totalBytes - freeBytes).coerceAtLeast(0L)
    val usedRatio = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
    val activeDocs = remember(vaultState.documents) { vaultState.documents.filter { !it.isTrashed } }
    val trashedCount = remember(vaultState.documents) { vaultState.documents.count { it.isTrashed } }
    val recentDocs = remember(activeDocs) {
        activeDocs.sortedByDescending { it.lastOpenedAtMs ?: it.updatedAtMs }.take(4)
    }
    val favoriteDocs = remember(activeDocs) { activeDocs.filter { it.isFavorite }.take(4) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // Brand Hero Banner
        DocverseGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlightBorder = true
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(
                            painter = painterResource(R.drawable.docverse_icon),
                            contentDescription = "DOCVERSE Icon",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(12.dp))
                        )
                        Spacer(modifier = Modifier.width(12.dp))
                        Column {
                            Text(
                                text = "DOCVERSE",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (lockState.userName.isNotBlank()) {
                                    "Welcome, ${lockState.userName}"
                                } else {
                                    "Your Documents. Your Space. Your Control."
                                },
                                style = MaterialTheme.typography.labelMedium,
                                color = DocverseColors.CyanAccent
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onLockNow,
                        shape = RoundedCornerShape(12.dp)
                    ) {
                        Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Lock")
                    }
                }
            }
        }

        // App Version Details & One-Tap Auto-Updater Card
        DocverseGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlightBorder = latestUpdate != null
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                        Icon(
                            imageVector = Icons.Rounded.SystemUpdate,
                            contentDescription = null,
                            tint = if (latestUpdate != null) DocverseColors.EmeraldOk else DocverseColors.ElectricBlue
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Column {
                            Text(
                                text = if (latestUpdate != null) {
                                    "Update Ready: v${latestUpdate.versionName}"
                                } else {
                                    "DOCVERSE v${BuildConfig.VERSION_NAME}"
                                },
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = if (latestUpdate != null) {
                                    latestUpdate.releaseNotes.ifBlank { "Tap below to install the latest version automatically." }
                                } else {
                                    "Build ${BuildConfig.VERSION_CODE} • Check & install updates online"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                    }
                }
                if (latestUpdate != null) {
                    DocverseGradientButton(
                        onClick = onOpenVersionUpdateDialog,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Update Now to v${latestUpdate.versionName}")
                    }
                } else {
                    OutlinedButton(
                        onClick = onOpenVersionUpdateDialog,
                        enabled = !isCheckingUpdate,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(if (isCheckingUpdate) "Checking Version…" else "Version Details & Check Updates")
                    }
                }
            }
        }

        // Vault & Free Storage Button Card
        DocverseGlassCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onNavigate(DocverseRoute.VAULT) },
            highlightBorder = true
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.Storage, contentDescription = null, tint = DocverseColors.ElectricBlue)
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Vault & Free", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = "Open Vault",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = DocverseColors.ElectricBlue
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Open Vault",
                            tint = DocverseColors.ElectricBlue,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "${activeDocs.size} docs • ${AppShareHelper.formatBytes(vaultState.totalEncryptedBytes)} stored • ${AppShareHelper.formatBytes(freeBytes)} free on device",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { usedRatio },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(4.dp))
                )
            }
        }

        // Recent & Favorite Documents
        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Recent Documents", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    TextButton(onClick = { onNavigate(DocverseRoute.VAULT) }) {
                        Text("Open Vault")
                    }
                }
                if (recentDocs.isEmpty()) {
                    Text(
                        text = "No documents stored yet. Open Vault and tap + to import PDFs offline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant
                    )
                } else {
                    recentDocs.forEach { doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDocument(doc) }
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(doc.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(
                                text = if (doc.pageCount > 0) "p.${doc.lastReadPage}/${doc.pageCount}" else doc.fileExtension.uppercase(),
                                style = MaterialTheme.typography.labelSmall,
                                color = DocverseColors.CyanAccent
                            )
                            IconButton(onClick = { onQuickShareVault(doc) }) {
                                Icon(Icons.Rounded.Bolt, contentDescription = "Quick Share", tint = DocverseColors.CyanAccent, modifier = Modifier.size(18.dp))
                            }
                        }
                    }
                }
            }
        }

        if (favoriteDocs.isNotEmpty()) {
            DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("Favorites", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Spacer(modifier = Modifier.height(6.dp))
                    favoriteDocs.forEach { doc ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenDocument(doc) }
                                .padding(vertical = 6.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(doc.title, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                            Text(AppShareHelper.formatBytes(doc.sizeBytes), style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
                        }
                    }
                }
            }
        }

        // Navigation Quick Access
        Text(
            text = "Ecosystem Modules",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModuleShortcutCard(
                title = "Vault",
                status = "Active • ${activeDocs.size} Files",
                icon = Icons.Rounded.Folder,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(DocverseRoute.VAULT) }
            )
            ModuleShortcutCard(
                title = "Studio",
                status = "Active • 5 Tools",
                icon = Icons.Rounded.AutoAwesomeMosaic,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(DocverseRoute.STUDIO) }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModuleShortcutCard(
                title = "Connect",
                status = "Active • ID, QR, BT",
                icon = Icons.Rounded.WifiTethering,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(DocverseRoute.CONNECT) }
            )
            ModuleShortcutCard(
                title = "Schedule",
                status = "Active • Timers & Lock",
                icon = Icons.Rounded.Schedule,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(DocverseRoute.SCHEDULE) }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModuleShortcutCard(
                title = "All Mobile",
                status = "Browse Entire Phone",
                icon = Icons.Rounded.PhoneAndroid,
                modifier = Modifier.weight(1f),
                onClick = onOpenAllMobileFiles
            )
            ModuleShortcutCard(
                title = "Workspace",
                status = "Shared Folders & Roles",
                icon = Icons.Rounded.Groups,
                modifier = Modifier.weight(1f),
                onClick = { onNavigate(DocverseRoute.WORKSPACE) }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModuleShortcutCard(
                title = "Backup & Sync",
                status = ".pdfvault & Folders",
                icon = Icons.Rounded.Backup,
                modifier = Modifier.weight(1f),
                onClick = onOpenBackupSync
            )
            ModuleShortcutCard(
                title = "Recently Deleted",
                status = "$trashedCount items • 30d",
                icon = Icons.Rounded.DeleteOutline,
                modifier = Modifier.weight(1f),
                onClick = onOpenRecentlyDeleted
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            ModuleShortcutCard(
                title = "Insights",
                status = "Storage, Files & Activity",
                icon = Icons.Rounded.Analytics,
                modifier = Modifier.weight(1f),
                onClick = onOpenInsights
            )
            ModuleShortcutCard(
                title = "Automation",
                status = "Rules, Sort & Cleanup",
                icon = Icons.Rounded.AutoFixHigh,
                modifier = Modifier.weight(1f),
                onClick = onOpenAutomation
            )
        }

        // Share DOCVERSE Offline Card (Bottom of Home)
        DocverseGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlightBorder = true
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Share DOCVERSE With Anyone",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = "Send this app's offline .apk installer directly via Bluetooth, Nearby Share, or WhatsApp—free for everyone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                DocverseGradientButton(
                    onClick = onShareApk,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share DOCVERSE App (.apk)")
                }
            }
        }
    }
}

@Composable
private fun ModuleShortcutCard(
    title: String,
    status: String,
    icon: ImageVector,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    DocverseGlassCard(modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp)
        ) {
            Icon(icon, contentDescription = null, tint = DocverseColors.ElectricBlue)
            Spacer(modifier = Modifier.height(8.dp))
            Text(title, fontWeight = FontWeight.Bold)
            Text(
                text = status,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = onClick,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp)
            ) {
                Text("Open")
            }
        }
    }
}
