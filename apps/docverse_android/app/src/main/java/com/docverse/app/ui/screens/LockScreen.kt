package com.docverse.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import com.docverse.app.R
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import kotlinx.coroutines.delay

@Composable
fun LockScreen(
    biometricEnabled: Boolean,
    failedAttempts: Int,
    lockoutUntilMs: Long = 0L,
    onUnlockPassword: (String) -> Boolean,
    onPromptBiometrics: () -> Unit,
    onRecoverWithKey: (recoveryKey: String, newPassword: String) -> Boolean
) {
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var showRecoveryDialog by remember { mutableStateOf(false) }
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }

    val remainingLockSec = ((lockoutUntilMs - nowMs + 999L) / 1000L).coerceAtLeast(0L)
    LaunchedEffect(lockoutUntilMs) {
        while (System.currentTimeMillis() < lockoutUntilMs) {
            nowMs = System.currentTimeMillis()
            delay(500L)
        }
        nowMs = System.currentTimeMillis()
    }

    val colors = MaterialTheme.colorScheme

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Image(
            painter = painterResource(R.drawable.docverse_icon),
            contentDescription = "DOCVERSE Emblem",
            modifier = Modifier
                .size(104.dp)
                .clip(RoundedCornerShape(24.dp))
        )
        Spacer(modifier = Modifier.height(14.dp))
        Text(
            text = "DOCVERSE Locked",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold
        )
        Text(
            text = "Enter your Vault password to unlock your documents",
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(22.dp))

        DocverseGlassCard(
            modifier = Modifier.fillMaxWidth(),
            highlightBorder = true
        ) {
            Column(modifier = Modifier.padding(20.dp)) {
                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        errorMsg = null
                    },
                    label = { Text("Vault Password / PIN") },
                    singleLine = true,
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(onClick = { showPassword = !showPassword }) {
                            Icon(
                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                contentDescription = "Toggle visibility"
                            )
                        }
                    },
                    modifier = Modifier.fillMaxWidth()
                )

                if (remainingLockSec > 0L) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Too many attempts. Wait ${remainingLockSec}s before trying again.",
                        color = colors.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (errorMsg != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = errorMsg!!,
                        color = colors.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                } else if (failedAttempts > 0) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = "Wrong attempts: $failedAttempts",
                        color = DocverseColors.AmberWarn,
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))
                DocverseGradientButton(
                    onClick = {
                        if (!onUnlockPassword(password)) {
                            errorMsg = "Incorrect password. Please try again."
                        } else {
                            password = ""
                        }
                    },
                    enabled = password.isNotEmpty() && remainingLockSec == 0L,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.LockOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(if (remainingLockSec > 0L) "Locked (${remainingLockSec}s)" else "Unlock Vault", fontWeight = FontWeight.SemiBold)
                }

                if (biometricEnabled) {
                    Spacer(modifier = Modifier.height(10.dp))
                    OutlinedButton(
                        onClick = onPromptBiometrics,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            Icons.Rounded.Fingerprint,
                            contentDescription = null,
                            tint = DocverseColors.GlowingViolet
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Unlock with Biometrics")
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))
        TextButton(onClick = { showRecoveryDialog = true }) {
            Icon(Icons.Rounded.Key, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(modifier = Modifier.width(6.dp))
            Text("Forgot Password? Restore with Recovery Key")
        }
    }

    if (showRecoveryDialog) {
        RecoveryDialog(
            onDismiss = { showRecoveryDialog = false },
            onRecover = { recKey, newPwd ->
                val ok = onRecoverWithKey(recKey, newPwd)
                if (ok) showRecoveryDialog = false
                ok
            }
        )
    }
}

@Composable
private fun RecoveryDialog(
    onDismiss: () -> Unit,
    onRecover: (String, String) -> Boolean
) {
    var recKey by remember { mutableStateOf("") }
    var newPwd by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Restore Vault Access") },
        text = {
            Column {
                Text(
                    text = "Enter your saved Recovery Key and set a new Vault password.",
                    style = MaterialTheme.typography.bodySmall
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = recKey,
                    onValueChange = {
                        recKey = it
                        error = null
                    },
                    label = { Text("Recovery Key (XXXX-XXXX-...)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = newPwd,
                    onValueChange = {
                        newPwd = it
                        error = null
                    },
                    label = { Text("New Password (min 6 chars)") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                if (error != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(error!!, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                }
            }
        },
        confirmButton = {
            DocverseGradientButton(
                onClick = {
                    if (newPwd.length < 6) {
                        error = "New password must be at least 6 characters."
                    } else if (!onRecover(recKey, newPwd)) {
                        error = "Invalid Recovery Key."
                    }
                }
            ) {
                Text("Restore & Unlock")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
