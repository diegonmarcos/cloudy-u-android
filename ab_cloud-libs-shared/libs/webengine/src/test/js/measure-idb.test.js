// #2454 runs the script of measure.html over an in-memory origin: every IndexedDB database counts for the app it belongs to.
const fs = require('fs'), vm = require('vm'), assert = require('assert');
const html = fs.readFileSync(__dirname + '/../../main/assets/c3-webapps/measure.html', 'utf8');
const script = html.slice(html.indexOf('<script>') + 8, html.indexOf('</script>'));

// name -> { store: [[key, value]] }; 'broken' opens with an error
function origin(dbs) {
  const later = (q, f) => setTimeout(() => { f(); }, 0);
  return {
    databases: async () => Object.keys(dbs).map(name => ({ name })),
    deleteDatabase: name => { delete dbs[name]; },
    open: name => {
      const q = {};
      later(q, () => {
        if (dbs[name] === 'broken') { q.error = new Error('UnknownError'); return q.onerror(); }
        q.result = {
          objectStoreNames: Object.keys(dbs[name]),
          close() {},
          transaction: store => ({ objectStore: () => ({ openCursor: () => {
            const c = {}, rows = dbs[name][store].slice();
            let i = 0;
            const step = () => later(c, () => {
              const row = rows[i++];
              c.result = row && {
                key: row[0], value: row[1], continue: step,
                delete: () => { dbs[name][store] = dbs[name][store].filter(r => r !== row); },
              };
              c.onsuccess();
            });
            step();
            return c;
          } }) }),
        };
        q.onsuccess();
      });
      return q;
    },
  };
}

async function run(source, dbs, cmd) {
  let posted;
  const ctx = {
    URL, Blob, Response, setTimeout, ArrayBuffer,   // instanceof must see the fixture's buffers
    location: { origin: 'https://diegonmarcos.github.io' },
    fetch: async url => ({ ok: true, json: async () => url.endsWith('available.json') ? ['cloud-calc', 'cloud-me'] : null }),
    caches: { keys: async () => [] },
    localStorage: { length: 0, getItem: () => null, setItem() {} },
    navigator: { storage: { getDirectory: async () => ({ getDirectoryHandle: async () => { throw Object.assign(new Error(), { name: 'NotFoundError' }); }, removeEntry: async () => {} }) } },
    indexedDB: origin(dbs),
    c3host: { postMessage: m => { posted = JSON.parse(m); } },
  };
  vm.createContext(ctx);
  vm.runInContext(source, ctx);
  await vm.runInContext('c3run', ctx)(cmd || { op: 'measure', app: '*' });
  return Object.fromEntries(posted.raw.apps.map(a => [a.id, a]));
}

const fixture = () => ({
  'cloud-me/notes': { r: [['a', new Uint8Array(100)]] },
  'fleetdb-cloud-calc': { r: [[['t', 'k'], new Uint8Array(30)]] },
  'fleet-secrets': { keys: [['aes', 'x']], values: [
    ['cloud-me/s.secure/token', { iv: new Uint8Array(12), data: new ArrayBuffer(40) }],
    ['cloud-calc/s.secure/token', { iv: new Uint8Array(12), data: new ArrayBuffer(7) }],
  ] },
});
// 'iv' and 'data' are the two field names of a stored secret
const WANT = { 'cloud-me': 100 + 6 + 12 + 40, 'cloud-calc': 30 + 6 + 12 + 7 };

async function check(source) {
  const apps = await run(source, fixture());
  for (const [id, bytes] of Object.entries(WANT)) assert.strictEqual(apps[id].data, bytes, id);
}

(async () => {
  await check(script);
  // the mutant counts prefixed databases only
  const mutant = script.replace('for (const d of await dbNames()) await', "for (const d of (await dbNames()).filter(n => n.startsWith(id + '/'))) await");
  assert.notStrictEqual(mutant, script);
  await assert.rejects(check(mutant), 'an unprefixed database left out must fail');

  const broken = await run(script, { 'fleet-secrets': 'broken' });
  assert.ok(broken['cloud-me'].data_error, 'an unreadable database is reported, never 0');

  const dbs = fixture();
  const after = await run(script, dbs, { op: 'clear_data', app: 'cloud-me' });
  assert.strictEqual(after['cloud-me'].data, 0);
  assert.strictEqual(after['cloud-calc'].data, WANT['cloud-calc']);
  console.log('measure-idb: ok');
})().catch(e => { console.error(e); process.exit(1); });
