# libs:webengine

The fleet's one embedded-browser host (#2359), over libs:web-core (which builds and configures every WebView).

- `NamedProfiles` named WebView profiles (Cloud Browser's private tabs, the SuperApp's `webapps` profile)
- `ServiceWorkers`, `WebDownloads`, `ErrorPages`, `OfflineFallback` (#2148)
- `WebAppPolicy` fleet web apps never leave for another phone browser
- `WebAppsRuntime` + `assets/c3-webapps/measure.html` cached / commit / bytes per web app, update, clear
- `WebAppsProvider` the SuperApp's signature-guarded `call()` door, read by Cloud Store > Releases > WebApps

Where the files are: the host app's `app_webview` directory, in the `webapps` profile when the WebView supports profiles.
