package com.diegonmarcos.cloudme

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.spec.ECGenParameterSpec

/**
 * #1561 this phone's own X25519 key for sealed Buro packs (me-secrets). Generated once in the Android Keystore (Android 13+); the private
 * half never leaves it. The PUBLIC half (base64 of the raw 32 bytes, the form `DEVICE_PUBLIC_KEY` takes) is published on the fleet IPC
 * door as `buro/device-key` and named in the NoAccess state, so the baker can seal to it. No key is ever generated off-device.
 */
object BuroDeviceKey {
    const val ALIAS = "cloudme-buro-x25519"
    const val GROUP = "buro"
    const val OP = "device-key"
    private const val PROVIDER = "AndroidKeyStore"

    /** Where the pair lives; a test hands in a software one. */
    interface Store {
        /** The JCA provider the key agreement must run on, null for the default. */
        val provider: String?
        fun get(): KeyPair?
        fun generate(): KeyPair
    }

    object Keystore : Store {
        override val provider: String = PROVIDER

        override fun get(): KeyPair? {
            val ks = KeyStore.getInstance(PROVIDER).apply { load(null) }
            val private = ks.getKey(ALIAS, null) as? PrivateKey ?: return null
            return KeyPair(ks.getCertificate(ALIAS).publicKey, private)
        }

        override fun generate(): KeyPair {
            check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) { "X25519 keys in the Keystore need Android 13" }
            return KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, PROVIDER).apply {
                initialize(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_AGREE_KEY).setAlgorithmParameterSpec(ECGenParameterSpec("x25519")).build())
            }.generateKeyPair()
        }
    }

    /** Loads (or makes) the pair, installs it in [BuroData.deviceKey] and returns the public half; null when this phone cannot hold one. */
    @Synchronized
    fun install(store: Store = Keystore): String? {
        val pair = runCatching { store.get() ?: store.generate() }.getOrNull() ?: return null
        val public = Base64.encodeToString(pair.public.encoded.takeLast(32).toByteArray(), Base64.NO_WRAP)
        BuroData.devicePublicKey = public
        BuroData.deviceKey = BuroEnvelope.deviceKeyOf(pair.private, store.provider)
        return public
    }

    /** The `buro/device-key` answer. */
    fun answer(public: String? = BuroData.devicePublicKey): JSONObject =
        if (public == null) JSONObject().put("error", "no_key").put("reason", "this phone holds no Buro device key (needs Android 13)")
        else JSONObject().put("alg", "x25519").put("publicKey", public)
}
