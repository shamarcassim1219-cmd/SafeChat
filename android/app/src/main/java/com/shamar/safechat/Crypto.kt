package com.shamar.safechat

import android.content.Context
import android.util.Base64
import com.google.crypto.tink.HybridDecrypt
import com.google.crypto.tink.HybridEncrypt
import com.google.crypto.tink.KeyTemplates
import com.google.crypto.tink.KeysetHandle
import com.google.crypto.tink.PublicKeySign
import com.google.crypto.tink.PublicKeyVerify
import com.google.crypto.tink.TinkProtoKeysetFormat
import com.google.crypto.tink.hybrid.HybridConfig
import com.google.crypto.tink.integration.android.AndroidKeysetManager
import com.google.crypto.tink.signature.SignatureConfig
import org.json.JSONObject
import java.security.GeneralSecurityException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * End-to-end encryption.
 *  - Every phone makes two key pairs that never leave it (private halves are
 *    wrapped by the Android Keystore):
 *      * X25519 HPKE key  -> people encrypt messages to you with it
 *      * Ed25519 key      -> you sign every message you send
 *  - A message = HPKE( { inner, Ed25519 signature(inner) } ) to the recipient.
 *    The server only sees ciphertext and cannot forge a message from someone else.
 *  - Photos are encrypted with a fresh AES-256-GCM key; that key travels inside
 *    the encrypted message, the server only stores the encrypted blob.
 *  - Safety number lets two people check they have each other's real keys.
 */
object Crypto {
    private const val MASTER = "android-keystore://safechat_master_key"
    private const val PREFS = "safechat_keys"
    private lateinit var encHandle: KeysetHandle
    private lateinit var signHandle: KeysetHandle
    private val rnd = SecureRandom()

    fun init(ctx: Context) {
        HybridConfig.register()
        SignatureConfig.register()
        encHandle = AndroidKeysetManager.Builder()
            .withSharedPref(ctx, "enc_keyset", PREFS)
            .withKeyTemplate(KeyTemplates.get("DHKEM_X25519_HKDF_SHA256_HKDF_SHA256_AES_256_GCM"))
            .withMasterKeyUri(MASTER)
            .build().keysetHandle
        signHandle = AndroidKeysetManager.Builder()
            .withSharedPref(ctx, "sign_keyset", PREFS)
            .withKeyTemplate(KeyTemplates.get("ED25519"))
            .withMasterKeyUri(MASTER)
            .build().keysetHandle
    }

    fun b64(b: ByteArray): String = Base64.encodeToString(b, Base64.NO_WRAP)
    fun unb64(s: String): ByteArray = Base64.decode(s, Base64.NO_WRAP)

    fun myEncKey(): String = b64(TinkProtoKeysetFormat.serializeKeysetWithoutSecret(encHandle.publicKeysetHandle))
    fun mySignKey(): String = b64(TinkProtoKeysetFormat.serializeKeysetWithoutSecret(signHandle.publicKeysetHandle))

    private fun ctxInfo(to: String) = "safechat-v1|to=$to".toByteArray()

    /** sign + encrypt for [to]. Returns base64 ciphertext for the wire. */
    fun seal(to: String, peerEncKey: String, inner: ByteArray): String {
        val sig = signHandle.getPrimitive(PublicKeySign::class.java).sign(inner)
        val outer = JSONObject().put("i", b64(inner)).put("s", b64(sig)).toString().toByteArray()
        val pub = TinkProtoKeysetFormat.parseKeysetWithoutSecret(unb64(peerEncKey))
        return b64(pub.getPrimitive(HybridEncrypt::class.java).encrypt(outer, ctxInfo(to)))
    }

    /** decrypt a message sent to [me]. Returns (inner, signature). */
    fun open(me: String, wire: String): Pair<ByteArray, ByteArray> {
        val outer = encHandle.getPrimitive(HybridDecrypt::class.java).decrypt(unb64(wire), ctxInfo(me))
        val j = JSONObject(String(outer))
        return unb64(j.getString("i")) to unb64(j.getString("s"))
    }

    fun verify(peerSignKey: String, inner: ByteArray, sig: ByteArray): Boolean = try {
        TinkProtoKeysetFormat.parseKeysetWithoutSecret(unb64(peerSignKey))
            .getPrimitive(PublicKeyVerify::class.java).verify(sig, inner)
        true
    } catch (e: GeneralSecurityException) { false }

    // ---- media ----
    class Sealed(val data: ByteArray, val key: ByteArray, val iv: ByteArray)

    fun encryptMedia(plain: ByteArray): Sealed {
        val key = ByteArray(32).also { rnd.nextBytes(it) }
        val iv = ByteArray(12).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return Sealed(c.doFinal(plain), key, iv)
    }

    fun decryptMedia(data: ByteArray, key: ByteArray, iv: ByteArray): ByteArray {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), GCMParameterSpec(128, iv))
        return c.doFinal(data)
    }

    // ---- safety number (same on both phones) ----
    fun safetyNumber(userA: String, encA: String, signA: String, userB: String, encB: String, signB: String): String {
        val parts = listOf("$userA|$encA|$signA", "$userB|$encB|$signB").sorted()
        var h = (parts[0] + "#" + parts[1]).toByteArray()
        val md = MessageDigest.getInstance("SHA-256")
        repeat(1024) { h = md.digest(h) }
        val sb = StringBuilder()
        for (i in 0 until 12) {
            val n = ((h[i * 2].toInt() and 0xff) shl 8 or (h[i * 2 + 1].toInt() and 0xff)) % 100000
            sb.append(n.toString().padStart(5, '0'))
            if (i < 11) sb.append(if (i % 4 == 3) "\n" else "  ")
        }
        return sb.toString()
    }
}
