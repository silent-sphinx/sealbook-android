package com.sealbook.app.ui.auth

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import javax.crypto.Cipher

/**
 * Whether this device can unlock the vault by fingerprint.
 *
 * Class 3 only: the Keystore will not release a key to a weaker sensor, so a device
 * that can merely wake its screen with a face does not count as enrolled here.
 */
enum class BiometricAvailability {
    AVAILABLE,
    NOT_ENROLLED,
    UNSUPPORTED;

    val isAvailable: Boolean get() = this == AVAILABLE
}

fun biometricAvailability(context: Context): BiometricAvailability =
    when (BiometricManager.from(context).canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)) {
        BiometricManager.BIOMETRIC_SUCCESS -> BiometricAvailability.AVAILABLE
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> BiometricAvailability.NOT_ENROLLED
        else -> BiometricAvailability.UNSUPPORTED
    }

fun interface BiometricLauncher {
    /**
     * Prompts for a fingerprint, then hands back the now-authorized [cipher].
     * [onFailure] receives a message to show, or null when the user backed out.
     */
    fun launch(
        title: String,
        subtitle: String,
        cipher: Cipher,
        onSuccess: (Cipher) -> Unit,
        onFailure: (String?) -> Unit,
    )
}

@Composable
fun rememberBiometricLauncher(): BiometricLauncher {
    val context = LocalContext.current
    val activity = remember(context) { context.findFragmentActivity() }
    return remember(activity) {
        BiometricLauncher { title, subtitle, cipher, onSuccess, onFailure ->
            if (activity == null) {
                onFailure("Fingerprint unlock is unavailable here.")
                return@BiometricLauncher
            }
            val prompt = BiometricPrompt(
                activity,
                ContextCompat.getMainExecutor(activity),
                object : BiometricPrompt.AuthenticationCallback() {
                    override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                        val authorized = result.cryptoObject?.cipher
                        if (authorized == null) onFailure("Fingerprint did not release the key.")
                        else onSuccess(authorized)
                    }

                    override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                        onFailure(if (errorCode in CANCELLATIONS) null else errString.toString())
                    }
                }
            )
            prompt.authenticate(
                BiometricPrompt.PromptInfo.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                    .setNegativeButtonText("Use password")
                    .setConfirmationRequired(false)
                    .build(),
                BiometricPrompt.CryptoObject(cipher)
            )
        }
    }
}

private val CANCELLATIONS = setOf(
    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
    BiometricPrompt.ERROR_USER_CANCELED,
    BiometricPrompt.ERROR_CANCELED,
)

private tailrec fun Context.findFragmentActivity(): FragmentActivity? = when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
}
