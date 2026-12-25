# libs:platform (#2216)

The fleet's one catalogue of platform seams. An app's screens live in `app/src/commonMain/kotlin` and are compiled twice: into the APK and into the
app's wasm. Device APIs are reached only through this lib.

| Seam | Android (`src/main`) | Browser (`src/wasmJsMain`) |
|---|---|---|
| `FleetHttpEngine`, `FleetRoute` | HttpURLConnection (Cloud C3's client) | `fetch` with the session |
| `KvStore`, `SecureStore` | SharedPreferences | localStorage, sessionStorage for secrets |
| `FleetFiles` | files dir, system picker, share sheet | origin private file system, file input, download |
| `FleetClock`, `FleetDate`, `FleetFmt`, `PureCodec`, `fleetFormat` | the same pure code | the same pure code |
| `AppDocs` | BuildConfig documents | the generated document bundle |
| `PlatformActions` | Intents | new tab, Web Share, clipboard, WebApps URL |
| `WebPane` | WebView | iframe |
| `MediaCapture`, `Geo`, `Biometric`, `Notifications` | camera, LocationManager, BiometricPrompt, NotificationManager | getUserMedia, geolocation, WebAuthn, Notification API |
| `DeviceOnly` (`DeviceFeature`) | the real engine | `Unavailable(reason)`, drawn by `KitUnavailable` |
| `FleetDispatchers.io` | Dispatchers.IO | Dispatchers.Default |

| `FleetCalendar` | time zones and instants (kotlinx-datetime) over java.time's zone data | the same, with the js-joda zone database |
| `FleetBig` | exact decimals over a multiplatform BigInteger | the same pure code |
| `FleetRes`: `fleetString`, `fleetColor`, `FleetTheme` | the merged res/ by name | the table generated from the same res/ |

`PlatformActions` is the clipboard, share and open-URL seam. `SecureStore` on the web is WebCrypto over IndexedDB (`WebSecrets`). `FleetRoute` sends the
bearer to the public leg only, and `FleetRequest` never prints it. Tests: `src/commonTest` runs on the JVM and on wasm; browser-only ones are in
`ab_cloud-libs-shared/web/platform/src/wasmJsTest`.

A twin (`platform*` function) is defined once per target with the same signature; the parity guard's G7 check holds them equal.
`FixtureAppPlatform` is the parity platform: both sides render every page over the same recorded replies.
