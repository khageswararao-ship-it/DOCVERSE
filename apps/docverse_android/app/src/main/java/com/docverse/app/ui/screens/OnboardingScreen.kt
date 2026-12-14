package com.docverse.app.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.docverse.app.R
import com.docverse.app.core.device.DeviceFilesScanner
import com.docverse.app.core.security.OnboardingPolicy
import com.docverse.app.core.share.AppShareHelper
import com.docverse.app.core.theme.DocverseColors
import com.docverse.app.core.theme.DocverseGlassCard
import com.docverse.app.core.theme.DocverseGradientButton
import kotlinx.coroutines.launch

@Composable
fun OnboardingScreen(
    isBiometricAvailable: Boolean,
    profileUpgradeOnly: Boolean = false,
    onCreateVault: (userName: String, password: String, enableBiometrics: Boolean) -> String,
    onSaveUpgradeProfile: (userName: String) -> Unit = { _ -> },
    onExportLaunched: () -> Unit,
    onFinished: () -> Unit
) {
    var step by remember { mutableIntStateOf(0) }
    var userName by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirmPassword by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }
    var enableBio by remember { mutableStateOf(isBiometricAvailable) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var generatedRecoveryKey by remember { mutableStateOf<String?>(null) }
    var recoverySavedConfirmed by remember { mutableStateOf(false) }
    var copiedFeedback by remember { mutableStateOf(false) }
    var agreedChecked by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val colors = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        AnimatedContent(targetState = step, label = "onboarding_step") { currentStep ->
            when (currentStep) {
                0 -> {
                    val rulesScroll = rememberScrollState()
                    val reachedRulesBottom by remember {
                        derivedStateOf {
                            rulesScroll.maxValue <= 8 || rulesScroll.value >= rulesScroll.maxValue - 24
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Image(
                            painter = painterResource(R.drawable.docverse_banner),
                            contentDescription = "DOCVERSE Logo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(160.dp)
                                .clip(RoundedCornerShape(22.dp))
                        )
                        Spacer(modifier = Modifier.height(14.dp))
                        Text(
                            text = "DOCVERSE Agreement & Rules",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            textAlign = TextAlign.Center
                        )
                        Text(
                            text = "Scroll to the bottom to read & accept all DOCVERSE rules and set DOCVERSE as your default PDF & file reader.",
                            style = MaterialTheme.typography.bodySmall,
                            color = DocverseColors.ElectricBlue,
                            textAlign = TextAlign.Center
                        )
                        Spacer(modifier = Modifier.height(12.dp))

                        DocverseGlassCard(
                            modifier = Modifier.fillMaxWidth(),
                            highlightBorder = true
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(240.dp)
                                    .verticalScroll(rulesScroll)
                                    .padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Text(
                                    text = OnboardingPolicy.RULES_TEXT,
                                    style = MaterialTheme.typography.bodySmall
                                )
                                Text(
                                    text = "— End of DOCVERSE Rules —",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = DocverseColors.CyanAccent,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.fillMaxWidth(),
                                    textAlign = TextAlign.Center
                                )
                            }
                        }

                        if (!reachedRulesBottom) {
                            TextButton(onClick = {
                                scope.launch { rulesScroll.animateScrollTo(rulesScroll.maxValue) }
                            }) {
                                Text("Scroll down to bottom of rules ↓", color = DocverseColors.AmberWarn)
                            }
                        } else {
                            Spacer(modifier = Modifier.height(8.dp))
                        }

                        OutlinedButton(
                            onClick = {
                                onExportLaunched()
                                context.startActivity(DeviceFilesScanner.buildDefaultReaderSettingsIntent(context))
                            },
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Make DOCVERSE Default App / Reader")
                        }

                        Spacer(modifier = Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .border(1.dp, colors.outline.copy(alpha = 0.4f), RoundedCornerShape(12.dp))
                                .clickable(enabled = reachedRulesBottom) { agreedChecked = !agreedChecked }
                                .padding(horizontal = 8.dp, vertical = 6.dp)
                        ) {
                            Checkbox(
                                checked = agreedChecked,
                                enabled = reachedRulesBottom,
                                onCheckedChange = { agreedChecked = it }
                            )
                            Text(
                                text = "I agree to DOCVERSE's rules and set it as my default document & PDF reader.",
                                style = MaterialTheme.typography.bodySmall
                            )
                        }

                        Spacer(modifier = Modifier.height(14.dp))
                        DocverseGradientButton(
                            onClick = { step = 1 },
                            enabled = reachedRulesBottom && agreedChecked,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text("Accept Rules & Continue", fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
                        }
                    }
                }

                1 -> {
                    DocverseGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlightBorder = true
                    ) {
                        Column(modifier = Modifier.padding(22.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.PhoneAndroid,
                                    contentDescription = null,
                                    tint = DocverseColors.ElectricBlue,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Enter Your Name to Login",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(6.dp))
                            Text(
                                text = if (profileUpgradeOnly) {
                                    "Enter your name to complete setup. Your name stays locked until 5 friends install DOCVERSE from you and accept these rules."
                                } else {
                                    "Enter your name and create your personal password. Your name stays locked until 5 friends install & log in."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(14.dp))

                            OutlinedTextField(
                                value = userName,
                                onValueChange = { userName = it; errorMsg = null },
                                label = { Text("Your Full Name") },
                                leadingIcon = { Icon(Icons.Rounded.Person, contentDescription = null) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            if (!profileUpgradeOnly) {
                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = password,
                                    onValueChange = {
                                        password = it
                                        errorMsg = null
                                    },
                                    label = { Text("App Password / PIN (min 6 chars)") },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    trailingIcon = {
                                        IconButton(onClick = { showPassword = !showPassword }) {
                                            Icon(
                                                imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                                                contentDescription = "Toggle password visibility"
                                            )
                                        }
                                    },
                                    modifier = Modifier.fillMaxWidth()
                                )

                                Spacer(modifier = Modifier.height(10.dp))
                                OutlinedTextField(
                                    value = confirmPassword,
                                    onValueChange = {
                                        confirmPassword = it
                                        errorMsg = null
                                    },
                                    label = { Text("Confirm Password / PIN") },
                                    singleLine = true,
                                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                                    modifier = Modifier.fillMaxWidth()
                                )

                                if (isBiometricAvailable) {
                                    Spacer(modifier = Modifier.height(12.dp))
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Icon(
                                                imageVector = Icons.Rounded.Fingerprint,
                                                contentDescription = null,
                                                tint = DocverseColors.GlowingViolet
                                            )
                                            Spacer(modifier = Modifier.width(8.dp))
                                            Text("Enable Fingerprint / Biometrics")
                                        }
                                        Switch(
                                            checked = enableBio,
                                            onCheckedChange = { enableBio = it }
                                        )
                                    }
                                }
                            }

                            if (errorMsg != null) {
                                Spacer(modifier = Modifier.height(10.dp))
                                Text(
                                    text = errorMsg!!,
                                    color = colors.error,
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Spacer(modifier = Modifier.height(18.dp))
                            DocverseGradientButton(
                                onClick = {
                                    when {
                                        userName.trim().length < 2 -> errorMsg = "Enter your full name."
                                        !profileUpgradeOnly && password.length < 6 -> errorMsg = "Use at least 6 characters for your password."
                                        !profileUpgradeOnly && password != confirmPassword -> errorMsg = "Passwords do not match."
                                        profileUpgradeOnly -> {
                                            onSaveUpgradeProfile(userName)
                                            onFinished()
                                        }
                                        else -> {
                                            generatedRecoveryKey = onCreateVault(userName, password, enableBio)
                                            step = 2
                                        }
                                    }
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Login & Open DOCVERSE", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }

                else -> {
                    val recKey = generatedRecoveryKey.orEmpty()
                    DocverseGlassCard(
                        modifier = Modifier.fillMaxWidth(),
                        highlightBorder = true
                    ) {
                        Column(modifier = Modifier.padding(22.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    tint = DocverseColors.AmberWarn,
                                    modifier = Modifier.size(28.dp)
                                )
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Save Your Recovery Key",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "Keep this recovery key safe offline. Nobody—not even DOCVERSE—can reset your password without it.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant
                            )
                            Spacer(modifier = Modifier.height(16.dp))

                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(14.dp))
                                    .background(colors.surfaceVariant)
                                    .padding(16.dp)
                            ) {
                                Text(
                                    text = recKey,
                                    fontFamily = FontFamily.Monospace,
                                    fontWeight = FontWeight.Bold,
                                    color = DocverseColors.CyanAccent
                                )
                            }

                            Spacer(modifier = Modifier.height(12.dp))
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        clipboard.setText(AnnotatedString(recKey))
                                        copiedFeedback = true
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(if (copiedFeedback) "Copied" else "Copy")
                                }
                                OutlinedButton(
                                    onClick = {
                                        AppShareHelper.exportRecoveryKey(context, recKey, onExportLaunched)
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text("Export .txt")
                                }
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = recoverySavedConfirmed,
                                    onCheckedChange = { recoverySavedConfirmed = it }
                                )
                                Text(
                                    text = "I have saved my Recovery Key in a safe place.",
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }

                            Spacer(modifier = Modifier.height(14.dp))
                            DocverseGradientButton(
                                onClick = onFinished,
                                enabled = recoverySavedConfirmed,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Shield, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("Enter DOCVERSE", fontWeight = FontWeight.SemiBold)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun RuleSection(title: String, body: String) {
    Column {
        Text(text = title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall)
        Text(
            text = body,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
