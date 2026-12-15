package com.docverse.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.docverse.app.core.security.AppLockManager
import com.docverse.app.core.theme.DocverseBackground
import com.docverse.app.core.theme.DocverseTheme
import com.docverse.app.core.vault.VaultRepository
import com.docverse.app.ui.screens.LockScreen
import com.docverse.app.ui.screens.MainShellScreen
import com.docverse.app.ui.screens.OnboardingScreen
import com.docverse.app.widget.DocverseWidgetProvider

class MainActivity : FragmentActivity() {

    private lateinit var lockManager: AppLockManager
    private var incomingViewUri by mutableStateOf<Uri?>(null)
    private var incomingWidgetAction by mutableStateOf<String?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        captureViewIntent(intent)

        // Privacy shield: block screenshots and obscure Recent Apps thumbnails
        window.setFlags(
            WindowManager.LayoutParams.FLAG_SECURE,
            WindowManager.LayoutParams.FLAG_SECURE
        )

        lockManager = AppLockManager(applicationContext)

        setContent {
            val lockState by lockManager.state.collectAsStateWithLifecycle()
            val vaultRepo = remember {
                VaultRepository(applicationContext, lockManager.cryptoManager, lockManager.auditDb)
            }
            var showRecoveryConfirmationPending by remember { mutableStateOf(false) }

            DocverseTheme(darkTheme = lockState.isDarkTheme) {
                DocverseBackground(darkTheme = lockState.isDarkTheme) {
                    when {
                        !lockState.isInitialized || showRecoveryConfirmationPending -> {
                            OnboardingScreen(
                                isBiometricAvailable = lockState.isBiometricHardwareAvailable,
                                profileUpgradeOnly = false,
                                onCreateVault = { name, pwd, enableBio ->
                                    showRecoveryConfirmationPending = true
                                    lockManager.completeOnboarding(name, pwd, enableBio)
                                },
                                onExportLaunched = {
                                    lockManager.markExternalIntentLaunched()
                                },
                                onFinished = {
                                    showRecoveryConfirmationPending = false
                                }
                            )
                        }

                        !lockState.isUnlocked -> {
                            LaunchedEffect(lockState.biometricEnabled, lockState.isUnlocked) {
                                if (lockState.biometricEnabled && !lockState.isUnlocked) {
                                    lockManager.promptBiometricUnlock(this@MainActivity) { msg ->
                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                    }
                                }
                            }
                            LockScreen(
                                biometricEnabled = lockState.biometricEnabled,
                                failedAttempts = lockState.failedAttempts,
                                lockoutUntilMs = lockState.lockoutUntilMs,
                                onUnlockPassword = { pwd -> lockManager.unlockWithPassword(pwd) },
                                onPromptBiometrics = {
                                    lockManager.promptBiometricUnlock(this@MainActivity) { msg ->
                                        Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                                    }
                                },
                                onRecoverWithKey = { recKey, newPwd ->
                                    lockManager.recoverWithKey(recKey, newPwd)
                                }
                            )
                        }

                        !lockState.agreedToRules -> {
                            OnboardingScreen(
                                isBiometricAvailable = lockState.isBiometricHardwareAvailable,
                                profileUpgradeOnly = true,
                                onCreateVault = { _, _, _ -> "" },
                                onSaveUpgradeProfile = { name ->
                                    lockManager.saveMobileProfileAndAgreement(name)
                                },
                                onExportLaunched = {
                                    lockManager.markExternalIntentLaunched()
                                },
                                onFinished = {}
                            )
                        }

                        else -> {
                            MainShellScreen(
                                lockManager = lockManager,
                                lockState = lockState,
                                vaultRepo = vaultRepo,
                                externalViewUri = incomingViewUri,
                                onExternalViewConsumed = { incomingViewUri = null },
                                initialShortcutAction = incomingWidgetAction,
                                onShortcutActionConsumed = { incomingWidgetAction = null }
                            )
                        }
                    }
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        captureViewIntent(intent)
    }

    private fun captureViewIntent(intent: Intent?) {
        if (intent?.action == Intent.ACTION_VIEW) {
            intent.data?.let { uri ->
                incomingViewUri = uri
            }
        }
        val widgetAction = intent?.getStringExtra(DocverseWidgetProvider.EXTRA_WIDGET_ACTION)
        if (!widgetAction.isNullOrBlank()) {
            incomingWidgetAction = widgetAction
        }
    }
}
