# Board: a Kotlin port of Quickdraw

* **What**: Cloud Canvas > Board (`ab_cloud-libs-shared/libs/canvas-draw`, `board/` and `ui/BoardScreen.kt`) is a Kotlin Multiplatform
  port of Quickdraw, an infinite-canvas whiteboard engine (`@quickdrawjs/core` 0.3.0, https://github.com/quickdrawjs/quickdraw,
  https://tryquickdraw.com): its document and snapshot format, geometry, pencil ink, shapes, editor and grid.
* **Licence**: MIT (`LICENSE`, Copyright (c) 2026 Quickdraw contributors). The "Quickdraw" corner mark is kept as attribution.
* **Parity**: `app/src/test/resources/board-golden.json` holds values captured from the engine before its page was retired (#2490).
* **tldraw**: the first choice, tldraw 5.2.3, does not render in a production build without a licence key. It stays pinned in
  `ac_cloud-canvas/vendor/tldraw`, outside the APK.
