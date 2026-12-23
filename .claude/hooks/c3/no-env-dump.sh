#!/bin/bash
# PreToolUse (Bash and the fleet MCP router): refuse commands that print environment VALUES of a container or process into the
# transcript. Names are fine: `... | cut -d= -f1`. The command is parsed like a shell would (quotes, pipes, substitutions) and
# followed through sudo, ssh, sh -c, docker exec and friends, so a string that merely mentions `docker inspect` is not blocked.
exec node -e "$(cat <<'JS'
let raw = "";
process.stdin.on("data", (d) => (raw += d)).on("end", () => {
  let why;
  try { for (const c of commands(JSON.parse(raw).tool_input || {})) why = why || scan(c, false, 0); } catch (e) { process.exit(0); }
  if (!why) process.exit(0);
  console.error("BLOCKED by c3-infra hook no-env-dump: " + why + " prints environment values (secrets end up in transcripts). " +
    "List names only (`... | cut -d= -f1`), count them (`grep -c`), or use `docker inspect --format` without .Config.Env.");
  process.exit(2);
});

// Bash: tool_input.command. Router: tool_input.args.{command,cmd,script}, at any depth.
function commands(input) {
  const out = [];
  (function walk(v, key, depth) {
    if (typeof v === "string") { if (/^(command|cmd|script)$/.test(key)) out.push(v); return; }
    if (Array.isArray(v) && /^(command|cmd)$/.test(key) && v.every((x) => typeof x === "string")) { out.push(v.join(" ")); return; }
    if (v && typeof v === "object" && depth < 5) for (const k of Object.keys(v)) walk(v[k], k, depth + 1);
  })(input, "", 0);
  return out;
}

