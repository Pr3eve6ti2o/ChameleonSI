package com.chameleonsi.wallet

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.chameleonsi.wallet.ui.AppRoot
import com.chameleonsi.wallet.ui.WalletViewModel
import javax.crypto.Cipher
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val vm: WalletViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // G31 / W4-15: a launcher shortcut's target rides the
        // launch intent; the ViewModel holds it until AppRoot
        // (post-unlock) consumes it.
        // MFT-02: this activity is exported, so the extra is
        // untrusted input — ShortcutTargetPolicy admits only
        // the closed set of known targets, and only on the
        // static shortcuts' own intent action; anything else
        // (a MAIN/LAUNCHER launch included) is ignored
        // (null = no navigation).
        vm.pendingShortcut = ShortcutTargetPolicy.validated(
            intent?.action,
            intent?.getStringExtra(EXTRA_SHORTCUT_TARGET),
        )
        // G8 (wave-4 V15): edge-to-edge — the Scaffold's insets
        // (status/navigation bars, bottom nav) are the app's own
        // to consume; content draws behind the system bars.
        enableEdgeToEdge()
        // S6-1: screenshot / screen-recording blocking — the
        // decision lives in ScreenProtectionPolicy (one tested
        // policy point, app-wide per the reference posture); this
        // is its only application site. B12 introduced the flag
        // here; S6-1 formalises it, it does not newly add it.
        applyScreenProtection()
        applyOverlayProtection()
        // ChameleonSI 25 Dec 2026: Allow screenshots (Mini
        // features, default OFF) applies live, no restart.
        // Onboarding/unlock gate and a revealed phrase stay
        // secure regardless (ScreenProtectionPolicy).
        lifecycleScope.launch {
            combine(
                vm.miniFeatures,
                vm.gate,
                vm.sensitiveSurfaceCount,
            ) { features, gate, sensitive ->
                com.chameleonsi.wallet.ui.ScreenProtectionPolicy.windowFlagSecure(
                    allowScreenshots = features.allowScreenshots,
                    sensitiveVisible = sensitive > 0 ||
                        gate == com.chameleonsi.wallet.ui.Gate.NEEDS_WALLET ||
                        gate == com.chameleonsi.wallet.ui.Gate.LOCKED,
                )
            }.collect { secure -> applyScreenProtection(secure) }
        }
        val app = application as WalletApplication
        // B0-CRASH-HARDENING: an OEM fingerprint-HAL fault
        // here used to crash before the first frame. Any
        // failure reads as "no fingerprint" — password
        // unlock always remains.
        val biometricAvailable = runCatching {
            BiometricManager.from(this)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG) ==
                BiometricManager.BIOMETRIC_SUCCESS
        }.getOrDefault(false)

        setContent {
            AppRoot(
                vm = vm,
                biometricAvailable = biometricAvailable,
                onRequestBiometricCipher = { onCipher ->
                    promptBiometric(
                        cipher = runCatching { app.keystoreProvider.wrapCipherForNewVault() }.getOrNull(),
                        onResult = { cipher, _ -> onCipher(cipher) },
                    )
                },
                onRequestBiometricProof = { onCipher ->
                    promptBiometric(
                        cipher = runCatching { app.keystoreProvider.proofCipher() }.getOrNull(),
                        onResult = { cipher, _ -> onCipher(cipher) },
                    )
                },
                onRequestBiometricReseal = { onCipher ->
                    promptBiometric(
                        cipher = runCatching { app.keystoreProvider.wrapCipherForReseal() }.getOrNull(),
                        onResult = { cipher, _ -> onCipher(cipher) },
                    )
                },
                onRequestBiometricUnwrap = { onResult ->
                    val iv = runCatching { vm.loadedVault()?.deviceWrapIv() }.getOrNull()
                    promptBiometric(
                        cipher = iv?.let { runCatching { app.keystoreProvider.unwrapCipher(it) }.getOrNull() },
                        onResult = onResult,
                    )
                },
            )
        }
    }

    /**
     * W-08: tapjacking / overlay defence. On API 31+ the
     * window hides other apps' overlay windows over the wallet
     * (HIDE_OVERLAY_WINDOWS); on every API level touches that
     * arrive while the window is obscured are filtered out.
     * Compose dialogs/sheets/popups/menus are separate
     * windows, so each sets the same filter inside its own
     * window via OverlayTouchFilter (including the Defense
     * sheet, which does not adopt HouseSheet). Accessibility
     * services are not blocked: that would break assistive
     * use, and FLAG_SECURE already covers capture.
     */
    private fun applyOverlayProtection() {
        if (android.os.Build.VERSION.SDK_INT >= 31) {
            window.setHideOverlayWindows(true)
        }
        window.decorView.filterTouchesWhenObscured = true
    }

    private fun applyScreenProtection(
        secure: Boolean = com.chameleonsi.wallet.ui.ScreenProtectionPolicy.windowFlagSecure(
            allowScreenshots = vm.miniFeatures.value.allowScreenshots,
            sensitiveVisible = vm.sensitiveSurfaceCount.value > 0 ||
                vm.gate.value == com.chameleonsi.wallet.ui.Gate.NEEDS_WALLET ||
                vm.gate.value == com.chameleonsi.wallet.ui.Gate.LOCKED,
        ),
    ) {
        if (secure) {
            window.setFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
            )
        } else {
            window.clearFlags(
                android.view.WindowManager.LayoutParams.FLAG_SECURE,
            )
        }
    }

    /** G31 / W4-15: warm-start shortcut delivery (the activity
     *  is singleTop, so a shortcut tap while running lands here). */
    override fun onNewIntent(intent: android.content.Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        // MFT-02: same validation as onCreate — a warm-start
        // intent from another app gets no more trust than a
        // cold one.
        vm.pendingShortcut = ShortcutTargetPolicy.validated(
            intent.action,
            intent.getStringExtra(EXTRA_SHORTCUT_TARGET),
        )
    }

    override fun onResume() {
        super.onResume()
        // N-AK-5: an overdue sensitive-clipboard clear
        // runs when the app regains focus.
        com.chameleonsi.wallet.ui.ClipboardGuard.onAppForeground(this)
        vm.onAppResumed()
    }

    /**
     * Runs the biometric prompt. [onResult] receives the authenticated
     * cipher on success; on failure it receives a null cipher plus the
     * BiometricPrompt error code (null when no prompt could be shown),
     * so callers can word the failure precisely (B16).
     */
    private fun promptBiometric(cipher: Cipher?, onResult: (Cipher?, Int?) -> Unit) {
        if (cipher == null) {
            onResult(null, null)
            return
        }
        val prompt = BiometricPrompt(
            this,
            ContextCompat.getMainExecutor(this),
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onResult(result.cryptoObject?.cipher, null)
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onResult(null, errorCode)
                }

                override fun onAuthenticationFailed() {
                    // Single failed attempt: the prompt stays open for a retry.
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("ChameleonSI")
            .setSubtitle("Authenticate to use your fingerprint")
            // #14: strong biometrics only, matching the
            // canAuthenticate(BIOMETRIC_STRONG) gate above
            // and the keystore key's AUTH_BIOMETRIC_STRONG
            // binding — the prompt default would also admit
            // weak biometrics (e.g. weak face unlock) that
            // cannot actually use the key. No
            // DEVICE_CREDENTIAL here: the negative button
            // stays, and the wallet-password fallback on
            // the unlock screen is unchanged.
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG,
            )
            .setNegativeButtonText("Cancel")
            .build()
        // B0-CRASH-HARDENING (H-P2 leg): authenticate() itself
        // was unguarded — an OEM biometric-service/fragment
        // throw crashed the tap. It now reads as "prompt
        // didn't complete" and the caller shows plain copy.
        try {
            prompt.authenticate(info, BiometricPrompt.CryptoObject(cipher))
        } catch (e: Throwable) {
            android.util.Log.w(
                "MainActivity", "biometric prompt failed: ${e.javaClass.simpleName}",
            )
            onResult(null, null)
        }
    }

    companion object {
        /** The shortcuts.xml extra name (kept in sync by hand —
         *  the XML is the only other place it appears). */
        const val EXTRA_SHORTCUT_TARGET = "shortcut_target"
    }
}
