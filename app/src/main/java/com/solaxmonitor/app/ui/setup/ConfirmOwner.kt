package com.solaxmonitor.app.ui.setup

import android.app.Activity
import android.app.KeyguardManager
import android.hardware.biometrics.BiometricManager.Authenticators.BIOMETRIC_STRONG
import android.hardware.biometrics.BiometricManager.Authenticators.DEVICE_CREDENTIAL
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import com.solaxmonitor.app.R

/**
 * Asks for the fingerprint or the screen lock, so someone who borrows the unlocked phone cannot take a backup.
 * Returns false if the phone has no screen lock. Then nothing is asked and [onConfirmed] is never called.
 */
fun confirmOwner(activity: Activity, onConfirmed: () -> Unit): Boolean {
    if (!activity.getSystemService(KeyguardManager::class.java).isDeviceSecure) return false
    BiometricPrompt.Builder(activity)
        .setTitle(activity.getString(R.string.owner_check_title))
        .setSubtitle(activity.getString(R.string.owner_check_text))
        .setAllowedAuthenticators(BIOMETRIC_STRONG or DEVICE_CREDENTIAL)
        .build()
        .authenticate(
            CancellationSignal(),
            activity.mainExecutor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = onConfirmed()
            },
        )
    return true
}
