package com.example.myapplication.security

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.Build
import android.os.CancellationSignal
import androidx.core.content.ContextCompat
import com.example.myapplication.R

object BiometricAuth {
    fun authenticate(
        context: Context,
        title: String,
        subtitle: String,
        description: String? = null,
        onSuccess: () -> Unit,
        onError: (String) -> Unit
    ): CancellationSignal? {
        val activity = findActivity(context)
        if (activity == null) {
            onError("Could not open fingerprint prompt")
            return null
        }
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
            onError("Fingerprint lock requires Android 9 or newer")
            return null
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val manager = activity.getSystemService(BiometricManager::class.java)
            val canAuthenticate = manager?.canAuthenticate(
                BiometricManager.Authenticators.BIOMETRIC_WEAK
            ) == BiometricManager.BIOMETRIC_SUCCESS
            if (!canAuthenticate) {
                onError("Set up a fingerprint or screen lock to use locked media")
                return null
            }
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            @Suppress("DEPRECATION")
            val status = activity.getSystemService(BiometricManager::class.java)?.canAuthenticate()
            if (status != BiometricManager.BIOMETRIC_SUCCESS) {
                onError("Set up a fingerprint or screen lock to use locked media")
                return null
            }
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val builder = BiometricPrompt.Builder(activity)
            .setTitle(title)
            .setSubtitle(subtitle)
            .setNegativeButton("Cancel", executor) { _, _ -> }
            .setConfirmationRequired(false)
        if (!description.isNullOrBlank()) {
            builder.setDescription(description)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            builder.setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_WEAK)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            builder.setLogoRes(R.drawable.ic_lock)
            builder.setLogoDescription("Grabbit")
        }
        val cancellationSignal = CancellationSignal()
        runCatching {
            val prompt = builder.build()
            prompt.authenticate(
                cancellationSignal,
                executor,
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(
                        result: BiometricPrompt.AuthenticationResult?
                    ) {
                        onSuccess()
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                        val message = errString?.toString()?.takeIf { it.isNotBlank() }
                            ?: "Authentication cancelled"
                        onError(message)
                    }
                }
            )
        }.onFailure { error ->
            onError(error.message ?: "Fingerprint authentication unavailable")
        }
        return cancellationSignal
    }

    private tailrec fun findActivity(context: Context?): Activity? = when (context) {
        null -> null
        is Activity -> context
        is ContextWrapper -> findActivity(context.baseContext)
        else -> null
    }
}
