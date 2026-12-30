package com.diegonmarcos.cloudinbox

import android.content.Context
import android.util.Base64
import com.diegonmarcos.fleet.platform.SecureStore
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.matrix.rustcomponents.sdk.crypto.BackupRecoveryKey
import org.matrix.rustcomponents.sdk.crypto.DeviceLists
import org.matrix.rustcomponents.sdk.crypto.EncryptionSettings
import org.matrix.rustcomponents.sdk.crypto.EventEncryptionAlgorithm
import org.matrix.rustcomponents.sdk.crypto.HistoryVisibility
import org.matrix.rustcomponents.sdk.crypto.OlmMachine
import org.matrix.rustcomponents.sdk.crypto.ProgressListener
import org.matrix.rustcomponents.sdk.crypto.Request
import org.matrix.rustcomponents.sdk.crypto.RequestType
import uniffi.matrix_sdk_crypto.DecryptionSettings
import uniffi.matrix_sdk_crypto.TrustRequirement

private const val ROTATE_MS = 604_800_000L
private const val ROTATE_MESSAGES = 100L

// Devices are not verified here, so a message from an unverified device is read and a key is shared with it.
private val READ_ANY = DecryptionSettings(TrustRequirement.UNTRUSTED)

/**
 * #2498 the crypto stores of this install: one per account device, in the app's private files, sealed with a random passphrase
 * kept in the encrypted account store. One machine per store for the life of the process.
 */
class OlmDoor(context: Context, private val secrets: SecureStore) : CryptoDoor {
    private val root = File(context.filesDir, "matrix_crypto")

    private fun folder(userId: String, deviceId: String) = File(
        root,
        MessageDigest.getInstance("SHA-256").digest("$userId $deviceId".encodeToByteArray()).joinToString("") { "%02x".format(it) },
    )

    private fun passphrase(): String = secrets.getString("matrix.crypto.key") ?: Base64.encodeToString(
        ByteArray(32).also { SecureRandom().nextBytes(it) }, Base64.NO_WRAP,
    ).also { secrets.putString("matrix.crypto.key", it) }

    override fun open(userId: String, deviceId: String): CryptoEngine = synchronized(machines) {
        val at = folder(userId, deviceId)
        machines.getOrPut(at.path) {
            at.mkdirs()
            try {
                OlmCrypto(OlmMachine(userId, deviceId, at.path, passphrase()))
            } catch (e: Exception) {
                throw ApiError(-1, "the encryption keys do not open (" + e.javaClass.simpleName + "); disconnect Matrix and sign in again")
            }
        }
    }

    override fun forget(userId: String, deviceId: String) {
        synchronized(machines) {
            val at = folder(userId, deviceId)
            machines.remove(at.path)?.close()
            at.deleteRecursively()
        }
    }

    private companion object {
        val machines = HashMap<String, OlmCrypto>()
    }
}

/** matrix-sdk-crypto's OlmMachine in the app's words. Its calls block, so each runs off the screen's thread. */
private class OlmCrypto(private val machine: OlmMachine) : CryptoEngine {
    fun close() = machine.close()

    /** A library failure is shown by its kind only: its text may quote what it was working on. */
    private suspend fun <T> olm(block: () -> T): T = withContext(Dispatchers.IO) {
        try {
            block()
        } catch (e: Exception) {
            throw ApiError(-1, "encryption failed (" + e.javaClass.simpleName + ")")
        }
    }

    private fun Request.asRequest(): CryptoRequest = when (this) {
        is Request.KeysUpload -> CryptoRequest(requestId, CryptoRequest.Kind.KEYS_UPLOAD, body)
        is Request.KeysQuery -> CryptoRequest(requestId, CryptoRequest.Kind.KEYS_QUERY, users = users)
        is Request.KeysClaim -> CryptoRequest(requestId, CryptoRequest.Kind.KEYS_CLAIM, JSONObject(oneTimeKeys as Map<*, *>).toString())
        is Request.ToDevice -> CryptoRequest(requestId, CryptoRequest.Kind.TO_DEVICE, body, type = eventType)
        is Request.SignatureUpload -> CryptoRequest(requestId, CryptoRequest.Kind.SIGNATURE_UPLOAD, body)
        is Request.KeysBackup -> CryptoRequest(requestId, CryptoRequest.Kind.KEYS_BACKUP, rooms, version = version)
        is Request.RoomMessage -> CryptoRequest(requestId, CryptoRequest.Kind.ROOM_MESSAGE, content, type = eventType, room = roomId)
    }

