package com.shamar.safechat.ui

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.shamar.safechat.App

/** fingerprint / face / phone PIN. Runs [onOk] straight away when the phone has no screen lock. */
fun askPhoneLock(ctx: Context, title: String, onOk: () -> Unit) {
    var c: Context? = ctx
    while (c is ContextWrapper && c !is FragmentActivity) c = c.baseContext
    val act = c as? FragmentActivity ?: return onOk()
    val auth = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    if (BiometricManager.from(act).canAuthenticate(auth) != BiometricManager.BIOMETRIC_SUCCESS) return onOk()
    BiometricPrompt(act, ContextCompat.getMainExecutor(act), object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
            App.get().lockedChatsOpenUntil = System.currentTimeMillis() + 60_000
            onOk()
        }
    }).authenticate(BiometricPrompt.PromptInfo.Builder().setTitle(title).setAllowedAuthenticators(auth).build())
}

/** true while the locked chats were opened less than a minute ago */
fun lockedChatsOpen() = System.currentTimeMillis() < App.get().lockedChatsOpenUntil
