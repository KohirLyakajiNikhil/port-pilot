package com.portpilot.app.service

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.biometric.BiometricPrompt
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Wraps androidx.biometric.BiometricPrompt for session unlock.
 *
 * On devices running API < 28 or without biometric hardware, [isAvailable]
 * returns false and callers should fall back to the device screen lock via
 * [KeyguardManager.createConfirmDeviceCredentialIntent].
 */
class BiometricAuthenticator private constructor(private val context: Context) {

    companion object {
        @Volatile
        private var instance: BiometricAuthenticator? = null

        fun getInstance(context: Context): BiometricAuthenticator =
            instance ?: synchronized(this) {
                instance ?: BiometricAuthenticator(context.applicationContext).also { instance = it }
            }
    }

    /** True if the device has biometric hardware and a secure lock screen. */
    val isAvailable: Boolean
        get() {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) return false
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            if (!keyguard.isDeviceSecure) return false
            val pm = context.packageManager
            return pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FINGERPRINT)
                || pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_FACE)
                || pm.hasSystemFeature(android.content.pm.PackageManager.FEATURE_IRIS)
        }

    /** True when the user has a secure screen lock (PIN/pattern/password). */
    val isDeviceSecure: Boolean
        get() {
            val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            return keyguard.isDeviceSecure
        }

    /**
     * Builds the system intent that asks for the device screen lock
     * (PIN / pattern / password). Returns null when no screen lock is set.
     */
    fun createDeviceCredentialIntent(): android.content.Intent? {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isDeviceSecure) return null
        @Suppress("DEPRECATION")
        return keyguard.createConfirmDeviceCredentialIntent(
            "Unlock Port Pilot",
            "Confirm your screen lock to continue"
        )
    }

    /**
     * Authenticates the user with biometrics. Returns true on success, false on
     * cancellation or failure. Requires a [FragmentActivity] (MainActivity is one).
     */
    suspend fun authenticate(activity: FragmentActivity): Boolean {
        if (!isAvailable) return false

        return withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<Boolean>()
            val executor = java.util.concurrent.Executor { command ->
                Handler(Looper.getMainLooper()).post(command)
            }
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(authResult: BiometricPrompt.AuthenticationResult) {
                    try { deferred.complete(true) } catch (_: IllegalStateException) {}
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    try { deferred.complete(false) } catch (_: IllegalStateException) {}
                }

                override fun onAuthenticationFailed() {
                    // A single failed attempt is not final — keep waiting for retry/success.
                }
            }

            val prompt = BiometricPrompt(activity, executor, callback)
            val promptInfo = BiometricPrompt.PromptInfo.Builder()
                .setTitle("Unlock Port Pilot")
                .setSubtitle("Use biometric authentication to unlock your session")
                .setNegativeButtonText("Cancel")
                .setConfirmationRequired(false)
                .build()

            prompt.authenticate(promptInfo)
            deferred.await()
        }
    }
}
