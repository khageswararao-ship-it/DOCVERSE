package com.docverse.app.ui.screens

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

sealed interface QuickShareTarget {
    val filename: String
    val sizeBytes: Long

    data class Vault(val doc: VaultDocument) : QuickShareTarget {
        override val filename: String get() = doc.originalFilename
        override val sizeBytes: Long get() = doc.sizeBytes
    }

    data class Device(val item: DeviceFileItem) : QuickShareTarget {
        override val filename: String get() = item.name
        override val sizeBytes: Long get() = item.sizeBytes
    }
}

object QuickShareHelper {
    suspend fun shareViaSystemQuickShare(
        context: Context,
        vaultRepo: VaultRepository,
        target: QuickShareTarget
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val sendFile: File = when (target) {
                is QuickShareTarget.Vault -> {
                    val plain = vaultRepo.decryptForViewing(target.doc).getOrThrow()
                    val dest = File(exportDir, target.doc.originalFilename)
                    plain.inputStream().use { inp -> dest.outputStream().use { o -> inp.copyTo(o) } }
                    plain.delete()
                    dest
                }
                is QuickShareTarget.Device -> {
                    val cached = DeviceFilesScanner.copyToCacheForViewer(context, target.item).getOrThrow()
                    val dest = File(exportDir, target.item.name)
                    if (cached.absolutePath != dest.absolutePath) {
                        cached.inputStream().use { inp -> dest.outputStream().use { o -> inp.copyTo(o) } }
                    }
                    dest
                }
            }
            val mime = when (target) {
                is QuickShareTarget.Vault -> target.doc.mimeType
                is QuickShareTarget.Device -> target.item.mimeType
            }.ifBlank { "*/*" }

            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", sendFile)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Quick Share ${target.filename}")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    }

    suspend fun shareMultipleVaultDocsViaSystemQuickShare(
        context: Context,
        vaultRepo: VaultRepository,
        docs: List<VaultDocument>
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            require(docs.isNotEmpty()) { "Select at least one file" }
            val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
            val uris = ArrayList<android.net.Uri>()
            docs.forEach { doc ->
                val plain = vaultRepo.decryptForViewing(doc).getOrThrow()
                val dest = File(exportDir, doc.originalFilename)
                plain.inputStream().use { inp -> dest.outputStream().use { o -> inp.copyTo(o) } }
                plain.delete()
                uris.add(FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest))
            }
            val intent = if (uris.size == 1) {
                Intent(Intent.ACTION_SEND).apply {
                    type = docs.first().mimeType.ifBlank { "*/*" }
                    putExtra(Intent.EXTRA_STREAM, uris.first())
                }
            } else {
                Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                    type = "*/*"
                    putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
                }
            }.apply {
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            val chooser = Intent.createChooser(intent, "Quick Share ${docs.size} File(s)")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(chooser)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickShareModalSheet(
    target: QuickShareTarget,
    vaultRepo: VaultRepository,
    onExternalIntentLaunched: () -> Unit,
    onOpenConnectNearby: (VaultDocument?) -> Unit,
    onOpenConnectInternet: (VaultDocument?) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val connectDb = remember { ConnectDb(context) }
    val savedContacts = remember { connectDb.listSavedContacts() }
    var statusMsg by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = DocverseColors.CyanAccent)
                Spacer(modifier = Modifier.width(8.dp))
                Text("Quick Share", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            }
            Text(
                text = "${target.filename} • ${AppShareHelper.formatBytes(target.sizeBytes)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (savedContacts.isNotEmpty()) {
                Text("Saved Recipients", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    savedContacts.forEach { contact ->
                        FilterChip(
                            selected = false,
                            onClick = {
                                scope.launch {
                                    val vaultDoc = when (target) {
                                        is QuickShareTarget.Vault -> target.doc
                                        is QuickShareTarget.Device -> vaultRepo.importDeviceItem(target.item, null).getOrNull()
                                    }
                                    onDismiss()
                                    if (contact.lastTransport == "internet_relay") {
                                        onOpenConnectInternet(vaultDoc)
                                    } else {
                                        onOpenConnectNearby(vaultDoc)
                                    }
                                }
                            },
                            leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text(contact.displayName) }
                        )
                    }
                }
            }

            if (statusMsg != null) {
                Text(statusMsg!!, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            }

            DocverseGradientButton(
                onClick = {
                    scope.launch {
                        onExternalIntentLaunched()
                        QuickShareHelper.shareViaSystemQuickShare(context, vaultRepo, target)
                            .onSuccess { onDismiss() }
                            .onFailure { statusMsg = it.message ?: "Unable to launch Quick Share" }
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("Instant Quick Share / Bluetooth")
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val doc = when (target) {
                            is QuickShareTarget.Vault -> target.doc
                            is QuickShareTarget.Device -> vaultRepo.importDeviceItem(target.item, null).getOrNull()
                        }
                        onDismiss()
                        onOpenConnectNearby(doc)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.Bluetooth, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("DOCVERSE Nearby (Bluetooth / Wi-Fi)")
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val doc = when (target) {
                            is QuickShareTarget.Vault -> target.doc
                            is QuickShareTarget.Device -> vaultRepo.importDeviceItem(target.item, null).getOrNull()
                        }
                        onDismiss()
                        onOpenConnectInternet(doc)
                    }
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.WifiTethering, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(8.dp))
                Text("DOCVERSE Internet (5-Minute ID)")
            }
        }
    }
}
