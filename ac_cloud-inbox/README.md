# Cloud Inbox

#2498. One dark inbox for every network: Matrix (and the networks bridged into it) and Mattermost, opened without an account.
Kotlin Multiplatform (`app/src/commonMain`); the APK and the web build come from the same source.

Decision: a new app directory beside `ac_cloud-chat` (application id `com.diegonmarcos.cloudinbox`), so the Mattermost and
Element X forks stay installed until parity (`MATTERMOST_PARITY` in `Mattermost.kt`).

Not done here: file upload and download, reactions,
edit and delete, calls, push.

The bridge list is `build.json::chat.networks`.

## End-to-end encryption (#2498)
Device keys, Olm, Megolm, the key backup, cross-signing and the emoji comparison are matrix-sdk-crypto
(`org.matrix.rustcomponents:crypto-android`); the app carries the library's requests to the homeserver (`commonMain/.../Crypto.kt`,
adapter `androidMain/.../OlmCrypto.kt`). The store is in the app's private files under a random passphrase. An encrypted room is never
written to in clear. The web build neither reads nor writes encrypted rooms.

Two keys, in Accounts > Matrix:
- **Recovery key** (or security phrase): opens the account's secret storage (signing keys and the backup key). A new one is shown and
  confirmed before anything reaches the server, and becomes the default only once every secret is stored under it. It can be replaced
  from a verified device.
- **Key backup key**: restores the backed-up room keys only.

A secret-storage description without its `iv` and `mac` is refused, and a security phrase is derived only as PBKDF2-SHA-512, 256 bits,
at most 10 000 000 rounds.