    private fun type(kind: CryptoRequest.Kind): RequestType = when (kind) {
        CryptoRequest.Kind.KEYS_UPLOAD -> RequestType.KEYS_UPLOAD
        CryptoRequest.Kind.KEYS_QUERY -> RequestType.KEYS_QUERY
        CryptoRequest.Kind.KEYS_CLAIM -> RequestType.KEYS_CLAIM
        CryptoRequest.Kind.TO_DEVICE -> RequestType.TO_DEVICE
        CryptoRequest.Kind.SIGNATURE_UPLOAD -> RequestType.SIGNATURE_UPLOAD
        CryptoRequest.Kind.KEYS_BACKUP -> RequestType.KEYS_BACKUP
        CryptoRequest.Kind.ROOM_MESSAGE -> RequestType.ROOM_MESSAGE
    }

    override suspend fun receive(
        toDevice: String, changed: List<String>, left: List<String>, keyCounts: Map<String, Int>, fallbackKeys: List<String>?, nextBatch: String,
    ) {
        olm { machine.receiveSyncChanges(toDevice, DeviceLists(changed, left), keyCounts, fallbackKeys, nextBatch, READ_ANY) }
    }

    override suspend fun requests() = olm { machine.outgoingRequests().map { it.asRequest() } }

    override suspend fun sent(request: CryptoRequest, response: String) = olm { machine.markRequestAsSent(request.id, type(request.kind), response) }

    override suspend fun track(users: List<String>) = olm { machine.updateTrackedUsers(users) }

    override suspend fun missingSessions(users: List<String>) = olm { machine.getMissingSessions(users)?.asRequest() }

    override suspend fun shareRoomKey(room: String, users: List<String>, rotationMs: Long, rotationMessages: Long, history: String) = olm {
        val settings = EncryptionSettings(
            EventEncryptionAlgorithm.MEGOLM_V1_AES_SHA2,
            // The room's rotation in milliseconds; the library counts seconds.
            ((if (rotationMs > 0) rotationMs else ROTATE_MS) / 1000).toULong(),
            (if (rotationMessages > 0) rotationMessages else ROTATE_MESSAGES).toULong(),
            when (history) {
                "invited" -> HistoryVisibility.INVITED
                "joined" -> HistoryVisibility.JOINED
                "world_readable" -> HistoryVisibility.WORLD_READABLE
                else -> HistoryVisibility.SHARED
            },
            false,
            false,
        )
        machine.shareRoomKey(room, users, settings).map { it.asRequest() }
    }

    override suspend fun encrypt(room: String, type: String, content: String) = olm { machine.encrypt(room, type, content) }

    override suspend fun decrypt(room: String, event: String): String? = withContext(Dispatchers.IO) {
        try {
            machine.decryptRoomEvent(event, room, false, false, READ_ANY).clearEvent
        } catch (_: Exception) {
            // No key yet, or an event the library refuses: it stays as it came.
            null
        }
    }

    override suspend fun savedBackup() = olm {
        machine.getBackupKeys()?.let { RecoveryKey(it.recoveryKey().toBase58(), it.backupVersion()) }
    }

    override suspend fun newRecoveryKey() = olm { BackupRecoveryKey().toBase58() }

    private fun parsed(key: String): BackupRecoveryKey? = try {
        BackupRecoveryKey.fromBase58(key)
    } catch (_: Exception) {
        null
    }

    override suspend fun publicKey(key: String) = olm { parsed(key)?.megolmV1PublicKey()?.publicKey }

    override suspend fun sign(message: String) = olm { JSONObject(machine.sign(message) as Map<*, *>).toString() }

    override suspend fun enableBackup(key: RecoveryKey) = olm {
        val recovery = BackupRecoveryKey.fromBase58(key.key)
        machine.saveRecoveryKey(recovery, key.version)
        machine.enableBackupV1(recovery.megolmV1PublicKey(), key.version)
    }

    override suspend fun disableBackup() = olm { machine.disableBackup() }

    override suspend fun backupRequest() = olm { machine.backupRoomKeys()?.asRequest() }

    override suspend fun keyCounts() = olm { machine.roomKeyCounts().let { it.backedUp to it.total } }

    override suspend fun openBackup(key: String, ephemeral: String, mac: String, ciphertext: String): String? = withContext(Dispatchers.IO) {
        // One entry that does not open leaves the others to be restored.
        runCatching { BackupRecoveryKey.fromBase58(key).decryptV1(ephemeral, mac, ciphertext) }.getOrNull()
    }

    override suspend fun importBackup(keys: String, version: String) = olm {
        machine.importRoomKeysFromBackup(
            keys, version,
            object : ProgressListener {
                override fun onProgress(progress: Int, total: Int) = Unit
            },
        ).imported
    }
}
