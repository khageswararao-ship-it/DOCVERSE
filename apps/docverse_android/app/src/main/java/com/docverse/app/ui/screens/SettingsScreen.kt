package com.docverse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Analytics
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Password
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.docverse.app.BuildConfig
import com.docverse.app.R
import com.docverse.app.core.security.AppLockUiState
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    lockState: AppLockUiState,
    trashedCount: Int,
    onToggleTheme: (Boolean) -> Unit,
    onChangeLockDelay: (Int) -> Unit,
    onToggleBiometrics: (Boolean) -> Unit,
    onChangePassword: (String, String) -> Boolean,
    onRegenerateRecoveryKey: () -> String?,
    onLockNow: () -> Unit,
    onOpenBackupSync: () -> Unit,
    onOpenRecentlyDeleted: () -> Unit,
    onOpenInsightsAndAutomation: () -> Unit,
    onSubmitFriendReceipt: (String) -> Result<Int>,
    onUpdateUserName: (String) -> Result<Unit>,
    onShareApk: () -> Unit,
    isCheckingUpdate: Boolean = false,
    onCheckForUpdates: () -> Unit = {}
) {
    var showChangePwdDialog by remember { mutableStateOf(false) }
    var showVerifyReceiptDialog by remember { mutableStateOf(false) }
    var showEditNameDialog by remember { mutableStateOf(false) }
    var profileFeedback by remember { mutableStateOf<String?>(null) }
    var rotatedRecoveryKey by remember { mutableStateOf<String?>(null) }

    val colors = MaterialTheme.colorScheme
    val clipboard = LocalClipboardManager.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text(
            text = "Settings & Security",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )

        // Appearance
        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.DarkMode, contentDescription = null, tint = DocverseColors.ElectricBlue)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Graphite Dark Theme", fontWeight = FontWeight.SemiBold)
                        Text(
                            text = if (lockState.isDarkTheme) "Dark Graphite active" else "Clean Light Mode active",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                }
                Switch(
                    checked = lockState.isDarkTheme,
                    onCheckedChange = onToggleTheme
                )
            }
        }

        // Profile Name & 5-Friend Share Unlock
        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Rounded.Person, contentDescription = null, tint = DocverseColors.ElectricBlue)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Account Name & Referral Unlock", fontWeight = FontWeight.Bold)
                }
                Text(
                    text = "Registered Name: ${lockState.userName.ifBlank { "Not set" }}",
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = if (lockState.canEditUserName) {
                        "Unlocked (${lockState.verifiedReferralCount}/5 friends joined)! You can now edit your display name anytime."
                    } else {
                        "Share DOCVERSE with 5 friends who accept all rules & log in to unlock editing your name (${lockState.verifiedReferralCount}/5 verified)."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { (lockState.verifiedReferralCount / 5f).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Your Code: ${lockState.ownReferralCode}",
                        style = MaterialTheme.typography.labelMedium,
                        fontFamily = FontFamily.Monospace,
                        color = DocverseColors.CyanAccent
                    )
                    IconButton(onClick = {
                        clipboard.setText(AnnotatedString(lockState.ownReferralCode))
                        profileFeedback = "Copied your check-in code!"
                    }) {
                        Icon(Icons.Rounded.ContentCopy, contentDescription = "Copy Code", modifier = Modifier.size(18.dp))
                    }
                }
                if (profileFeedback != null) {
                    Text(profileFeedback!!, style = MaterialTheme.typography.bodySmall, color = DocverseColors.ElectricBlue)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = { showVerifyReceiptDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("Add Friend Code")
                    }
                    OutlinedButton(
                        onClick = { showEditNameDialog = true },
                        enabled = lockState.canEditUserName,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(if (lockState.canEditUserName) "Edit Name" else "Locked (${lockState.verifiedReferralCount}/5)")
                    }
                }
            }
        }

        // Security & Auto-Lock
        DocverseGlassCard(modifier = Modifier.fillMaxWidth(), highlightBorder = true) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text("App Lock & Privacy", fontWeight = FontWeight.Bold)
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Lock automatically when leaving DOCVERSE:",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(8.dp))

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(-1 to "Off", 0 to "Immediate", 15 to "15s", 30 to "30s", 60 to "1m").forEach { (sec, label) ->
                        FilterChip(
                            selected = lockState.lockDelaySeconds == sec,
                            onClick = { onChangeLockDelay(sec) },
                            label = { Text(label) }
                        )
                    }
                }

                if (lockState.isBiometricHardwareAvailable) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.Fingerprint, contentDescription = null, tint = DocverseColors.GlowingViolet)
                            Spacer(modifier = Modifier.width(10.dp))
                            Text("Fingerprint / Biometric Unlock")
                        }
                        Switch(
                            checked = lockState.biometricEnabled,
                            onCheckedChange = onToggleBiometrics
                        )
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { showChangePwdDialog = true },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Password, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Password")
                    }
                    OutlinedButton(
                        onClick = { rotatedRecoveryKey = onRegenerateRecoveryKey() },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("New Key")
                    }
                }

                Spacer(modifier = Modifier.height(10.dp))
                OutlinedButton(
                    onClick = onLockNow,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Lock, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Lock Now")
                }
            }
        }

        // Backup, Sync & Recently Deleted
        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Text(
                    text = "Backup, Sync & Recovery",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Export password-encrypted .pdfvault archives, configure optional folder sync, or restore Recently Deleted documents within 30 days.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                DocverseGradientButton(
                    onClick = onOpenBackupSync,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Backup, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Backup, .pdfvault & Sync")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenRecentlyDeleted,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Recently Deleted ($trashedCount)")
                }
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedButton(
                    onClick = onOpenInsightsAndAutomation,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Analytics, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Private Insights & Automation")
                }
            }
        }

        // About & Share DOCVERSE
        DocverseGlassCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp)) {
                Image(
                    painter = painterResource(R.drawable.docverse_banner),
                    contentDescription = "DOCVERSE Banner",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(120.dp)
                        .clip(RoundedCornerShape(14.dp))
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text("DOCVERSE v${BuildConfig.VERSION_NAME}", fontWeight = FontWeight.Bold)
                Text(
                    text = "Free, ad-free private document workspace & file manager. Share the offline installer directly with anyone.",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedButton(
                    onClick = onCheckForUpdates,
                    enabled = !isCheckingUpdate,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.SystemUpdate, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (isCheckingUpdate) "Checking for Updates…" else "Check for Updates (OTA)")
                }
                Spacer(modifier = Modifier.height(8.dp))
                DocverseGradientButton(
                    onClick = onShareApk,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Share DOCVERSE (.apk)")
                }
            }
        }
    }

    if (showChangePwdDialog) {
        ChangePasswordDialog(
            onDismiss = { showChangePwdDialog = false },
            onSubmit = { curr, next ->
                val ok = onChangePassword(curr, next)
                if (ok) showChangePwdDialog = false
                ok
            }
        )
    }

    if (rotatedRecoveryKey != null) {
        AlertDialog(
            onDismissRequest = { rotatedRecoveryKey = null },
            title = { Text("New Recovery Key Generated") },
            text = {
                Column {
                    Text(
                        text = "Your old Recovery Key no longer works. Save this new key offline:",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = rotatedRecoveryKey!!,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.Bold,
                        color = DocverseColors.CyanAccent
                    )
                }
            },
            confirmButton = {
                DocverseGradientButton(onClick = {
                    clipboard.setText(AnnotatedString(rotatedRecoveryKey!!))
                    rotatedRecoveryKey = null
                }) {
                    Text("Copy & Close")
                }
            }
        )
    }

    if (showVerifyReceiptDialog) {
        var codeInput by remember { mutableStateOf("") }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showVerifyReceiptDialog = false },
            title = { Text("Verify Friend's Login Receipt") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = "Ask a friend who installed DOCVERSE from you and accepted the rules & logged in to copy their Check-In Code from Settings.",
                        style = MaterialTheme.typography.bodySmall
                    )
                    OutlinedTextField(
                        value = codeInput,
                        onValueChange = { codeInput = it; err = null },
                        label = { Text("DOCVERSE-JOIN-XXXXXXXX-XXXX") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) {
                        Text(err!!, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onSubmitFriendReceipt(codeInput)
                        .onSuccess { count ->
                            profileFeedback = "Verified! Progress: $count/5"
                            showVerifyReceiptDialog = false
                        }
                        .onFailure { e ->
                            err = e.message ?: "Invalid receipt code"
                        }
                }) { Text("Verify") }
            },
            dismissButton = {
                TextButton(onClick = { showVerifyReceiptDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showEditNameDialog) {
        var newName by remember { mutableStateOf(lockState.userName) }
        var err by remember { mutableStateOf<String?>(null) }
        AlertDialog(
            onDismissRequest = { showEditNameDialog = false },
            title = { Text("Edit Your Display Name") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = newName,
                        onValueChange = { newName = it; err = null },
                        label = { Text("New Full Name") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (err != null) {
                        Text(err!!, color = colors.error, style = MaterialTheme.typography.bodySmall)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    onUpdateUserName(newName)
                        .onSuccess {
                            profileFeedback = "Updated display name!"
                            showEditNameDialog = false
                        }
                        .onFailure { e -> err = e.message }
                }) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { showEditNameDialog = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ChangePasswordDialog(
    onDismiss: () -> Unit,
    onSubmit: (String, String) -> Boolean
) {
    var current by remember { mutableStateOf("") }
    var next by remember { mutableStateOf("") }
    var err by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Change Vault Password") },
        text = {
            Column {
                OutlinedTextField(
                    value = current,
                    onValueChange = { current = it; err = null },
                    label = { Text("Current Password") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = next,
                    onValueChange = { next = it; err = null },
                    label = { Text("New Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (err != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(err!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            DocverseGradientButton(onClick = {
                if (next.length < 6) {
                    err = "New password must be at least 6 characters."
                } else if (!onSubmit(current, next)) {
                    err = "Current password is incorrect."
                }
            }) {
                Text("Update")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
