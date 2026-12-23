package com.diegonmarcos.fleet.shim

/*
 * #2216 every JavaScript call of the android-shim, in the shim's OWN package: a @JsFun is named in the page's JS glue by its fully qualified Kotlin
 * name, and the glue of a published page must name no android.* / androidx.(activity|...) package (the app's dist tester). The shimmed classes
 * keep their original package names and call these.
 */

@JsFun("() => (navigator.language || 'en-US')")
internal external fun shimBrowserLanguage(): String

@JsFun("() => crypto.randomUUID()")
internal external fun shimRandomUuid(): String

@JsFun("(level, line) => { const c = console; (level === 'E' ? c.error : level === 'W' ? c.warn : level === 'I' ? c.info : c.log)(line); }")
internal external fun shimConsoleLine(level: String, line: String)

@JsFun("(cb) => { history.pushState({ fleetBack: true }, ''); const h = () => cb(); window.addEventListener('popstate', h, { once: true }); return h; }")
internal external fun shimArm(cb: () -> Unit): JsAny

@JsFun("(h) => { window.removeEventListener('popstate', h); if (history.state && history.state.fleetBack) history.back(); }")
internal external fun shimDisarm(h: JsAny)
