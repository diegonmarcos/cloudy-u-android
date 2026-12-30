// #2490 the built busybox.wasm under node's WASI: each applet the web shell relies on answers with its output and exit code.
import fs from "node:fs";
import os from "node:os";
import path from "node:path";
import { WASI } from "node:wasi";

const module = await WebAssembly.compile(fs.readFileSync(process.argv[2]));
const dir = fs.mkdtempSync(path.join(os.tmpdir(), "bb-"));
fs.writeFileSync(path.join(dir, "f"), "b\na\nb\n");
let failed = 0;
async function run(argv, stdin, status, out) {
  const io = ["in", "out"].map((n) => path.join(dir, "." + n));
  fs.writeFileSync(io[0], stdin);
  fs.writeFileSync(io[1], "");
  const fds = [fs.openSync(io[0], "r"), fs.openSync(io[1], "w")];
  const wasi = new WASI({ version: "preview1", args: argv, env: { PWD: "/" }, preopens: { "/": dir }, stdin: fds[0], stdout: fds[1], stderr: 2, returnOnExit: true });
  const code = wasi.start(await WebAssembly.instantiate(module, wasi.getImportObject()));
  fds.forEach((fd) => fs.closeSync(fd));
  const got = fs.readFileSync(io[1], "utf8");
  const ok = code === status && (out === null || got === out);
  if (!ok) failed++;
  console.log(`${ok ? "ok  " : "FAIL"} ${argv.join(" ")} -> ${code} ${JSON.stringify(got)}`);
}
await run(["echo", "a", "b"], "", 0, "a b\n");
await run(["wc", "-w"], "a b\n", 0, "2\n");
await run(["ls", "-1", "/"], "", 0, null);
await run(["cat", "/f"], "", 0, "b\na\nb\n");
await run(["sort", "-u", "/f"], "", 0, "a\nb\n");
await run(["grep", "-c", "b", "/f"], "", 0, "2\n");
await run(["sed", "s/a/z/", "/f"], "", 0, "b\nz\nb\n");
await run(["awk", "{n++} END {print n}", "/f"], "", 0, "3\n");
await run(["mkdir", "/d"], "", 0, "");
await run(["cp", "/f", "/d/g"], "", 0, "");
await run(["find", "/d", "-type", "f"], "", 0, "/d/g\n");
await run(["test", "-d", "/nope"], "", 1, "");
console.log(JSON.stringify(WebAssembly.Module.imports(module).map((i) => i.name)));
process.exit(failed ? 1 : 0);
