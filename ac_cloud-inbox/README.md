# Cloud Inbox

#2498. One dark inbox for every network: Matrix (and the networks bridged into it) and Mattermost, opened without an account.
Kotlin Multiplatform (`app/src/commonMain`); the APK and the web build come from the same source.

Decision: a new app directory beside `ac_cloud-chat` (application id `com.diegonmarcos.cloudinbox`), so the Mattermost and
Element X forks stay installed until parity (`MATTERMOST_PARITY` in `Mattermost.kt`).

Not done here: file upload and download, reactions,
edit and delete, calls, push.

The bridge list is `build.json::chat.networks`.

## End-to-end encryption (#2498)
All cryptography is matrix-sdk-crypto (`org.matrix.rustcomponents:crypto-android`): device keys, Olm, Megolm, the key backup. The app
only carries the library's requests to the homeserver (`commonMain/.../Crypto.kt`, adapter `androidMain/.../OlmCrypto.kt`). The store is
in the app's private files under a random passphrase; room keys are backed up to the account's server, readable with the recovery key
shown in Accounts > Matrix. An encrypted room is never written to in clear. Not done: device verification and cross-signing, secret
storage (another client's security key does not open the backup unless it is the backup's own recovery key), encrypted attachments, and
the web build, which neither reads nor writes encrypted rooms.
