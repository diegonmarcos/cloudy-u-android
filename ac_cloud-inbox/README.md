# Cloud Inbox

#2498. One dark inbox for every network: Matrix (and the networks bridged into it) and Mattermost, opened without an account.
Kotlin Multiplatform (`app/src/commonMain`); the APK and the web build come from the same source.

Decision: a new app directory beside `ac_cloud-chat` (application id `com.diegonmarcos.cloudinbox`), so the Mattermost and
Element X forks stay installed until parity (`MATTERMOST_PARITY` in `Mattermost.kt`).

Not done here: end-to-end encryption (encrypted Matrix messages are shown as such), file upload and download, reactions,
edit and delete, calls, push.

The bridge list is `build.json::chat.networks`.
