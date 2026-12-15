package com.docverse.app.core.security

import android.content.Context
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

object PureLockoutPolicy {
    fun computeCooldownSeconds(failedAttempts: Int): Long = when {
        failedAttempts >= 8 -> 120L
        failedAttempts >= 5 -> 30L
        else -> 0L
    }
}

data class AppLockUiState(
    val isInitialized: Boolean = false,
    val isUnlocked: Boolean = false,
    val lockDelaySeconds: Int = 0,
    val biometricEnabled: Boolean = false,
    val isBiometricHardwareAvailable: Boolean = false,
    val isDarkTheme: Boolean = false,
    val userName: String = "",
    val agreedToRules: Boolean = false,
    val ownReferralCode: String = "",
    val verifiedReferralCount: Int = 0,
    val canEditUserName: Boolean = false,
    val failedAttempts: Int = 0,
    val lockoutUntilMs: Long = 0L,
    val recentAuditLogs: List<SecurityAuditEntry> = emptyList()
)

/**
 * Coordinates Vault lifecycle locking (Lock-on-Exit), Key/Password verification,
 * Recovery Key restoration, and Biometric unlock.
 */
class AppLockManager(context: Context) : DefaultLifecycleObserver {

    private val appContext = context.applicationContext
    val cryptoManager = VaultCryptoManager(appContext)
    val auditDb = SecurityAuditDb(appContext)

    private var backgroundedAtMs: Long = 0L
    private var suppressNextBackgroundLock: Boolean = false

    private val _state = MutableStateFlow(buildInitialState())
    val state: StateFlow<AppLockUiState> = _state.asStateFlow()

    init {
        ProcessLifecycleOwner.get().lifecycle.addObserver(this)
    }

    private fun buildInitialState(): AppLockUiState {
        val prefs = cryptoManager.loadPreferences()
        val bioOk = checkBiometricAvailable()
        val initialized = cryptoManager.isVaultInitialized()
        val autoUnlocked = initialized && prefs.lockDelaySeconds < 0 && cryptoManager.unlockWithNoLockEnvelope()
        val ensuredTag = prefs.ownReferralTag.ifBlank {
            PureVaultCrypto.generateRandomBytes(4).joinToString("") { "%02X".format(it) }.also { tag ->
                cryptoManager.savePreferences(prefs.copy(ownReferralTag = tag))
            }
        }
        val refCount = prefs.verifiedReferralTags.size
        return AppLockUiState(
            isInitialized = initialized,
            isUnlocked = autoUnlocked,
            lockDelaySeconds = prefs.lockDelaySeconds,
            biometricEnabled = prefs.biometricEnabled && bioOk,
            isBiometricHardwareAvailable = bioOk,
            isDarkTheme = prefs.darkTheme,
            userName = prefs.userName,
            agreedToRules = prefs.agreedToRules,
            ownReferralCode = PureReferralVerifier.buildOwnReceiptCode(ensuredTag),
            verifiedReferralCount = refCount,
            canEditUserName = PureReferralVerifier.canEditDisplayName(refCount),
            recentAuditLogs = auditDb.getRecentLogs(30)
        )
    }

