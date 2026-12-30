package com.diegonmarcos.cloudwebserver.ui

import androidx.compose.runtime.Composable

private fun jsToast(text: String): Unit = js("{ const d = document.createElement('div'); d.textContent = text; d.style.cssText = 'position:fixed;left:50%;bottom:96px;transform:translateX(-50%);max-width:88%;padding:8px 14px;border-radius:18px;background:#333;color:#fff;font:13px sans-serif;z-index:9'; document.body.appendChild(d); setTimeout(() => d.remove(), 2500); }")

private fun jsCopy(text: String): Boolean = js("{ if (!navigator.clipboard) return false; navigator.clipboard.writeText(text).catch(() => {}); return true; }")

private fun jsPrefGet(key: String): String? = js("{ try { return window.localStorage.getItem(key); } catch (e) { return null; } }")

private fun jsPrefPut(key: String, value: String?): Unit = js("{ try { if (value === null) window.localStorage.removeItem(key); else window.localStorage.setItem(key, value); } catch (e) {} }")

private fun jsDownload(text: String, name: String): Unit = js("{ const a = document.createElement('a'); a.href = URL.createObjectURL(new Blob([text], { type: 'text/markdown' })); a.download = name; a.click(); URL.revokeObjectURL(a.href); }")

/** The browser needs no handle for any of these. */
actual abstract class PlatformContext

private object WebContext : PlatformContext()

@Composable
actual fun platformContext(): PlatformContext = WebContext

actual fun toast(ctx: PlatformContext, text: String) = jsToast(text)

actual fun copyText(ctx: PlatformContext, label: String, text: String) = toast(ctx, if (jsCopy(text)) "Copied" else "Copy failed: this browser has no clipboard")

actual fun linkPrefGet(ctx: PlatformContext, type: String): String? = jsPrefGet("cloud-c3-webserver.link.$type")

actual fun linkPrefPut(ctx: PlatformContext, type: String, value: String?) = jsPrefPut("cloud-c3-webserver.link.$type", value)

actual fun shareMarkdown(ctx: PlatformContext, text: String, name: String) = jsDownload(text, name)

/** The browser's Back leaves the page; the frame it would close is a phone-only view. */
@Composable
actual fun PlatformBack(onBack: () -> Unit) {}
