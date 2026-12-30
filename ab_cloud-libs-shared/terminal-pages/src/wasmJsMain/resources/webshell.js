// #2490 the browser side of the web terminals' shell: an in-page filesystem kept in IndexedDB, a single-threaded WASI preview1 host that
// runs busybox.wasm once per command (no threads, no SharedArrayBuffer), and the keyboard. Bytes cross to Kotlin as latin1 strings.
(() => {
  "use strict";
  const ALL = (1n << 30n) - 1n;
  const E = { OK: 0, BADF: 8, EXIST: 20, INVAL: 28, ISDIR: 31, NOENT: 44, NOSYS: 52, NOTDIR: 54, NOTEMPTY: 55, PERM: 63, SPIPE: 70 };
  const enc = new TextEncoder(), dec = new TextDecoder();
  const latin = (b) => { let s = ""; for (let i = 0; i < b.length; i += 32768) s += String.fromCharCode.apply(null, b.subarray(i, i + 32768)); return s; };
  const bytes = (s) => { const b = new Uint8Array(s.length); for (let i = 0; i < s.length; i++) b[i] = s.charCodeAt(i) & 255; return b; };

  let inode = 1;
  const now = () => BigInt(Date.now()) * 1000000n;
  const newDir = () => ({ dir: true, kids: new Map(), mtime: now(), ino: inode++ });
  const newFile = () => ({ dir: false, data: new Uint8Array(0), size: 0, mtime: now(), ino: inode++ });
  let root = newDir();

  const parts = (path) => {
    const out = [];
    for (const p of path.split("/")) {
      if (p === "" || p === ".") continue;
      if (p === "..") out.pop(); else out.push(p);
    }
    return out;
  };
  const lookup = (path) => {
    let node = root;
    for (const p of parts(path)) {
      if (!node.dir) return null;
      node = node.kids.get(p);
      if (!node) return null;
    }
    return node;
  };
  // the directory a path is in, and the name in it
  const parent = (path) => {
    const all = parts(path), name = all.pop();
    const dir = lookup("/" + all.join("/"));
    return name !== undefined && dir && dir.dir ? [dir, name] : null;
  };
  const writeAt = (node, at, chunk) => {
    const end = at + chunk.length;
    if (end > node.data.length) {
      const grown = new Uint8Array(Math.max(end, node.data.length * 2, 64));
      grown.set(node.data.subarray(0, node.size));
      node.data = grown;
    }
    if (at > node.size) node.data.fill(0, node.size, at);
    node.data.set(chunk, at);
    node.size = Math.max(node.size, end);
    node.mtime = now();
  };

  // ---- persistence
  const idb = (mode, run) => new Promise((done, fail) => {
    const open = indexedDB.open("fleet-shell", 1);
    open.onupgradeneeded = () => open.result.createObjectStore("fs");
    open.onerror = () => fail(open.error);
    open.onsuccess = () => {
      const tx = open.result.transaction("fs", mode);
      const request = run(tx.objectStore("fs"));
      tx.oncomplete = () => { open.result.close(); done(request.result); };
      tx.onerror = () => fail(tx.error);
    };
  });
  const trimmed = (node) => node.dir
    ? { dir: true, mtime: node.mtime, ino: node.ino, kids: new Map([...node.kids].map(([n, k]) => [n, trimmed(k)])) }
    : { dir: false, mtime: node.mtime, ino: node.ino, size: node.size, data: node.data.slice(0, node.size) };
  const highest = (node) => node.dir ? [...node.kids.values()].reduce((m, k) => Math.max(m, highest(k)), node.ino) : node.ino;
  let saving = null;
  const save = () => {
    clearTimeout(saving);
    saving = setTimeout(() => idb("readwrite", (s) => s.put(trimmed(root), "tree")).catch((e) => console.warn("shell files not saved: " + e)), 200);
  };

  // ---- one program run under WASI preview1
  let module = null;
  const run = (argv, env, cwd, stdin, tty) => {
    let memory;
    const view = () => new DataView(memory.buffer);
    const mem = (at, len) => new Uint8Array(memory.buffer, at, len);
    const str = (at, len) => dec.decode(mem(at, len).slice());
    const out = [], err = [];
    const fds = new Map([
      [0, { node: null, pos: 0 }], [1, { sink: out }], [2, { sink: err }],
      [3, { node: root, path: "/", preopen: "/" }],
    ]);
    let next = 4;
    const at = (fd, ptr, len) => { const d = fds.get(fd); return d && d.node && d.node.dir ? "/" + parts(d.path + "/" + str(ptr, len)).join("/") : null; };
    const strings = (list, ptrs, buf) => {
      for (const s of list) {
        const b = enc.encode(s);
        view().setUint32(ptrs, buf, true);
        mem(buf, b.length).set(b);
        view().setUint8(buf + b.length, 0);
        ptrs += 4;
        buf += b.length + 1;
      }
      return E.OK;
    };
    const sizes = (list, count, size) => {
      view().setUint32(count, list.length, true);
      view().setUint32(size, list.reduce((n, s) => n + enc.encode(s).length + 1, 0), true);
      return E.OK;
    };
    const filetype = (d) => d.node ? (d.node.dir ? 3 : 4) : 2;
    const filestat = (ptr, node, type) => {
      const v = view();
      mem(ptr, 64).fill(0);
      v.setBigUint64(ptr + 8, BigInt(node ? node.ino : 0), true);
      v.setUint8(ptr + 16, type);
      v.setBigUint64(ptr + 24, 1n, true);
      v.setBigUint64(ptr + 32, BigInt(node && !node.dir ? node.size : 0), true);
      const t = node ? node.mtime : now();
      for (const o of [40, 48, 56]) v.setBigUint64(ptr + o, t, true);
      return E.OK;
    };
    const vectors = (ptr, count, each) => {
      let total = 0;
      for (let i = 0; i < count; i++) {
        const base = view().getUint32(ptr + i * 8, true), len = view().getUint32(ptr + i * 8 + 4, true);
        const n = each(base, len);
        total += n;
        if (n < len) break;
      }
      return total;
    };
    const reading = (d, from, iovs, count) => {
      const source = d.node ? d.node.data.subarray(0, d.node.size) : stdin;
      let pos = from;
      const total = vectors(iovs, count, (base, len) => {
        const n = Math.max(0, Math.min(len, source.length - pos));
        mem(base, n).set(source.subarray(pos, pos + n));
        pos += n;
        return n;
      });
      return total;
    };
    const writing = (d, from, iovs, count) => vectors(iovs, count, (base, len) => {
      const chunk = mem(base, len).slice();
      if (d.sink) d.sink.push(chunk); else { writeAt(d.node, from, chunk); from += len; }
      return len;
    });
    const list = [...argv], vars = env;
    const wasi = {
      args_get: (p, b) => strings(list, p, b),
      args_sizes_get: (c, s) => sizes(list, c, s),
      environ_get: (p, b) => strings(vars, p, b),
      environ_sizes_get: (c, s) => sizes(vars, c, s),
      clock_res_get: (id, p) => { view().setBigUint64(p, 1000000n, true); return E.OK; },
      clock_time_get: (id, precision, p) => { view().setBigUint64(p, id === 0 ? now() : BigInt(Math.round(performance.now() * 1e6)), true); return E.OK; },
      random_get: (p, n) => { for (let i = 0; i < n; i += 65536) { const c = crypto.getRandomValues(new Uint8Array(Math.min(65536, n - i))); mem(p + i, c.length).set(c); } return E.OK; },
      proc_exit: (code) => { throw { exit: code }; },
      sched_yield: () => E.OK,
      fd_advise: () => E.OK,
      fd_datasync: () => E.OK,
      fd_sync: () => E.OK,
      fd_fdstat_set_flags: (fd, flags) => { const d = fds.get(fd); if (!d) return E.BADF; d.append = (flags & 1) !== 0; return E.OK; },
      fd_close: (fd) => fds.delete(fd) ? E.OK : E.BADF,
      fd_renumber: (from, to) => { const d = fds.get(from); if (!d) return E.BADF; fds.set(to, d); fds.delete(from); return E.OK; },
      fd_fdstat_get: (fd, p) => {
        const d = fds.get(fd);
        if (!d) return E.BADF;
        const v = view();
        mem(p, 24).fill(0);
        // a terminal is a character device that cannot seek; anything else redirected reads as a file
        const terminal = !d.node && fd < 3 && tty;
        v.setUint8(p, d.node || terminal ? filetype(d) : 4);
        v.setUint16(p + 2, d.append ? 1 : 0, true);
        v.setBigUint64(p + 8, terminal ? ALL & ~36n : ALL, true);
        v.setBigUint64(p + 16, ALL, true);
        return E.OK;
      },
      fd_filestat_get: (fd, p) => { const d = fds.get(fd); return d ? filestat(p, d.node, filetype(d)) : E.BADF; },
      fd_filestat_set_size: (fd, size) => {
        const d = fds.get(fd);
        if (!d || !d.node || d.node.dir) return E.BADF;
        const n = Number(size);
        if (n > d.node.size) writeAt(d.node, n, new Uint8Array(0)); else d.node.size = n;
        return E.OK;
      },
      fd_filestat_set_times: () => E.OK,
      fd_prestat_get: (fd, p) => {
        const d = fds.get(fd);
        if (!d || !d.preopen) return E.BADF;
        view().setUint32(p, 0, true);
        view().setUint32(p + 4, d.preopen.length, true);
        return E.OK;
      },
      fd_prestat_dir_name: (fd, p, len) => { const d = fds.get(fd); if (!d || !d.preopen) return E.BADF; mem(p, len).set(enc.encode(d.preopen).subarray(0, len)); return E.OK; },
      fd_read: (fd, iovs, count, read) => {
        const d = fds.get(fd);
        if (!d || d.sink) return E.BADF;
        if (d.node && d.node.dir) return E.ISDIR;
        const n = reading(d, d.pos, iovs, count);
        d.pos += n;
        view().setUint32(read, n, true);
        return E.OK;
      },
      fd_pread: (fd, iovs, count, offset, read) => {
        const d = fds.get(fd);
        if (!d || !d.node || d.node.dir) return E.BADF;
        view().setUint32(read, reading(d, Number(offset), iovs, count), true);
        return E.OK;
      },
      fd_write: (fd, iovs, count, written) => {
        const d = fds.get(fd);
        if (!d || !(d.sink || d.node && !d.node.dir)) return E.BADF;
        const from = d.node ? (d.append ? d.node.size : d.pos) : 0;
        const n = writing(d, from, iovs, count);
        if (d.node) d.pos = from + n;
        view().setUint32(written, n, true);
        return E.OK;
      },
      fd_pwrite: (fd, iovs, count, offset, written) => {
        const d = fds.get(fd);
        if (!d || !d.node || d.node.dir) return E.BADF;
        view().setUint32(written, writing(d, Number(offset), iovs, count), true);
        return E.OK;
      },
      fd_seek: (fd, offset, whence, p) => {
        const d = fds.get(fd);
        if (!d) return E.BADF;
        if (d.sink || !d.node && tty) return E.SPIPE;
        const size = d.node ? d.node.size : stdin.length;
        const pos = Number(offset) + (whence === 0 ? 0 : whence === 1 ? d.pos : size);
        if (pos < 0) return E.INVAL;
        d.pos = pos;
        view().setBigUint64(p, BigInt(pos), true);
        return E.OK;
      },
      fd_tell: (fd, p) => { const d = fds.get(fd); if (!d) return E.BADF; view().setBigUint64(p, BigInt(d.pos || 0), true); return E.OK; },
      fd_readdir: (fd, buf, len, cookie, used) => {
        const d = fds.get(fd);
        if (!d || !d.node || !d.node.dir) return E.NOTDIR;
        const entries = [[".", d.node], ["..", lookup(d.path + "/..")], ...d.node.kids];
        let filled = 0;
        for (let i = Number(cookie); i < entries.length && filled < len; i++) {
          const [name, node] = entries[i], b = enc.encode(name);
          const entry = new Uint8Array(24 + b.length), v = new DataView(entry.buffer);
          v.setBigUint64(0, BigInt(i + 1), true);
          v.setBigUint64(8, BigInt(node.ino), true);
          v.setUint32(16, b.length, true);
          v.setUint8(20, node.dir ? 3 : 4);
          entry.set(b, 24);
          const n = Math.min(entry.length, len - filled);
          mem(buf + filled, n).set(entry.subarray(0, n));
          filled += n;
        }
        view().setUint32(used, filled, true);
        return E.OK;
      },
      path_open: (fd, lookupflags, ptr, len, oflags, base, inheriting, fdflags, opened) => {
        const path = at(fd, ptr, len);
        if (path === null) return E.BADF;
        let node = lookup(path);
        if (node && (oflags & 1) && (oflags & 4)) return E.EXIST;
        if (!node) {
          if (!(oflags & 1)) return E.NOENT;
          const p = parent(path);
          if (!p) return E.NOENT;
          node = newFile();
          p[0].kids.set(p[1], node);
          p[0].mtime = now();
        }
        if ((oflags & 2) && !node.dir) return E.NOTDIR;
        if ((oflags & 8) && !node.dir) { node.size = 0; node.mtime = now(); }
        fds.set(next, { node, path, pos: 0, append: (fdflags & 1) !== 0 });
        view().setUint32(opened, next++, true);
        return E.OK;
      },
      path_filestat_get: (fd, flags, ptr, len, p) => {
        const path = at(fd, ptr, len);
        if (path === null) return E.BADF;
        const node = lookup(path);
        return node ? filestat(p, node, node.dir ? 3 : 4) : E.NOENT;
      },
      path_filestat_set_times: (fd, flags, ptr, len) => {
        const path = at(fd, ptr, len), node = path === null ? null : lookup(path);
        if (!node) return E.NOENT;
        node.mtime = now();
        return E.OK;
      },
      path_create_directory: (fd, ptr, len) => {
        const path = at(fd, ptr, len);
        if (path === null) return E.BADF;
        if (lookup(path)) return E.EXIST;
        const p = parent(path);
        if (!p) return E.NOENT;
        p[0].kids.set(p[1], newDir());
        return E.OK;
      },
      path_remove_directory: (fd, ptr, len) => {
        const path = at(fd, ptr, len), node = path === null ? null : lookup(path);
        if (!node) return E.NOENT;
        if (!node.dir) return E.NOTDIR;
        if (node.kids.size) return E.NOTEMPTY;
        const p = parent(path);
        if (!p) return E.PERM;
        p[0].kids.delete(p[1]);
        return E.OK;
      },
      path_unlink_file: (fd, ptr, len) => {
        const path = at(fd, ptr, len), node = path === null ? null : lookup(path);
        if (!node) return E.NOENT;
        if (node.dir) return E.ISDIR;
        const p = parent(path);
        p[0].kids.delete(p[1]);
        return E.OK;
      },
      path_rename: (fd, ptr, len, toFd, toPtr, toLen) => {
        const from = at(fd, ptr, len), to = at(toFd, toPtr, toLen);
        if (from === null || to === null) return E.BADF;
        const node = lookup(from), a = parent(from), b = parent(to);
        if (!node || !a || !b) return E.NOENT;
        if (node.dir && (to + "/").startsWith(from + "/")) return from === to ? E.OK : E.INVAL;
        const target = b[0].kids.get(b[1]);
        if (target && target !== node) {
          if (target.dir && !node.dir) return E.ISDIR;
          if (!target.dir && node.dir) return E.NOTDIR;
          if (target.dir && target.kids.size) return E.NOTEMPTY;
        }
        a[0].kids.delete(a[1]);
        b[0].kids.set(b[1], node);
        return E.OK;
      },
      path_readlink: () => E.INVAL,   // there are no links here
    };
    const imports = {};
    for (const i of WebAssembly.Module.imports(module)) {
      (imports[i.module] ||= {})[i.name] = wasi[i.name] || (() => E.NOSYS);
    }
    let status = 0;
    try {
      const instance = new WebAssembly.Instance(module, imports);
      memory = instance.exports.memory;
      instance.exports._start();
    } catch (e) {
      if (e && e.exit !== undefined) status = e.exit;
      else { status = 134; err.push(enc.encode(argv[0] + ": " + e.message + "\n")); }
    }
    save();
    const join = (chunks) => chunks.map(latin).join("");
    return { status, out: join(out), err: join(err) };
  };

  // ---- the keyboard: a hidden textarea, so phones raise theirs
  const KEYS = {
    Enter: "\r", Backspace: "\x7f", Tab: "\t", Escape: "\x1b", ArrowUp: "\x1b[A", ArrowDown: "\x1b[B", ArrowRight: "\x1b[C", ArrowLeft: "\x1b[D",
    Home: "\x1b[H", End: "\x1b[F", Delete: "\x1b[3~",
  };
  let sink = () => {}, active = false;
  const area = document.createElement("textarea");
  area.id = "term-input";
  area.setAttribute("autocapitalize", "off");
  area.setAttribute("autocomplete", "off");
  area.setAttribute("spellcheck", "false");
  area.style.cssText = "position:fixed;left:0;bottom:0;width:1px;height:1px;opacity:0;border:0;padding:0";
  area.addEventListener("keydown", (e) => {
    let send = KEYS[e.key];
    if (e.ctrlKey && !e.altKey && e.key.length === 1) {
      const k = e.key.toLowerCase();
      if (k === "v") return;   // paste stays the browser's
      if (k >= "a" && k <= "z") send = String.fromCharCode(k.charCodeAt(0) - 96);
    }
    if (send === undefined) return;
    e.preventDefault();
    sink(send);
  });
  area.addEventListener("input", (e) => {
    if (e.isComposing) return;
    const text = area.value.replace(/\n/g, "\r");
    area.value = "";
    if (text) sink(text);
  });
  area.addEventListener("compositionend", () => { const text = area.value; area.value = ""; if (text) sink(text); });
  window.addEventListener("pointerup", () => { if (active) setTimeout(() => area.focus({ preventScroll: true }), 0); }, true);
  document.body.appendChild(area);

  const font = (file) => fetch(file).then((r) => r.ok ? r.arrayBuffer() : Promise.reject(new Error(file + " " + r.status))).then((b) => latin(new Uint8Array(b)));
  let fonts = ["", ""], last = null;

  window.fleetShell = {
    // resolved once the files are back and busybox is compiled; without it the shell has its builtins only
    ready: Promise.all([
      idb("readonly", (s) => s.get("tree")).then((tree) => { if (tree) { root = tree; inode = highest(tree) + 1; } })
        .catch((e) => console.warn("shell files not restored: " + e)),
      fetch("busybox.wasm").then((r) => r.arrayBuffer()).then((b) => WebAssembly.compile(b)).then((m) => { module = m; })
        .catch((e) => console.error("busybox.wasm did not load: " + e)),
      font("mono.ttf").then((s) => { fonts[0] = s; }).catch((e) => console.error(e.message)),
      font("mono-bold.ttf").then((s) => { fonts[1] = s; }).catch((e) => console.error(e.message)),
    ]).then(() => {
      for (const dir of ["/bin", "/dev", "/home", "/home/web", "/tmp"]) if (!lookup(dir)) { const p = parent(dir); if (p) p[0].kids.set(p[1], newDir()); }
      if (!lookup("/dev/null")) lookup("/dev").kids.set("null", newFile());
    }),
    loaded: () => module !== null,
    font: (bold) => fonts[bold ? 1 : 0],
    // argv and env arrive NUL-separated
    run: (argv, env, cwd, stdin, tty) => { last = run(argv.split("\0"), env ? env.split("\0") : [], cwd, bytes(stdin), tty); return last.status; },
    out: () => last.out,
    err: () => last.err,
    isDir: (path) => !!lookup(path)?.dir,
    list: (path) => { const n = lookup(path); return n && n.dir ? [...n.kids.keys()].join("\0") : ""; },
    read: (path) => { const n = lookup(path); return n && !n.dir ? latin(n.data.subarray(0, n.size)) : null; },
    write: (path, data, append) => {
      let node = lookup(path);
      if (!node) { const p = parent(path); if (!p) return false; node = newFile(); p[0].kids.set(p[1], node); }
      if (node.dir) return false;
      if (!append) node.size = 0;
      writeAt(node, node.size, bytes(data));
      save();
      return true;
    },
    onInput: (f) => { sink = f; },
    active: (on) => { active = on; if (on) area.focus({ preventScroll: true }); else area.blur(); },
    keyboard: () => { if (document.activeElement === area) area.blur(); else area.focus({ preventScroll: true }); },
  };
})();