    private fun checkBiometricAvailable(): Boolean {
        val mgr = BiometricManager.from(appContext)
        val res = mgr.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK)
        return res == BiometricManager.BIOMETRIC_SUCCESS
    }

    /**
     * Suppresses immediate auto-lock briefly when launching system Share Sheet / File Picker,
     * so sharing the APK or picking files doesn't force an unintended lock mid-action when delay is 0.
     */
    fun markExternalIntentLaunched() {
        suppressNextBackgroundLock = true
    }

    override fun onStop(owner: LifecycleOwner) {
        val current = _state.value
        if (!current.isInitialized || !current.isUnlocked) return

        if (suppressNextBackgroundLock) {
            suppressNextBackgroundLock = false
            backgroundedAtMs = System.currentTimeMillis()
            return
        }

        backgroundedAtMs = System.currentTimeMillis()
        if (current.lockDelaySeconds == 0) {
            lockVault("LOCKED_ON_EXIT", "Vault auto-locked immediately upon leaving DOCVERSE")
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        val current = _state.value
        if (!current.isInitialized || !current.isUnlocked) return

        if (backgroundedAtMs > 0L && current.lockDelaySeconds > 0) {
            val elapsedMs = System.currentTimeMillis() - backgroundedAtMs
            if (elapsedMs >= current.lockDelaySeconds * 1000L) {
                lockVault("LOCKED_AFTER_TIMEOUT", "Vault auto-locked after ${current.lockDelaySeconds}s in background")
            }
        }
        backgroundedAtMs = 0L
    }

    fun completeOnboarding(
        userName: String,
        password: String,
        enableBiometrics: Boolean
    ): String {
        val recoveryKey = cryptoManager.initializeVault(password.toCharArray())
        val bioEnabled = enableBiometrics && _state.value.isBiometricHardwareAvailable && cryptoManager.enableBiometricEnvelope()
        val cleanName = userName.trim()
        val existingPrefs = cryptoManager.loadPreferences()
        val ownTag = existingPrefs.ownReferralTag.ifBlank {
            PureVaultCrypto.generateRandomBytes(4).joinToString("") { "%02X".format(it) }
        }

        val prefs = VaultPreferences(
            lockDelaySeconds = 0,
            biometricEnabled = bioEnabled,
            darkTheme = _state.value.isDarkTheme,
            userName = cleanName,
            agreedToRules = true,
            ownReferralTag = ownTag,
            verifiedReferralTags = existingPrefs.verifiedReferralTags
        )
        cryptoManager.savePreferences(prefs)

        auditDb.logEvent("VAULT_CREATED", "Personal DOCVERSE account & Vault initialized")
        _state.update {
            it.copy(
                isInitialized = true,
                isUnlocked = true,
                biometricEnabled = bioEnabled,
                userName = cleanName,
                agreedToRules = true,
                ownReferralCode = PureReferralVerifier.buildOwnReceiptCode(ownTag),
                verifiedReferralCount = prefs.verifiedReferralTags.size,
                canEditUserName = PureReferralVerifier.canEditDisplayName(prefs.verifiedReferralTags.size),
                failedAttempts = 0,
                recentAuditLogs = auditDb.getRecentLogs(30)
            )
        }
        return recoveryKey
    }

    fun saveMobileProfileAndAgreement(userName: String) {
        val cleanName = userName.trim()
        val currentPrefs = cryptoManager.loadPreferences()
        val ownTag = currentPrefs.ownReferralTag.ifBlank {
            PureVaultCrypto.generateRandomBytes(4).joinToString("") { "%02X".format(it) }
        }
        val prefs = currentPrefs.copy(
            userName = cleanName,
            agreedToRules = true,
            ownReferralTag = ownTag
        )
        cryptoManager.savePreferences(prefs)
        _state.update {
            it.copy(
                userName = cleanName,
                agreedToRules = true,
                ownReferralCode = PureReferralVerifier.buildOwnReceiptCode(ownTag),
                verifiedReferralCount = prefs.verifiedReferralTags.size,
                canEditUserName = PureReferralVerifier.canEditDisplayName(prefs.verifiedReferralTags.size)
            )
        }
    }

    fun submitFriendReferralReceipt(receiptInput: String): Result<Int> {
        val prefs = cryptoManager.loadPreferences()
        val ownTag = prefs.ownReferralTag.ifBlank {
            PureVaultCrypto.generateRandomBytes(4).joinToString("") { "%02X".format(it) }
        }
        return PureReferralVerifier.verifyFriendReceipt(
            ownDeviceTag = ownTag,
            existingVerifiedTags = prefs.verifiedReferralTags,
            receiptInput = receiptInput
        ).map { newFriendTag ->
            val updatedSet = prefs.verifiedReferralTags + newFriendTag
            cryptoManager.savePreferences(prefs.copy(ownReferralTag = ownTag, verifiedReferralTags = updatedSet))
            val newCount = updatedSet.size
            _state.update {
                it.copy(
                    verifiedReferralCount = newCount,
                    canEditUserName = PureReferralVerifier.canEditDisplayName(newCount)
                )
            }
            newCount
        }
    }

    fun updateUserName(newName: String): Result<Unit> = runCatching {
        val clean = newName.trim()
        require(clean.length >= 2) { "Name must be at least 2 characters" }
        val prefs = cryptoManager.loadPreferences()
        require(PureReferralVerifier.canEditDisplayName(prefs.verifiedReferralTags.size)) {
            "Share DOCVERSE with 5 friends who accept all rules & log in first (${prefs.verifiedReferralTags.size}/5 verified)."
        }
        cryptoManager.savePreferences(prefs.copy(userName = clean))
        _state.update { it.copy(userName = clean) }
    }

    fun unlockWithPassword(password: String): Boolean {
        val now = System.currentTimeMillis()
        if (now < _state.value.lockoutUntilMs) {
            return false
        }
        val ok = cryptoManager.unlockWithPassword(password.toCharArray())
        if (ok) {
            auditDb.logEvent("UNLOCK_SUCCESS", "Unlocked with Vault password")
            _state.update {
                it.copy(
                    isUnlocked = true,
                    failedAttempts = 0,
                    lockoutUntilMs = 0L,
                    recentAuditLogs = auditDb.getRecentLogs(30)
                )
            }
        } else {
            val nextFail = _state.value.failedAttempts + 1
            val cooldownSec = PureLockoutPolicy.computeCooldownSeconds(nextFail)
            val untilMs = if (cooldownSec > 0L) System.currentTimeMillis() + cooldownSec * 1000L else 0L
            auditDb.logEvent("UNLOCK_FAILED", "Failed unlock attempt #$nextFail")
            _state.update {
                it.copy(
                    failedAttempts = nextFail,
                    lockoutUntilMs = untilMs,
                    recentAuditLogs = auditDb.getRecentLogs(30)
                )
            }
        }
        return ok
    }

    fun promptBiometricUnlock(activity: FragmentActivity, onError: (String) -> Unit) {
        if (!_state.value.biometricEnabled) return
        val executor = ContextCompat.getMainExecutor(activity)
        val prompt = BiometricPrompt(
            activity,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (cryptoManager.unlockWithBiometricEnvelope()) {
                        auditDb.logEvent("UNLOCK_BIOMETRIC", "Unlocked with device biometrics")
                        _state.update {
                            it.copy(
                                isUnlocked = true,
                                failedAttempts = 0,
                                lockoutUntilMs = 0L,
                                recentAuditLogs = auditDb.getRecentLogs(30)
                            )
                        }
                    } else {
                        onError("Biometric key unavailable. Please enter your Vault password.")
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (errorCode != BiometricPrompt.ERROR_USER_CANCELED &&
                        errorCode != BiometricPrompt.ERROR_NEGATIVE_BUTTON
                    ) {
                        onError(errString.toString())
                    }
                }
            }
        )

        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Unlock DOCVERSE")
            .setSubtitle("Verify your identity to open your private Vault")
            .setNegativeButtonText("Use Password")
            .build()

        prompt.authenticate(info)
    }

    fun recoverWithKey(recoveryKey: String, newPassword: String): Boolean {
        val ok = cryptoManager.recoverAndResetPassword(recoveryKey, newPassword.toCharArray())
        if (ok) {
            if (_state.value.biometricEnabled) {
                cryptoManager.enableBiometricEnvelope()
            }
            auditDb.logEvent("RECOVERY_USED", "Vault unlocked and password reset via Recovery Key")
            _state.update {
                it.copy(
                    isUnlocked = true,
                    failedAttempts = 0,
                    lockoutUntilMs = 0L,
                    recentAuditLogs = auditDb.getRecentLogs(30)
                )
            }
        } else {
            auditDb.logEvent("RECOVERY_FAILED", "Invalid Recovery Key submitted")
            _state.update { it.copy(recentAuditLogs = auditDb.getRecentLogs(30)) }
        }
        return ok
    }

    fun changePassword(currentPassword: String, newPassword: String): Boolean {
        val ok = cryptoManager.changePassword(currentPassword.toCharArray(), newPassword.toCharArray())
        if (ok) {
            if (_state.value.biometricEnabled) {
                cryptoManager.enableBiometricEnvelope()
            }
            auditDb.logEvent("PASSWORD_CHANGED", "Vault password updated")
            _state.update { it.copy(recentAuditLogs = auditDb.getRecentLogs(30)) }
        }
        return ok
    }

    fun regenerateRecoveryKey(): String? {
        val newKey = cryptoManager.regenerateRecoveryKey()
        if (newKey != null) {
            auditDb.logEvent("RECOVERY_ROTATED", "Generated a new Recovery Key")
            _state.update { it.copy(recentAuditLogs = auditDb.getRecentLogs(30)) }
        }
        return newKey
    }

    fun lockNow() {
        lockVault("LOCKED_MANUAL", "Vault manually locked by user")
    }

    private fun lockVault(eventType: String, detail: String) {
        cryptoManager.lockAndWipeMemory()
        auditDb.logEvent(eventType, detail)
        _state.update {
            it.copy(
                isUnlocked = false,
                recentAuditLogs = auditDb.getRecentLogs(30)
            )
        }
    }

    fun setDarkTheme(dark: Boolean) {
        val prefs = cryptoManager.loadPreferences().copy(darkTheme = dark)
        cryptoManager.savePreferences(prefs)
        _state.update { it.copy(isDarkTheme = dark) }
    }

    fun setLockDelaySeconds(seconds: Int) {
        if (seconds < 0) {
            cryptoManager.enableNoLockEnvelope()
        } else {
            cryptoManager.disableNoLockEnvelope()
        }
        val prefs = cryptoManager.loadPreferences().copy(lockDelaySeconds = seconds)
        cryptoManager.savePreferences(prefs)
        val label = if (seconds < 0) "Off" else "${seconds}s"
        auditDb.logEvent("LOCK_TIMER_UPDATED", "Auto-lock timer set to $label")
        _state.update {
            it.copy(
                lockDelaySeconds = seconds,
                recentAuditLogs = auditDb.getRecentLogs(30)
            )
        }
    }

    fun setBiometricEnabled(enabled: Boolean): Boolean {
        val finalEnabled = if (enabled && _state.value.isBiometricHardwareAvailable) {
            cryptoManager.enableBiometricEnvelope()
        } else {
            cryptoManager.disableBiometricEnvelope()
            false
        }
        val prefs = cryptoManager.loadPreferences().copy(biometricEnabled = finalEnabled)
        cryptoManager.savePreferences(prefs)
        auditDb.logEvent(
            "BIOMETRIC_SETTING",
            if (finalEnabled) "Biometric unlock enabled" else "Biometric unlock disabled"
        )
        _state.update {
            it.copy(
                biometricEnabled = finalEnabled,
                recentAuditLogs = auditDb.getRecentLogs(30)
            )
        }
        return finalEnabled
    }

    fun logShareApkEvent() {
        auditDb.logEvent("APP_SHARED", "DOCVERSE offline APK shared via system chooser")
        _state.update { it.copy(recentAuditLogs = auditDb.getRecentLogs(30)) }
    }
}
