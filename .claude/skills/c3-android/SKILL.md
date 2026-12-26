---
name: c3-android
description: Pack for Cloud Android app work (cloudy-u-android) - Compose UI, 5-per-push ship waves, the emulator rule, wasm seams. Load when changing an Android app or its CI.
---
# c3-android

- UI is Compose; shared rows, bars and palettes come from ab_cloud-libs-shared/libs (ui-kit, ui-nav-bars, bottomnav). Why: one look, one fix. Guard: compose-ratchet-guard.
- Ship waves: a push may start at most 5 per-app ship workflows (1_cicd/src/data/fanout-budget.json); a wider push starts none and the dispatcher ships them 5 at a time. Why: runner fan-out. Guard: cloud-android-fanout-budget-guard.py.
- Workflows are edited in 1_cicd/src and regenerated with `./build.sh workflow`; .github/workflows is generated. Why: hand edits are lost. Guard: generated-up-to-date.
- Multiplatform only: every app (new or changed) is built in this framework: UI and logic in app/src/commonMain, platform APIs behind expect/actual, web build generated from the app's own source in the same commit (build.json web.shared). A new APK that is Android-only, or a separate hand-written web/ project, is refused. Why: the APK and the web build must be one app (#2351, #2456). Guard: hand-made-web guard (#2456), wasm-purity-guard.
- Wasm seams: code under src/commonMain names no forbidden platform API, and the line baselines in 1_cicd/src/data/wasm-migration.json only go up; raise them in the same commit and say so. Why: the move to Kotlin/Wasm cannot slide back. Guard: wasm-purity-guard.
- Emulator rule: a test that skips without an emulator needs a CI job that runs it. Why: a skipped test proves nothing. Guard: CI jobs.
- One Gradle/Android build at a time, CI only. Why: disk and time limits. Guard: hook no-local-gradle.
- Green CI reaches BUILT only; ON DEVICE and ACCEPTED need the owner's device evidence. Why: CI cannot see the phone. Guard: hook ticket-guard.