// -> [{stages:[{argv, redirs, heredoc}], subs:[text]}]
function parse(text) {
  const pipelines = [], pending = [];
  let stages = [], argv = [], redirs = [], subs = [], word = null, redirect = false, heredocNext = false, i = 0;
  const add = (s) => (word = (word || "") + s);
  const endWord = () => {
    if (word === null) return;
    if (heredocNext) { pending.push({ tag: word, stage: argv, body: null }); heredocNext = false; }
    else if (redirect) { redirs.push(word); redirect = false; }
    else argv.push(word);
    word = null;
  };
  const endStage = () => { endWord(); if (argv.length || redirs.length) stages.push({ argv, redirs }); argv = []; redirs = []; };
  const endPipeline = () => { endStage(); if (stages.length || subs.length) pipelines.push({ stages, subs }); stages = []; subs = []; };
  const closing = (from) => { // index of the ) closing the $( that starts at `from`
    let depth = 1, q = "";
    for (let j = from; j < text.length; j++) {
      const c = text[j];
      if (c === "\\" && q !== "'") { j++; continue; }
      if (q) { if (c === q) q = ""; continue; }
      if (c === "'" || c === '"') q = c; else if (c === "(") depth++; else if (c === ")" && --depth === 0) return j;
    }
    return text.length;
  };
  const substitution = () => {
    if (text[i] === "$" && text[i + 1] === "(") { const j = closing(i + 2); subs.push(text.slice(i + 2, j)); add("$()"); i = j + 1; return true; }
    if (text[i] === "`") { let j = text.indexOf("`", i + 1); if (j < 0) j = text.length; subs.push(text.slice(i + 1, j)); add("$()"); i = j + 1; return true; }
    return false;
  };
  while (i < text.length) {
    const c = text[i];
    if (c === "'") { let j = text.indexOf("'", i + 1); if (j < 0) j = text.length; add(text.slice(i + 1, j)); i = j + 1; continue; }
    if (c === '"') {
      add(""); i++;
      while (i < text.length && text[i] !== '"') {
        if (text[i] === "\\" && /["\\$`\n]/.test(text[i + 1] || "")) { add(text[i + 1]); i += 2; }
        else if (!substitution()) add(text[i++]);
      }
      i++; continue;
    }
    if (c === "\\") { if (text[i + 1] !== "\n") add(text[i + 1] || ""); i += 2; continue; }
    if (substitution()) continue;
    if (c === "#" && word === null) { while (i < text.length && text[i] !== "\n") i++; continue; }
    if (c === "<" && text[i + 1] === "<" && text[i + 2] !== "<") { endWord(); heredocNext = true; i += 2; if (text[i] === "-") i++; continue; }
    if (c === ">" || c === "<") { if (/^\d*$/.test(word || "")) word = null; endWord(); redirect = true; i++; while (/[>&<]/.test(text[i] || "")) i++; continue; }
    if (c === "|" && text[i + 1] !== "|") { endStage(); i += text[i + 1] === "&" ? 2 : 1; continue; }
    if (c === "\n" && pending.some((h) => h.body === null)) {
      endPipeline(); i++;
      for (const h of pending.filter((x) => x.body === null)) {
        const lines = [];
        while (i < text.length) {
          let j = text.indexOf("\n", i); if (j < 0) j = text.length;
          const line = text.slice(i, j); i = j + 1;
          if (line.trim() === h.tag) break;
          lines.push(line);
        }
        h.body = lines.join("\n");
      }
      continue;
    }
    if (c === ";" || c === "\n" || c === "&" || c === "(" || c === ")" || (c === "|" && text[i + 1] === "|")) { endPipeline(); i += text[i + 1] === c && (c === "&" || c === "|") ? 2 : 1; continue; }
    if (c === " " || c === "\t") { endWord(); i++; continue; }
    add(c); i++;
  }
  endPipeline();
  for (const h of pending) if (h.body) for (const p of pipelines) for (const s of p.stages) if (s.argv === h.stage) s.heredoc = h.body;
  return pipelines;
}

const base = (w) => (w || "").split("/").pop();
const SECRET = /PASSWORD|PASSWD|_PASS\b|TOKEN|SECRET|APIKEY|API_KEY|_KEY\b|CREDENTIAL|PRIVATE/i;

// a stage whose output carries no values: names, counts or a yes/no
function namesOnly(argv) {
  const cmd = base(argv[0]), rest = argv.slice(1), all = rest.join(" ");
  if (cmd === "cut") return /(^| )-d ?=( |$)|--delimiter==/.test(all) && /(^| )(-f ?1|--fields=1)( |$)/.test(all);
  if (cmd === "awk") return /-F ?=/.test(all) && /\{ *print \$1 *\}/.test(all) && !/\$0|\$2/.test(all);
  if (cmd === "sed") return rest.some((a) => /^s(.)=\.\*\1\1g?$/.test(a));
  if (cmd === "grep") return rest.some((a) => /^-[a-zA-Z]*[cql]/.test(a) || a === "--count" || a === "--quiet");
  return cmd === "wc";
}

// why this simple command prints environment values, or null; follows wrappers
function inspect(argv, redirs, heredoc, depth) {
  if (depth > 6) return null;
  const go = (a, r) => inspect(a, r || [], heredoc, depth + 1);
  const str = (s) => scan(s, false, depth + 1);
  let a = argv.slice();
  while (a.length && (/^[A-Za-z_]\w*=/.test(a[0]) || ["if", "then", "else", "do", "while", "until", "!", "{"].includes(a[0]))) a.shift();
  if (!a.length) return null;
  const cmd = base(a[0]), rest = a.slice(1);
  const skip = (args, takesValue) => { let k = 0; while (k < args.length && args[k].startsWith("-")) { if (args[k] === "--") return args.slice(k + 1); k += takesValue.test(args[k]) ? 2 : 1; } return args.slice(k); };

  const environ = (w) => /\/proc\/[\w*${}?.\[\]-]+(\/task\/[\w*]+)?\/environ\b/.test(w);
  if (!["ls", "stat", "test", "[", "echo", "printf", "git"].includes(cmd)) {
    let words = rest.concat(redirs);
    if (["grep", "rg", "egrep", "fgrep"].includes(cmd)) { const k = words.findIndex((w) => !w.startsWith("-")); words = words.filter((_, n) => n !== k); }
    if (words.some(environ)) return "reading /proc/<pid>/environ";
  }
  if (["cat", "grep", "egrep", "rg", "head", "tail", "less", "more", "sed", "awk", "sort", "strings"].includes(cmd) && !namesOnly(a)) {
    const files = rest.concat(redirs).filter((w) => /(^|\/)(\.env|[\w.-]*secrets?[\w.-]*\.env)$/.test(w));
    if (files.length) return "reading " + files[0];
  }
  if (cmd === "ps" && rest.length && /^[a-df-z]*e[a-z]*$/.test(rest[0])) return "`ps e`";
  if (cmd === "printenv") return rest.length && rest.every((n) => !SECRET.test(n)) && rest.some((n) => !n.startsWith("-")) ? null : "`printenv`";
  if (cmd === "env") {
    let k = 0;
    while (k < rest.length && (rest[k].startsWith("-") || /^[A-Za-z_]\w*=/.test(rest[k]))) k += /^-(u|C|S)$/.test(rest[k]) ? 2 : 1;
    return k >= rest.length ? "`env`" : go(rest.slice(k), redirs);
  }
  if (cmd === "set" && !rest.length) return "bare `set`";
  if ((cmd === "export" || cmd === "declare" || cmd === "typeset") && rest.every((x) => /^-[px]+$/.test(x))) return "`" + cmd + "` listing";
  if (cmd === "echo" || cmd === "printf") {
    if (redirs.length) return null;
    const v = rest.join(" ").match(/\$\{?([A-Za-z_]\w*)\}?/g) || [];
    const hit = v.find((x) => SECRET.test(x) && !x.startsWith("${#"));
    return hit && !/\$\{[#!]?\w+[:+#%\/-]/.test(rest.join(" ")) ? "printing " + hit : null;
  }

  if (cmd === "docker" || cmd === "podman" || cmd === "docker-compose") {
    let d = cmd === "docker-compose" ? ["compose", ...rest] : skip(rest, /^(-H|--host|--context|-l|--log-level)$/);
    if (d[0] === "container") d = d.slice(1);
    if (d[0] === "compose") {
      const c = skip(d.slice(1), /^(-f|--file|-p|--project-name|--project-directory|--env-file|--profile)$/);
      if (c[0] === "config" || c[0] === "convert") return c.some((x) => /^(--no-interpolate|--services|--volumes|--images|--profiles|--hash|-q|--quiet|--networks|--variables)/.test(x)) ? null : "`docker compose config` without --no-interpolate";
      if (c[0] === "exec" || c[0] === "run") return go(skip(c.slice(1), /^(-e|--env|-u|--user|-w|--workdir|--entrypoint|-v|--volume|--name|--index)$/).slice(1), redirs);
      return null;
    }
    if (d[0] === "inspect" || (["image", "service", "task"].includes(d[0]) && d[1] === "inspect")) {
      const formats = [];
      d.forEach((x, k) => {
        if (x === "-f" || x === "--format") formats.push(d[k + 1] || "");
        else if (/^(--format=|-f=)/.test(x)) formats.push(x.slice(x.indexOf("=") + 1));
      });
      const safe = formats.length && formats.every((f) => /\{\{/.test(f) && !/\.Env\b|\.ContainerSpec\b|\{\{-? *(json +)?\.(Config|Spec)? *-?\}\}/.test(f));
      return safe ? null : "`docker inspect` without a --format that leaves out .Config.Env";
    }
    if (d[0] === "exec") return go(skip(d.slice(1), /^(-e|--env|-u|--user|-w|--workdir|--env-file|--detach-keys)$/).slice(1), redirs);
    if (d[0] === "run") { const k = d.findIndex((x) => x === "env" || x === "printenv"); return k < 0 ? null : go(d.slice(k), redirs); }
    return null;
  }

  if (/^(sh|bash|zsh|dash|ash)$/.test(cmd)) {
    const k = rest.findIndex((x) => /^-[a-z]*c$/.test(x));
    if (k >= 0) return str(rest[k + 1] || "");
    return heredoc ? str(heredoc) : null;
  }
  if (cmd === "ssh") {
    const h = skip(rest, /^-[bcDEeFIiJLlmOopQRSWw]$/).slice(1);
    return h.length ? (/^(sh|bash)$/.test(h[h.length - 1]) && heredoc ? str(heredoc) : str(h.join(" "))) : heredoc ? str(heredoc) : null;
  }
  if (cmd === "gcloud") { const k = rest.findIndex((x) => x === "--command" || x.startsWith("--command=")); return k < 0 ? null : str(rest[k].includes("=") ? rest[k].slice(10) : rest[k + 1] || ""); }
  if (cmd === "kubectl" && rest.includes("exec")) { const k = rest.indexOf("--"); return k < 0 ? null : go(rest.slice(k + 1), redirs); }
  if (cmd === "eval") return str(rest.join(" "));
  if (cmd === "su") { const k = rest.indexOf("-c"); return k < 0 ? null : str(rest[k + 1] || ""); }
  if (cmd === "flock") { const k = rest.indexOf("-c"); if (k >= 0) return str(rest[k + 1] || ""); return go(skip(rest, /^-[wE]$/).slice(1), redirs); }
  if (cmd === "timeout") return go(skip(rest, /^(-s|-k|--signal|--kill-after)$/).slice(1), redirs);
  if (["sudo", "nohup", "time", "nice", "setsid", "stdbuf", "command", "exec", "xargs", "nsenter", "ionice"].includes(cmd))
    return go(skip(rest, /^(-u|-g|-n|-t|-I|-L|-P|-C|-h|-p)$/), redirs);
  return null;
}

// safe = the output of this whole text is already reduced to names further down
function scan(text, safe, depth) {
  if (depth > 6) return null;
  for (const { stages, subs } of parse(text)) {
    for (let k = 0; k < stages.length; k++) {
      const down = stages.slice(k + 1);
      const reduced = safe || (down.some((s) => namesOnly(s.argv)) && !down.some((s) => base(s.argv[0]) === "tee"));
      // `echo "$TOKEN" | some-login` hands the value to a program; piped into a printer it still shows
      const fed = /^(echo|printf)$/.test(base(stages[k].argv[0])) && down.length && !down.some((s) => /^(cat|tee|base64|xxd|od|head|tail|grep|sed|awk|tr|rev|fold|sort)$/.test(base(s.argv[0])));
      if (!reduced && !fed) { const why = inspect(stages[k].argv, stages[k].redirs, stages[k].heredoc, depth); if (why) return why; }
    }
    for (const s of subs) { const why = scan(s, false, depth + 1); if (why) return why; }
  }
  return null;
}
JS
)"
