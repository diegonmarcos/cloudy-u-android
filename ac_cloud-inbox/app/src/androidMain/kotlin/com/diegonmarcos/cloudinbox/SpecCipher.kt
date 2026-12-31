package com.diegonmarcos.cloudinbox

import uniffi.inbox_vault.keyCheck as vaultKeyCheck
import uniffi.inbox_vault.keyOpens as vaultKeyOpens
import uniffi.inbox_vault.openFile as vaultOpenFile
import uniffi.inbox_vault.openSecret as vaultOpenSecret
import uniffi.inbox_vault.recoveryKeyBytes as vaultRecoveryKeyBytes
import uniffi.inbox_vault.sealFile as vaultSealFile
import uniffi.inbox_vault.sealSecret as vaultSealSecret

/** #2498 [MatrixCipher] on matrix-sdk-crypto's secret storage key and attachment encryptor (:vault); no cryptography is written here. */
internal class SpecCipher : MatrixCipher {
    override fun sealSecret(key: ByteArray, name: String, secret: String) =
        requireNotNull(vaultSealSecret(key, name, secret)) { "a storage key is 32 bytes" }.let { SealedSecret(it.iv, it.ciphertext, it.mac) }

    override fun openSecret(key: ByteArray, name: String, secret: SealedSecret): String? =
        vaultOpenSecret(key, name, secret.iv, secret.ciphertext, secret.mac)

    override fun keyCheck(key: ByteArray) =
        requireNotNull(vaultKeyCheck(key)) { "a storage key is 32 bytes" }.let { SealedSecret(it.iv, it.ciphertext, it.mac) }

    override fun opens(key: ByteArray, iv: String, mac: String): Boolean = vaultKeyOpens(key, iv, mac)

    override fun sealFile(bytes: ByteArray): SealedFile =
        requireNotNull(vaultSealFile(bytes)) { "the file could not be encrypted" }.let { SealedFile(it.bytes, it.key, it.iv, it.sha256) }

    override fun openFile(bytes: ByteArray, key: String, iv: String, sha256: String): ByteArray? = vaultOpenFile(bytes, key, iv, sha256)

    /** The 32 bytes of the recovery key [text], as the library parses it; null when it is not one. */
    fun recoveryKey(text: String): ByteArray? = vaultRecoveryKeyBytes(text)
}
