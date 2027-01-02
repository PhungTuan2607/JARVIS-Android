package com.jarvis.mobile.core.security

import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume

class BiometricPromptHelper(
    private val activity: FragmentActivity,
    private val allowDeviceCredential: Boolean = true
) {

    private val authenticators: Int = if (allowDeviceCredential) {
        BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
    } else {
        BiometricManager.Authenticators.BIOMETRIC_STRONG
    }

    fun canAuthenticate(): Boolean {
        val biometricManager = BiometricManager.from(activity)
        val status = biometricManager.canAuthenticate(authenticators)
        return status == BiometricManager.BIOMETRIC_SUCCESS
    }

    suspend fun authenticate(
        title: String,
        subtitle: String = "",
        description: String = "",
        negativeButtonText: String = "Hủy"
    ): Boolean {
        if (!canAuthenticate()) return false

        val executor = ContextCompat.getMainExecutor(activity)
        return suspendCancellableCoroutine { continuation ->
            val callback = object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    if (continuation.isActive) {
                        continuation.resume(true)
                    }
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    if (continuation.isActive) {
                        continuation.resume(false)
                    }
                }

                override fun onAuthenticationFailed() {
                    // Soft failure: user can retry on standard UI prompt.
                }
            }

            val biometricPrompt = BiometricPrompt(activity, executor, callback)
            val promptInfoBuilder = BiometricPrompt.PromptInfo.Builder()
                .setTitle(title)
                .setAllowedAuthenticators(authenticators)

            if (!allowDeviceCredential) {
                promptInfoBuilder.setNegativeButtonText(negativeButtonText)
            }
            if (subtitle.isNotBlank()) {
                promptInfoBuilder.setSubtitle(subtitle)
            }
            if (description.isNotBlank()) {
                promptInfoBuilder.setDescription(description)
            }

            val promptInfo = promptInfoBuilder.build()
            biometricPrompt.authenticate(promptInfo)

            continuation.invokeOnCancellation {
                biometricPrompt.cancelAuthentication()
            }
        }
    }
}
