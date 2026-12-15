package com.docverse.app.ui.screens

import android.bluetooth.BluetoothAdapter
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bluetooth
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PersonAdd
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.WifiTethering
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docverse.app.core.connect.ConnectCrypto
import com.docverse.app.core.connect.ConnectDb
import com.docverse.app.core.connect.ConnectFileItem
import com.docverse.app.core.connect.ConnectIncomingRequest
import com.docverse.app.core.connect.ConnectSessionCreated
import com.docverse.app.core.connect.DiscoveredNearbyPeer
import com.docverse.app.core.connect.InternetConnectClient
import com.docverse.app.core.connect.NearbyTransferManager
import com.docverse.app.core.connect.NearbyTransport
import com.docverse.app.core.connect.SavedConnectContact
import com.docverse.app.core.connect.TransferHistoryEntry
import com.docverse.app.core.device.DeviceFileItem
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import com.docverse.app.core.vault.VaultDocument
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.core.vault.VaultUiState
import com.google.zxing.BarcodeFormat
import com.google.zxing.MultiFormatWriter
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.security.KeyPair
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private enum class ConnectTab(val label: String) {
    RECEIVE("Receive (5-Min ID)"),
    SEND("Send"),
    NEARBY("Nearby Offline"),
    HISTORY("History")
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    vaultRepo: VaultRepository,
    vaultState: VaultUiState,
    initialQuickDoc: VaultDocument? = null,
    initialTabIndex: Int = 0,
    onQuickSeedConsumed: () -> Unit = {},
    onExternalIntentLaunched: () -> Unit
) {
    val context = LocalContext.current
    val connectDb = remember { ConnectDb(context) }
    val client = remember { InternetConnectClient() }
    val deviceName = remember { "${Build.MANUFACTURER} ${Build.MODEL}".trim() }

    var activeTab by remember { mutableStateOf(ConnectTab.entries.getOrElse(initialTabIndex) { ConnectTab.RECEIVE }) }
    var serverUrl by remember { mutableStateOf(connectDb.loadServerUrl()) }
    var serverHealthMsg by remember { mutableStateOf<String?>(null) }
    var historyList by remember { mutableStateOf(connectDb.getHistory()) }
    var savedContacts by remember { mutableStateOf(connectDb.listSavedContacts()) }
    var saveContactTarget by remember { mutableStateOf<Triple<String, String, String>?>(null) }

    // Receive State
    var receiveSession by remember { mutableStateOf<ConnectSessionCreated?>(null) }
    var receiveKeyPair by remember { mutableStateOf<KeyPair?>(null) }
    var remainingSeconds by remember { mutableIntStateOf(0) }
    var incomingReq by remember { mutableStateOf<ConnectIncomingRequest?>(null) }
    var decryptedIncomingMsg by remember { mutableStateOf("") }
    var isReceivingTransfer by remember { mutableStateOf(false) }
    var receiveProgress by remember { mutableFloatStateOf(0f) }
    var receiveStatusText by remember { mutableStateOf<String?>(null) }

    // Send State
    val selectedSendDocs = remember { mutableStateListOf<VaultDocument>() }

    LaunchedEffect(initialQuickDoc, initialTabIndex) {
        if (initialQuickDoc != null || initialTabIndex != 0) {
            activeTab = ConnectTab.entries.getOrElse(initialTabIndex) { ConnectTab.SEND }
            if (initialQuickDoc != null && selectedSendDocs.none { it.id == initialQuickDoc.id }) {
                selectedSendDocs.add(initialQuickDoc)
            }
            onQuickSeedConsumed()
        }
    }
    var showVaultFilePicker by remember { mutableStateOf(false) }
    var targetCode by remember { mutableStateOf("") }
    var optionalMsg by remember { mutableStateOf("") }
    var isSendingTransfer by remember { mutableStateOf(false) }
    var sendProgress by remember { mutableFloatStateOf(0f) }
    var sendStatusText by remember { mutableStateOf<String?>(null) }
    var cancelSendRequested by remember { mutableStateOf(false) }

    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val relayTmpDir = remember { File(context.cacheDir, "connect_tmp").apply { mkdirs() } }
    val nearbyManager = remember { NearbyTransferManager(context, vaultRepo, connectDb) }
    val nearbyState by nearbyManager.state.collectAsStateWithLifecycle()
    val selectedBroadcastPeerKeys = remember { mutableStateListOf<String>() }
    var isBroadcastingGroup by remember { mutableStateOf(false) }
    var broadcastStatusText by remember { mutableStateOf<String?>(null) }
    var manualHostPort by remember { mutableStateOf("") }
    var nearbyPermissionsOk by remember { mutableStateOf(nearbyManager.hasBluetoothPermissions()) }

    val btPermsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        nearbyPermissionsOk = nearbyManager.hasBluetoothPermissions()
    }

    val discoverableLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) { }

    DisposableEffect(Unit) {
        onDispose {
            nearbyManager.stopDiscovery()
            nearbyManager.stopWifiListener()
            nearbyManager.stopBluetoothListener()
            relayTmpDir.deleteRecursively()
        }
    }

    val qrScanner = rememberLauncherForActivityResult(ScanContract()) { result ->
        val contents = result.contents?.trim()
        if (!contents.isNullOrBlank()) {
            targetCode = contents.removePrefix("DOCVERSE:").uppercase()
        }
    }

    // Countdown + Incoming Request Poller for Receiver
    LaunchedEffect(receiveSession?.code) {
        val sess = receiveSession ?: return@LaunchedEffect
        remainingSeconds = sess.expiresInSec
        while (remainingSeconds > 0 && receiveSession?.code == sess.code && !isReceivingTransfer) {
            delay(1000L)
            remainingSeconds--
            if (remainingSeconds % 2 == 0 && incomingReq == null) {
                client.pollStatus(serverUrl, sess.code, sess.receiverSecret).onSuccess { st ->
                    if (st.status == "requested" && st.request != null) {
                        val kp = receiveKeyPair
                        val msg = if (kp != null && st.request.messageCipherB64.isNotBlank()) {
                            runCatching {
                                val sk = ConnectCrypto.deriveSharedSessionKey(kp, st.request.senderPubKeyB64, sess.code)
                                try {
                                    ConnectCrypto.decryptMessage(sk, st.request.messageCipherB64, sess.code)
                                } finally {
                                    sk.fill(0)
                                }
                            }.getOrDefault("")
                        } else ""
                        decryptedIncomingMsg = msg
                        incomingReq = st.request
                    }
                }
            }
        }
        if (remainingSeconds <= 0 && receiveSession?.code == sess.code && incomingReq == null) {
            connectDb.recordTransfer("receive", "internet_relay", "None", 0, 0L, "", "expired")
            historyList = connectDb.getHistory()
            receiveSession = null
            receiveKeyPair = null
            receiveStatusText = "5-minute ID expired cleanly."
        }
    }

    Scaffold(snackbarHost = { SnackbarHost(snackbarHostState) }) { pad ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(pad)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // Clean Connect Header (Server URL stays hidden internally)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.WifiTethering, null, tint = DocverseColors.ElectricBlue)
                Spacer(modifier = Modifier.width(8.dp))
                Text("DOCVERSE Connect", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ConnectTab.entries.forEach { tab ->
                    FilterChip(
                        selected = activeTab == tab,
                        onClick = { activeTab = tab },
                        label = { Text(tab.label) }
                    )
                }
            }

            when (activeTab) {
                ConnectTab.RECEIVE -> {
                    val sess = receiveSession
                    val req = incomingReq
                    if (sess == null) {
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text("Generate Temporary 5-Min Receive ID", fontWeight = FontWeight.Bold)
                                Text(
                                    text = "Creates a single-use ID + QR code valid for 5 minutes. You always review and Approve/Reject incoming files before anything enters your Vault.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (receiveStatusText != null) {
                                    Text(receiveStatusText!!, color = DocverseColors.CyanAccent, style = MaterialTheme.typography.bodySmall)
                                }
                                DocverseGradientButton(
                                    onClick = {
                                        scope.launch {
                                            val kp = ConnectCrypto.generateEphemeralKeyPair()
                                            val pubB64 = ConnectCrypto.encodePublicKeyB64(kp)
                                            client.createSession(serverUrl, deviceName, pubB64)
                                                .onSuccess { created ->
                                                    receiveKeyPair = kp
                                                    receiveSession = created
                                                    incomingReq = null
                                                    receiveStatusText = null
                                                }
                                                .onFailure {
                                                    snackbarHostState.showSnackbar("Cannot create ID: ${it.message}")
                                                }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Download, null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Generate 5-Min Receive ID")
                                }
                            }
                        }
                    } else if (req == null) {
                        val qrBmp = remember(sess.code) { generateQrBitmap(sess.code, 420) }
                        val mins = remainingSeconds / 60
                        val secs = remainingSeconds % 60
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                            Column(
                                modifier = Modifier.padding(20.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Text(
                                    text = String.format(Locale.US, "Expires in %02d:%02d", mins, secs),
                                    color = DocverseColors.AmberWarn,
                                    fontWeight = FontWeight.Bold
                                )
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        text = sess.code,
                                        fontSize = 28.sp,
                                        fontFamily = FontFamily.Monospace,
                                        fontWeight = FontWeight.Bold,
                                        color = DocverseColors.CyanAccent
                                    )
                                    IconButton(onClick = {
                                        clipboard.setText(AnnotatedString(sess.code))
                                        scope.launch { snackbarHostState.showSnackbar("Copied ${sess.code}") }
                                    }) { Icon(Icons.Rounded.ContentCopy, "Copy ID") }
                                }
                                if (qrBmp != null) {
                                    Box(
                                        modifier = Modifier
                                            .size(200.dp)
                                            .clip(RoundedCornerShape(16.dp))
                                            .background(Color.White)
                                            .padding(10.dp)
                                    ) {
                                        Image(
                                            bitmap = qrBmp.asImageBitmap(),
                                            contentDescription = "Connect QR",
                                            modifier = Modifier.fillMaxSize()
                                        )
                                    }
                                }
                                Text(
                                    text = "Waiting for sender to enter ${sess.code} or scan QR...",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                client.cancelSession(serverUrl, sess.code, sess.receiverSecret)
                                                connectDb.recordTransfer("receive", "internet_relay", "Cancelled", 0, 0L, "", "cancelled")
                                                historyList = connectDb.getHistory()
                                                receiveSession = null
                                                receiveKeyPair = null
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Cancel, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("Cancel ID")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            scope.launch {
                                                client.cancelSession(serverUrl, sess.code, sess.receiverSecret)
                                                val kp = ConnectCrypto.generateEphemeralKeyPair()
                                                client.createSession(serverUrl, deviceName, ConnectCrypto.encodePublicKeyB64(kp))
                                                    .onSuccess {
                                                        receiveKeyPair = kp
                                                        receiveSession = it
                                                    }
                                            }
                                        },
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(16.dp))
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text("New ID")
                                    }
                                }
                            }
                        }
                    } else {
                        // Explicit Receiver Approval Screen
                        DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                            Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Incoming Transfer Request", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                                Text("From: ${req.senderDeviceName}")
                                Text("Total Size: ${AppShareHelper.formatBytes(req.totalBytes)} (${req.files.size} file(s))")
                                if (decryptedIncomingMsg.isNotBlank()) {
                                    Text(
                                        text = "Message: \"$decryptedIncomingMsg\"",
                                        color = DocverseColors.CyanAccent,
                                        fontWeight = FontWeight.Medium
                                    )
                                }
                                req.files.forEach { f ->
                                    Text(
                                        text = "• ${f.filename} (${AppShareHelper.formatBytes(f.sizeBytes)})",
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }

                                if (isReceivingTransfer) {
                                    LinearProgressIndicator(progress = { receiveProgress }, modifier = Modifier.fillMaxWidth())
                                    if (receiveStatusText != null) Text(receiveStatusText!!, style = MaterialTheme.typography.bodySmall)
                                } else {
                                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                        OutlinedButton(
                                            onClick = {
                                                scope.launch {
                                                    client.respond(serverUrl, sess.code, sess.receiverSecret, accept = false)
                                                    connectDb.recordTransfer("receive", "internet_relay", req.senderDeviceName, req.files.size, req.totalBytes, decryptedIncomingMsg, "rejected")
                                                    historyList = connectDb.getHistory()
                                                    incomingReq = null
                                                    receiveSession = null
                                                    receiveStatusText = "Transfer rejected."
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) { Text("Reject") }

                                        DocverseGradientButton(
                                            onClick = {
                                                val kp = receiveKeyPair ?: return@DocverseGradientButton
                                                scope.launch {
                                                    isReceivingTransfer = true
                                                    receiveProgress = 0f
                                                    receiveStatusText = "Approving & waiting for encrypted upload..."
                                                    val respRes = client.respond(serverUrl, sess.code, sess.receiverSecret, accept = true)
                                                    if (respRes.isFailure) {
                                                        receiveStatusText = "Accept failed: ${respRes.exceptionOrNull()?.message}"
                                                        isReceivingTransfer = false
                                                        return@launch
                                                    }

                                                    val sessionKey = ConnectCrypto.deriveSharedSessionKey(kp, req.senderPubKeyB64, sess.code)
                                                    try {
                                                        // Poll until all files are uploaded
                                                        var uploadedFiles = emptyList<ConnectFileItem>()
                                                        for (attempt in 1..60) {
                                                            val st = client.pollStatus(serverUrl, sess.code, sess.receiverSecret).getOrNull()
                                                            val list = st?.request?.files ?: emptyList()
                                                            if (list.isNotEmpty() && list.all { it.uploaded }) {
                                                                uploadedFiles = list
                                                                break
                                                            }
                                                            receiveStatusText = "Waiting for sender upload ($attempt)..."
                                                            delay(1500L)
                                                        }

                                                        if (uploadedFiles.isEmpty()) {
                                                            throw IllegalStateException("Timed out waiting for sender upload")
                                                        }

                                                        val receivedFolderId = ensureReceivedFolder(vaultRepo, vaultState)
                                                        relayTmpDir.mkdirs()

                                                        uploadedFiles.forEachIndexed { idx, f ->
                                                            receiveStatusText = "Downloading & decrypting ${f.filename} (${idx + 1}/${uploadedFiles.size})..."
                                                            val encTmp = File(relayTmpDir, "dl_${f.fileId}.enc")
                                                            val plainTmp = File(relayTmpDir, "plain_${f.fileId}_${f.filename}")
                                                            try {
                                                                client.downloadEncryptedFile(
                                                                    serverUrl, sess.code, sess.receiverSecret, f.fileId, encTmp, f.sizeBytes
                                                                ) { p ->
                                                                    receiveProgress = (idx + p) / uploadedFiles.size.toFloat()
                                                                }.getOrThrow()

                                                                withContext(Dispatchers.IO) {
                                                                    encTmp.inputStream().buffered().use { input ->
                                                                        plainTmp.outputStream().buffered().use { out ->
                                                                            ConnectCrypto.decryptStreamWithSessionKey(sessionKey, input, out)
                                                                        }
                                                                    }
                                                                }

                                                                val actualSha = computeSha256(plainTmp)
                                                                if (f.sha256Hash.isNotBlank() && actualSha != f.sha256Hash) {
                                                                    throw SecurityException("Integrity SHA-256 mismatch on ${f.filename}")
                                                                }

                                                                vaultRepo.importLocalFile(
                                                                    file = plainTmp,
                                                                    displayFilename = f.filename,
                                                                    targetFolderId = receivedFolderId,
                                                                    auditEvent = "CONNECT_RECEIVE"
                                                                ).getOrThrow()
                                                            } finally {
                                                                encTmp.delete()
                                                                plainTmp.delete()
                                                            }
                                                        }

                                                        client.completeSession(serverUrl, sess.code, sess.receiverSecret)
                                                        connectDb.recordTransfer("receive", "internet_relay", req.senderDeviceName, uploadedFiles.size, req.totalBytes, decryptedIncomingMsg, "received")
                                                        historyList = connectDb.getHistory()
                                                        receiveSession = null
                                                        incomingReq = null
                                                        receiveStatusText = "Received ${uploadedFiles.size} encrypted file(s) into Vault!"
                                                        snackbarHostState.showSnackbar("Saved ${uploadedFiles.size} file(s) in Vault → Received!")
                                                    } catch (e: Exception) {
                                                        connectDb.recordTransfer("receive", "internet_relay", req.senderDeviceName, req.files.size, req.totalBytes, decryptedIncomingMsg, "failed")
                                                        historyList = connectDb.getHistory()
                                                        receiveStatusText = "Transfer error: ${e.message}"
                                                    } finally {
                                                        sessionKey.fill(0)
                                                        isReceivingTransfer = false
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f)
                                        ) {
                                            Icon(Icons.Rounded.CheckCircle, null, modifier = Modifier.size(16.dp))
                                            Spacer(modifier = Modifier.width(6.dp))
                                            Text("Accept")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                ConnectTab.SEND -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(onClick = { showVaultFilePicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Select Files to Send (${selectedSendDocs.size} selected)")
                            }
                            selectedSendDocs.forEach { d ->
                                Text("• ${d.originalFilename} (${AppShareHelper.formatBytes(d.sizeBytes)})", style = MaterialTheme.typography.bodySmall)
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = targetCode,
                                    onValueChange = { targetCode = it.uppercase() },
                                    label = { Text("Receiver 5-Min ID (e.g. DV-XXXXXX)") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(onClick = {
                                    onExternalIntentLaunched()
                                    val opts = ScanOptions().apply {
                                        setPrompt("Scan DOCVERSE 5-Min QR Code")
                                        setBeepEnabled(false)
                                        setOrientationLocked(true)
                                    }
                                    qrScanner.launch(opts)
                                }) {
                                    Icon(Icons.Rounded.QrCodeScanner, contentDescription = "Scan QR")
                                }
                            }

                            OutlinedTextField(
                                value = optionalMsg,
                                onValueChange = { optionalMsg = it },
                                label = { Text("Optional encrypted message (E2EE)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (isSendingTransfer) {
                                LinearProgressIndicator(progress = { sendProgress }, modifier = Modifier.fillMaxWidth())
                            }
                            if (sendStatusText != null) {
                                Text(sendStatusText!!, style = MaterialTheme.typography.bodySmall, color = DocverseColors.CyanAccent)
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                                if (isSendingTransfer) {
                                    OutlinedButton(
                                        onClick = { cancelSendRequested = true },
                                        modifier = Modifier.weight(1f)
                                    ) { Text("Cancel") }
                                }
                                DocverseGradientButton(
                                    onClick = {
                                        if (selectedSendDocs.isEmpty() || targetCode.isBlank()) return@DocverseGradientButton
                                        scope.launch {
                                            isSendingTransfer = true
                                            cancelSendRequested = false
                                            sendProgress = 0f
                                            val cleanCode = targetCode.trim().uppercase()
                                            var senderSecret = ""
                                            var sessionKey: ByteArray? = null
                                            val totalBytes = selectedSendDocs.sumOf { it.sizeBytes }

                                            try {
                                                sendStatusText = "Verifying 5-Min ID & establishing E2EE..."
                                                val (recDevName, recPubB64) = client.fetchReceiverPubKey(serverUrl, cleanCode).getOrThrow()
                                                val senderKp = ConnectCrypto.generateEphemeralKeyPair()
                                                sessionKey = ConnectCrypto.deriveSharedSessionKey(senderKp, recPubB64, cleanCode)
                                                val msgCipher = ConnectCrypto.encryptMessage(sessionKey, optionalMsg, cleanCode)

                                                val manifest = selectedSendDocs.mapIndexed { idx, d ->
                                                    ConnectFileItem(
                                                        fileId = "f_${idx}_${UUID.randomUUID().toString().take(8)}",
                                                        filename = d.originalFilename,
                                                        mimeType = d.mimeType,
                                                        sizeBytes = d.sizeBytes,
                                                        sha256Hash = d.sha256Hash
                                                    )
                                                }

                                                val submitted = client.submitRequest(
                                                    serverUrl = serverUrl,
                                                    code = cleanCode,
                                                    senderDeviceName = deviceName,
                                                    senderPubKeyB64 = ConnectCrypto.encodePublicKeyB64(senderKp),
                                                    messageCipherB64 = msgCipher,
                                                    files = manifest
                                                ).getOrThrow()
                                                senderSecret = submitted.senderSecret
                                                sendStatusText = "Waiting for $recDevName to Accept..."

                                                var accepted = false
                                                for (poll in 1..90) {
                                                    if (cancelSendRequested) {
                                                        client.cancelSession(serverUrl, cleanCode, senderSecret)
                                                        throw IllegalStateException("Cancelled by sender")
                                                    }
                                                    val st = client.pollStatus(serverUrl, cleanCode, senderSecret).getOrThrow()
                                                    if (st.status == "accepted") {
                                                        accepted = true
                                                        break
                                                    }
                                                    if (st.status == "rejected") {
                                                        connectDb.recordTransfer("send", "internet_relay", recDevName, manifest.size, totalBytes, optionalMsg, "rejected")
                                                        historyList = connectDb.getHistory()
                                                        throw IllegalStateException("Receiver rejected transfer")
                                                    }
                                                    delay(1500L)
                                                }
                                                if (!accepted) throw IllegalStateException("Receiver did not respond in time")

                                                relayTmpDir.mkdirs()
                                                selectedSendDocs.forEachIndexed { idx, doc ->
                                                    if (cancelSendRequested) {
                                                        client.cancelSession(serverUrl, cleanCode, senderSecret)
                                                        throw IllegalStateException("Cancelled by sender")
                                                    }
                                                    sendStatusText = "Encrypting & sending ${doc.originalFilename} (${idx + 1}/${selectedSendDocs.size})..."
                                                    val plainTmp = vaultRepo.decryptForViewing(doc).getOrThrow()
                                                    val encTmp = File(relayTmpDir, "up_${manifest[idx].fileId}.enc")
                                                    try {
                                                        withContext(Dispatchers.IO) {
                                                            plainTmp.inputStream().buffered().use { input ->
                                                                encTmp.outputStream().buffered().use { out ->
                                                                    ConnectCrypto.encryptStreamWithSessionKey(sessionKey, input, out)
                                                                }
                                                            }
                                                        }
                                                        client.uploadEncryptedFile(
                                                            serverUrl, cleanCode, senderSecret, manifest[idx].fileId, encTmp
                                                        ) { p ->
                                                            sendProgress = (idx + p) / selectedSendDocs.size.toFloat()
                                                        }.getOrThrow()
                                                    } finally {
                                                        plainTmp.delete()
                                                        encTmp.delete()
                                                    }
                                                }

                                                connectDb.recordTransfer("send", "internet_relay", recDevName, selectedSendDocs.size, totalBytes, optionalMsg, "delivered")
                                                historyList = connectDb.getHistory()
                                                sendStatusText = "Delivered ${selectedSendDocs.size} E2EE file(s)!"
                                                selectedSendDocs.clear()
                                                targetCode = ""
                                                optionalMsg = ""
                                            } catch (e: Exception) {
                                                connectDb.recordTransfer("send", "internet_relay", cleanCode, selectedSendDocs.size, totalBytes, optionalMsg, "failed")
                                                historyList = connectDb.getHistory()
                                                sendStatusText = "Transfer stopped: ${e.message}"
                                            } finally {
                                                sessionKey?.fill(0)
                                                isSendingTransfer = false
                                            }
                                        }
                                    },
                                    enabled = selectedSendDocs.isNotEmpty() && targetCode.isNotBlank() && !isSendingTransfer,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Send, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Send Encrypted")
                                }
                            }
                            if (selectedSendDocs.isNotEmpty()) {
                                OutlinedButton(
                                    onClick = {
                                        scope.launch {
                                            onExternalIntentLaunched()
                                            QuickShareHelper.shareMultipleVaultDocsViaSystemQuickShare(
                                                context,
                                                vaultRepo,
                                                selectedSendDocs.toList()
                                            ).onFailure {
                                                snackbarHostState.showSnackbar("Quick Share failed: ${it.message}")
                                            }
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Icon(Icons.Rounded.Bolt, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Instant Quick Share (Bluetooth / Nearby Share)")
                                }
                            }
                            if (savedContacts.isNotEmpty()) {
                                Text("Saved Contacts", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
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
                                                    snackbarHostState.showSnackbar("Selected ${contact.displayName} (${contact.peerDeviceName}) — ask for their fresh 5-min ID or switch to Nearby Bluetooth!")
                                                }
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.Person, null, modifier = Modifier.size(15.dp)) },
                                            label = { Text(contact.displayName) }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                ConnectTab.NEARBY -> {
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.Bluetooth, null, tint = DocverseColors.ElectricBlue)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Offline Nearby Sharing (No Internet)", fontWeight = FontWeight.Bold)
                            }
                            Text(
                                text = "Choose Local Wi-Fi / Hotspot (fast cross-device) or Bluetooth Direct RFCOMM (zero network needed).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )

                            if (!nearbyPermissionsOk) {
                                OutlinedButton(
                                    onClick = {
                                        onExternalIntentLaunched()
                                        btPermsLauncher.launch(nearbyManager.requiredBluetoothPermissions())
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                ) { Text("Grant Bluetooth & Nearby Permissions") }
                            }

                            Text("1. Receive Offline", fontWeight = FontWeight.SemiBold)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                OutlinedButton(
                                    onClick = {
                                        if (nearbyState.isListeningWifi) nearbyManager.stopWifiListener()
                                        else nearbyManager.startWifiListener(scope)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Wifi, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (nearbyState.isListeningWifi) "Stop Wi-Fi" else "Listen Wi-Fi")
                                }
                                OutlinedButton(
                                    onClick = {
                                        if (nearbyState.isListeningBluetooth) nearbyManager.stopBluetoothListener()
                                        else nearbyManager.startBluetoothListener(scope)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Bluetooth, null, modifier = Modifier.size(16.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (nearbyState.isListeningBluetooth) "Stop BT" else "Listen BT")
                                }
                            }
                            if (nearbyState.listeningHostPort.isNotBlank()) {
                                Text(
                                    text = "Wi-Fi Receiver Address: ${nearbyState.listeningHostPort}",
                                    color = DocverseColors.CyanAccent,
                                    fontFamily = FontFamily.Monospace,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    onExternalIntentLaunched()
                                    val i = Intent(BluetoothAdapter.ACTION_REQUEST_DISCOVERABLE).apply {
                                        putExtra(BluetoothAdapter.EXTRA_DISCOVERABLE_DURATION, 120)
                                    }
                                    discoverableLauncher.launch(i)
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Make Phone Bluetooth Discoverable (120s)") }
                        }
                    }

                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("2. Send Offline to Nearby Device", fontWeight = FontWeight.SemiBold)
                            OutlinedButton(onClick = { showVaultFilePicker = true }, modifier = Modifier.fillMaxWidth()) {
                                Text("Select Files to Send (${selectedSendDocs.size} selected)")
                            }
                            OutlinedTextField(
                                value = optionalMsg,
                                onValueChange = { optionalMsg = it },
                                label = { Text("Optional E2EE message") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                DocverseGradientButton(
                                    onClick = {
                                        if (nearbyState.isDiscovering) nearbyManager.stopDiscovery()
                                        else nearbyManager.startDiscovery()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text(if (nearbyState.isDiscovering) "Stop Scan" else "Scan Nearby (Wi-Fi & BT)")
                                }
                            }

                            if (nearbyState.isTransferring) {
                                LinearProgressIndicator(progress = { nearbyState.progress }, modifier = Modifier.fillMaxWidth())
                            }
                            if (nearbyState.statusText.isNotBlank()) {
                                Text(nearbyState.statusText, style = MaterialTheme.typography.bodySmall, color = DocverseColors.CyanAccent)
                            }

                            if (savedContacts.isNotEmpty()) {
                                Text("Saved Frequent Contacts (tap to select for broadcast)", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    savedContacts.forEach { contact ->
                                        val contactKey = if (contact.lastPeerRef.contains(":")) "manual:${contact.lastPeerRef}" else ""
                                        val isContactSelected = contactKey.isNotEmpty() && selectedBroadcastPeerKeys.contains(contactKey)
                                        FilterChip(
                                            selected = isContactSelected,
                                            onClick = {
                                                if (!nearbyState.isDiscovering) nearbyManager.startDiscovery()
                                                if (contact.lastPeerRef.contains(":")) {
                                                    manualHostPort = contact.lastPeerRef
                                                    if (isContactSelected) selectedBroadcastPeerKeys.remove(contactKey)
                                                    else selectedBroadcastPeerKeys.add(contactKey)
                                                }
                                            },
                                            leadingIcon = { Icon(Icons.Rounded.Person, null, modifier = Modifier.size(15.dp)) },
                                            label = { Text(contact.displayName) }
                                        )
                                    }
                                }
                            }

                            nearbyState.peers.forEach { peer ->
                                val peerKey = "${peer.transport.name}:${peer.id}"
                                val friendlyName = connectDb.friendlyNameForPeer(peer.name)
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween
                                ) {
                                    Checkbox(
                                        checked = selectedBroadcastPeerKeys.contains(peerKey),
                                        onCheckedChange = { checked ->
                                            if (checked) {
                                                if (!selectedBroadcastPeerKeys.contains(peerKey)) selectedBroadcastPeerKeys.add(peerKey)
                                            } else {
                                                selectedBroadcastPeerKeys.remove(peerKey)
                                            }
                                        }
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = if (friendlyName != peer.name) "$friendlyName (${peer.name})" else peer.name,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            peer.transport.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    IconButton(onClick = {
                                        val ref = if (peer.host != null && peer.port > 0) "${peer.host}:${peer.port}" else peer.bluetoothAddress.orEmpty()
                                        saveContactTarget = Triple(peer.name, peer.transport.name, ref)
                                    }) {
                                        Icon(Icons.Rounded.PersonAdd, contentDescription = "Save Contact Name")
                                    }
                                    DocverseGradientButton(
                                        onClick = {
                                            scope.launch {
                                                nearbyManager.sendToPeer(peer, selectedSendDocs.toList(), optionalMsg)
                                                    .onSuccess {
                                                        historyList = connectDb.getHistory()
                                                        selectedSendDocs.clear()
                                                        optionalMsg = ""
                                                    }
                                            }
                                        },
                                        enabled = selectedSendDocs.isNotEmpty() && !nearbyState.isTransferring && !isBroadcastingGroup
                                    ) { Text("Send") }
                                }
                            }

                            if (selectedBroadcastPeerKeys.isNotEmpty()) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    DocverseGradientButton(
                                        onClick = {
                                            scope.launch {
                                                isBroadcastingGroup = true
                                                var sentOk = 0
                                                var sentFail = 0
                                                val docs = selectedSendDocs.toList()
                                                val keysSnapshot = selectedBroadcastPeerKeys.toList()
                                                for (idx in keysSnapshot.indices) {
                                                    val key = keysSnapshot[idx]
                                                    val targetPeer = if (key.startsWith("manual:")) {
                                                        val parts = key.removePrefix("manual:").split(":")
                                                        val h = parts.getOrNull(0).orEmpty()
                                                        val p = parts.getOrNull(1)?.toIntOrNull() ?: 0
                                                        if (h.isNotBlank() && p > 0) {
                                                            DiscoveredNearbyPeer("manual_$h", h, NearbyTransport.WIFI_LOCAL, h, p)
                                                        } else null
                                                    } else {
                                                        nearbyState.peers.firstOrNull { "${it.transport.name}:${it.id}" == key }
                                                    }
                                                    if (targetPeer == null) {
                                                        sentFail++
                                                        continue
                                                    }
                                                    broadcastStatusText = "Broadcasting ${idx + 1}/${keysSnapshot.size} → ${connectDb.friendlyNameForPeer(targetPeer.name)}…"
                                                    val res = nearbyManager.sendToPeer(targetPeer, docs, optionalMsg)
                                                    if (res.isSuccess) sentOk++ else sentFail++
                                                }
                                                historyList = connectDb.getHistory()
                                                broadcastStatusText = "Group Broadcast complete: $sentOk succeeded, $sentFail failed."
                                                if (sentFail == 0 && sentOk > 0) {
                                                    selectedSendDocs.clear()
                                                    selectedBroadcastPeerKeys.clear()
                                                    optionalMsg = ""
                                                }
                                                isBroadcastingGroup = false
                                                snackbarHostState.showSnackbar(broadcastStatusText!!)
                                            }
                                        },
                                        enabled = selectedSendDocs.isNotEmpty() && !nearbyState.isTransferring && !isBroadcastingGroup,
                                        modifier = Modifier.weight(1f)
                                    ) {
                                        Text(
                                            if (isBroadcastingGroup) "Broadcasting…"
                                            else "Broadcast to ${selectedBroadcastPeerKeys.size} Device(s)"
                                        )
                                    }
                                    OutlinedButton(
                                        onClick = { selectedBroadcastPeerKeys.clear() },
                                        enabled = !isBroadcastingGroup
                                    ) { Text("Clear") }
                                }
                            }
                            if (!broadcastStatusText.isNullOrBlank()) {
                                Text(
                                    text = broadcastStatusText!!,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = DocverseColors.EmeraldOk
                                )
                            }

                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = manualHostPort,
                                    onValueChange = { manualHostPort = it },
                                    label = { Text("Manual Wi-Fi IP:Port") },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                                OutlinedButton(
                                    onClick = {
                                        val parts = manualHostPort.trim().split(":")
                                        val host = parts.getOrNull(0).orEmpty()
                                        val port = parts.getOrNull(1)?.toIntOrNull() ?: 0
                                        if (host.isNotBlank() && port > 0 && selectedSendDocs.isNotEmpty()) {
                                            val peer = DiscoveredNearbyPeer("manual_$host", host, NearbyTransport.WIFI_LOCAL, host, port)
                                            scope.launch {
                                                nearbyManager.sendToPeer(peer, selectedSendDocs.toList(), optionalMsg)
                                                historyList = connectDb.getHistory()
                                            }
                                        }
                                    },
                                    enabled = selectedSendDocs.isNotEmpty() && manualHostPort.contains(":")
                                ) { Text("Connect") }
                            }
                        }
                    }
                }

                ConnectTab.HISTORY -> {
                    val fmt = remember { SimpleDateFormat("MMM dd, HH:mm", Locale.getDefault()) }
                    DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.History, null, tint = DocverseColors.CyanAccent)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Transfer History (${historyList.size})", fontWeight = FontWeight.Bold)
                            }
                            if (historyList.isEmpty()) {
                                Text("No transfers yet.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            } else {
                                historyList.forEach { item: TransferHistoryEntry ->
                                    val friendly = connectDb.friendlyNameForPeer(item.peerDeviceName)
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(vertical = 4.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = "${item.direction.uppercase()} • ${item.status.uppercase()} • $friendly",
                                                fontWeight = FontWeight.SemiBold,
                                                style = MaterialTheme.typography.bodySmall,
                                                color = when (item.status) {
                                                    "delivered", "received" -> DocverseColors.EmeraldOk
                                                    "rejected", "failed" -> DocverseColors.CrimsonDanger
                                                    else -> DocverseColors.AmberWarn
                                                }
                                            )
                                            Text(
                                                text = "${item.fileCount} file(s) • ${AppShareHelper.formatBytes(item.totalBytes)} • ${fmt.format(Date(item.createdAtMs))}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        IconButton(onClick = {
                                            saveContactTarget = Triple(item.peerDeviceName, item.transport, "")
                                        }) {
                                            Icon(Icons.Rounded.PersonAdd, contentDescription = "Save Recipient Name")
                                        }
                                    }
                                }
                                if (savedContacts.isNotEmpty()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text("Saved Contacts (${savedContacts.size})", fontWeight = FontWeight.Bold)
                                    savedContacts.forEach { contact ->
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.SpaceBetween
                                        ) {
                                            Text("${contact.displayName} (${contact.peerDeviceName})", style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                                            IconButton(onClick = {
                                                connectDb.deleteSavedContact(contact.id)
                                                savedContacts = connectDb.listSavedContacts()
                                            }) {
                                                Icon(Icons.Rounded.Delete, contentDescription = "Remove Contact", modifier = Modifier.size(16.dp))
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showVaultFilePicker) {
        val activeFiles = vaultState.documents.filter { !it.isTrashed }
        var pickerMobileTab by remember { mutableStateOf(true) }
        var mobileFiles by remember { mutableStateOf<List<DeviceFileItem>>(emptyList()) }
        var loadingMobile by remember { mutableStateOf(true) }

        LaunchedEffect(Unit) {
            loadingMobile = true
            mobileFiles = DeviceFilesScanner.scanDeviceFiles(context, maxItems = 400)
            loadingMobile = false
        }

        ModalBottomSheet(onDismissRequest = { showVaultFilePicker = false }) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("Select Files to Send", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = pickerMobileTab,
                        onClick = { pickerMobileTab = true },
                        label = { Text("All Mobile (${mobileFiles.size})") }
                    )
                    FilterChip(
                        selected = !pickerMobileTab,
                        onClick = { pickerMobileTab = false },
                        label = { Text("Vault (${activeFiles.size})") }
                    )
                }
                Spacer(modifier = Modifier.height(8.dp))
                if (pickerMobileTab) {
                    if (loadingMobile) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                    } else if (mobileFiles.isEmpty()) {
                        Text(
                            "No mobile files visible. Allow Storage access in Vault -> All Mobile.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        LazyColumn(modifier = Modifier.height(300.dp)) {
                            items(mobileFiles, key = { it.id }) { item ->
                                val alreadyAdded = selectedSendDocs.any { it.originalFilename == item.name && it.sizeBytes == item.sizeBytes }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable {
                                            if (!alreadyAdded) {
                                                scope.launch {
                                                    vaultRepo.importDeviceItem(item, null).onSuccess { doc ->
                                                        if (selectedSendDocs.none { it.id == doc.id }) {
                                                            selectedSendDocs.add(doc)
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        .padding(vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Checkbox(checked = alreadyAdded, onCheckedChange = null)
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("${item.name} (${AppShareHelper.formatBytes(item.sizeBytes)})", modifier = Modifier.weight(1f))
                                }
                            }
                        }
                    }
                } else {
                    LazyColumn(modifier = Modifier.height(300.dp)) {
                        items(activeFiles, key = { it.id }) { doc ->
                            val checked = selectedSendDocs.any { it.id == doc.id }
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        if (checked) selectedSendDocs.removeAll { it.id == doc.id }
                                        else selectedSendDocs.add(doc)
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = checked, onCheckedChange = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("${doc.originalFilename} (${AppShareHelper.formatBytes(doc.sizeBytes)})", modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
                DocverseGradientButton(onClick = { showVaultFilePicker = false }, modifier = Modifier.fillMaxWidth()) {
                    Text("Done (${selectedSendDocs.size} selected)")
                }
            }
        }
    }

    nearbyState.pendingApproval?.let { pending ->
        AlertDialog(
            onDismissRequest = { nearbyManager.respondToPendingApproval(false) },
            title = { Text("Accept Nearby Transfer?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("From: ${pending.senderDeviceName}", fontWeight = FontWeight.Bold)
                    Text("Via: ${pending.transport.label}", style = MaterialTheme.typography.bodySmall)
                    Text("Total Size: ${AppShareHelper.formatBytes(pending.totalBytes)} (${pending.files.size} file(s))")
                    if (pending.messageText.isNotBlank()) {
                        Text("Message: \"${pending.messageText}\"", color = DocverseColors.CyanAccent)
                    }
                    pending.files.forEach { f ->
                        Text("• ${f.filename} (${AppShareHelper.formatBytes(f.sizeBytes)})", style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                DocverseGradientButton(onClick = {
                    nearbyManager.respondToPendingApproval(true)
                    historyList = connectDb.getHistory()
                }) { Text("Accept") }
            },
            dismissButton = {
                OutlinedButton(onClick = {
                    nearbyManager.respondToPendingApproval(false)
                    historyList = connectDb.getHistory()
                }) { Text("Reject") }
            }
        )
    }

    saveContactTarget?.let { (rawPeer, transport, ref) ->
        var nickname by remember { mutableStateOf(connectDb.friendlyNameForPeer(rawPeer)) }
        AlertDialog(
            onDismissRequest = { saveContactTarget = null },
            title = { Text("Save Recipient Name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Save a friendly name for '$rawPeer' so future Quick Share & Connect transfers show their name.", style = MaterialTheme.typography.bodySmall)
                    OutlinedTextField(
                        value = nickname,
                        onValueChange = { nickname = it },
                        label = { Text("Person's Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                DocverseGradientButton(onClick = {
                    connectDb.saveOrUpdateContact(nickname, rawPeer, transport, ref)
                    savedContacts = connectDb.listSavedContacts()
                    saveContactTarget = null
                    scope.launch { snackbarHostState.showSnackbar("Saved contact: $nickname") }
                }) { Text("Save Contact") }
            },
            dismissButton = {
                OutlinedButton(onClick = { saveContactTarget = null }) { Text("Cancel") }
            }
        )
    }
}

private fun generateQrBitmap(content: String, sizePx: Int): Bitmap? = runCatching {
    val matrix = MultiFormatWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx)
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.RGB_565)
    for (x in 0 until sizePx) {
        for (y in 0 until sizePx) {
            bmp.setPixel(x, y, if (matrix.get(x, y)) AndroidColor.BLACK else AndroidColor.WHITE)
        }
    }
    bmp
}.getOrNull()

private fun ensureReceivedFolder(vaultRepo: VaultRepository, vaultState: VaultUiState): String? {
    val existing = vaultState.folders.firstOrNull { it.parentId == null && it.name.equals("Received", ignoreCase = true) }
    if (existing != null) return existing.id
    vaultRepo.createFolder("Received", null)
    return vaultRepo.state.value.folders.firstOrNull { it.parentId == null && it.name.equals("Received", ignoreCase = true) }?.id
}

private suspend fun computeSha256(file: File): String = withContext(Dispatchers.IO) {
    val digest = MessageDigest.getInstance("SHA-256")
    file.inputStream().buffered().use { input ->
        val buf = ByteArray(64 * 1024)
        while (true) {
            val n = input.read(buf)
            if (n <= 0) break
            digest.update(buf, 0, n)
        }
    }
    digest.digest().joinToString("") { "%02x".format(it) }
}
