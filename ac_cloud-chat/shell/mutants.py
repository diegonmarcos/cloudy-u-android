#!/usr/bin/env python3
"""Planted mutants (#2339 #2405): each breaks one rule of the shell; the unit tests must go RED. A mutant that stays green, or whose
text is no longer in the source, fails the run. CI only, after the unmutated suite is green (test-chat-shell.yml)."""
import pathlib, subprocess

SHELL = pathlib.Path(__file__).resolve().parent
SRC = SHELL / "app/src/main/java/com/mattermost/rnbeta"

MUTANTS = [  # (file, find, replace)
    ("Servers.kt", "else -> listOf(mesh, public)", "else -> listOf(public, mesh)"),
    ("Servers.kt", 'o.optBoolean("notify", true)', "true"),
    ("Servers.kt", "return all.filter { it.id !in removed }", "return all"),
    ("ShellRules.kt", 'return url.startsWith("https://") && (h == domain || h.endsWith(".$domain"))', "return h.endsWith(domain)"),
    ("ShellRules.kt", 'if (urls.none { it.substringAfter("://") == wanted }) return null', ""),
    ("ShellRules.kt", "enabled && (backgroundedAt == 0L ||", "enabled && (backgroundedAt < 0L ||"),
    ("ShellRules.kt", '"clear" -> Push.CLEAR', '"clear" -> Push.SHOW'),
    ("ShellRules.kt", 'val unread = (c.optInt("total_msg_count") - m.optInt("msg_count")).coerceAtLeast(0)', 'val unread = c.optInt("total_msg_count")'),
]

survived = []
for name, find, replace in MUTANTS:
    f = SRC / name
    text = f.read_text()
    if text.count(find) != 1:
        raise SystemExit(f"mutant no longer applies ({text.count(find)} matches): {name}: {find!r}")
    f.write_text(text.replace(find, replace))
    try:
        r = subprocess.run(["./gradlew", "--no-daemon", "--console=plain", ":app:testReleaseUnitTest"], cwd=SHELL, capture_output=True, text=True)
    finally:
        f.write_text(text)
    out = r.stdout + r.stderr
    # red must be a failed test, not a mutant that does not compile
    red = r.returncode != 0 and "FAILED" in out and "tests completed" in out
    print(f"{'RED  ' if red else 'GREEN'} {name}: {find!r} -> {replace!r}", flush=True)
    if not red:
        survived.append(name + ": " + find)
        print(out[-1500:])
if survived:
    raise SystemExit(f"mutants not killed: {survived}")
