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
 * Requires the androidx.biometric:biometric dependency. On devices running
 * API < 28 or without biometric hardware, [isAvailable] returns false and
 * callers should fall back to PIN-based unlock.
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

    /**
     * Authenticates the user with biometrics. Returns true on success, false on
     * cancellation or failure. Throws IllegalStateException if biometrics are not available.
     */
    suspend fun authenticate(): Boolean {
        if (!isAvailable) return false

        return withContext(Dispatchers.Main) {
            val deferred = CompletableDeferred<Boolean>()
            val activity = context as? FragmentActivity
                ?: throw IllegalStateException("BiometricAuthenticator requires a FragmentActivity activity")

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
                    try { deferred.complete(false) } catch (_: IllegalStateException) {}
                }
            }

            val prompt = BiometricPrompt(activity, executor, callback)
            val promptInfo = androidx.biometric.BiometricPrompt.PromptInfo.Builder()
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
