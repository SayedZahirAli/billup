import test from 'node:test';
import assert from 'node:assert/strict';
import vm from 'node:vm';
import { readFileSync } from 'node:fs';
import { handleSync } from '../lib/sync.js';

// core.js is a plain browser script, so it is loaded here the way a browser would run it.
const sandbox = { module: { exports: {} } };
vm.runInNewContext(readFileSync(new URL('../public/core.js', import.meta.url), 'utf8'), sandbox);
const { Model, parseCsv, toCsv } = sandbox.module.exports;

function memStore() {
  const records = new Map();
  const counters = { change: 0, bill: 0 };
  return {
    async get(kind, id) { const r = records.get(`${kind}:${id}`); return r ? { data: structuredClone(r.data), updatedAt: r.updatedAt } : null; },
    async put(kind, id, data, updatedAt) { records.set(`${kind}:${id}`, { kind, data: structuredClone(data), updatedAt, ts: ++counters.change }); },
    async numberTaken(n, id) { return [...records.values()].some((r) => r.kind === 'bill' && r.data.id !== id && r.data.number === n && !r.data.deleted); },
    async nextNumber() { return ++counters.bill; },
    async bumpCounter(n) { counters.bill = Math.max(counters.bill, n); },
    async changedSince(since) { return [...records.values()].filter((r) => r.ts > since).sort((a, b) => a.ts - b.ts).map((r) => ({ kind: r.kind, data: structuredClone(r.data) })); },
    async cursor() { return Math.max(0, ...[...records.values()].map((r) => r.ts)); },
  };
}

// a clock we control, so two "devices" never produce the same id
const clock = (start) => { let t = start; return () => (t += 7); };
const device = (start) => new Model(null, clock(start));
const post = (store) => (req) => handleSync(store, JSON.parse(JSON.stringify(req)));

test('web client: new bill gets a number from the server', async () => {
  const s = memStore();
  const web = device(1_000_000);
  web.addProduct({ name: 'Ball', purchase: 5, price: 10, from: 'A' });
  const b = web.saveBill([{ name: 'Ball', price: 10, qty: 2 }], null);
  assert.equal(b.number, 0);
  await web.sync(post(s));
  assert.equal(web.bills[0].number, 1);
  assert.equal(web.products.length, 1);
});

test('web and phone share one bill series and see each other\'s data', async () => {
  const s = memStore();
  const web = device(1_000_000), phone = device(2_000_000);
  web.addProduct({ name: 'Bat', purchase: 1, price: 3, from: '' });
  web.saveBill([{ name: 'Bat', price: 3, qty: 1 }], null);
  await web.sync(post(s));
  await phone.sync(post(s));
  assert.equal(phone.products.length, 1);
  assert.equal(phone.bills[0].number, 1);
  phone.saveBill([{ name: 'Bat', price: 3, qty: 4 }], null);
  await phone.sync(post(s));
  await web.sync(post(s));
  assert.deepEqual([...web.bills.map((b) => b.number)].sort(), [1, 2]);
});

test('edits and deletes travel both ways; deleted items do not come back', async () => {
  const s = memStore();
  const web = device(1_000_000), phone = device(2_000_000);
  const pid = web.addProduct({ name: 'Kite', purchase: 1, price: 2, from: '' });
  const b = web.saveBill([{ name: 'Kite', price: 2, qty: 1 }], null);
  await web.sync(post(s)); await phone.sync(post(s));
  web.updateProduct(pid, { name: 'Kite XL', purchase: 1, price: 5, from: '' });
  phone.removeBill(b.id);
  await phone.sync(post(s)); await web.sync(post(s)); await phone.sync(post(s));
  assert.equal(web.bills.length, 0);
  assert.equal(phone.bills.length, 0);
  assert.equal(phone.products[0].name, 'Kite XL');
  web.removeProduct(pid);
  await web.sync(post(s)); await phone.sync(post(s));
  assert.equal(phone.products.length, 0);
});

test('editing a pending bill keeps its server number', async () => {
  const s = memStore();
  const web = device(1_000_000);
  const b = web.saveBill([{ name: 'A', price: 1, qty: 1 }], null);
  await web.sync(post(s));
  web.saveBill([{ name: 'A', price: 1, qty: 9 }], b.id);
  await web.sync(post(s));
  assert.equal(web.bills.length, 1);
  assert.equal(web.bills[0].number, 1);
  assert.equal(web.bills[0].items[0].qty, 9);
});

test('csv import: header mapping, update by name, skipped rows', () => {
  const m = device(1);
  const rows = parseCsv('Name;Purchase Price;Selling Price;Purchased From\r\n"Ball, big";5;10;Raj\r\nBat;;7;\r\n;1;2;x\r\nCap;3;abc;y\r\n');
  assert.equal(rows.length, 5);
  const msg = m.importProducts(rows);
  assert.match(msg, /2 added, 0 updated, 2 skipped/);
  assert.equal(m.products[0].name, 'Ball, big');
  const msg2 = m.importProducts(parseCsv('name,purchase,sell,from\nbat,1,9,Z'));
  assert.match(msg2, /0 added, 1 updated/);
  assert.equal(m.products.find((p) => p.name === 'bat').price, 9);
  assert.equal(toCsv([['a,b', 'c"d', 1]]), '"a,b","c""d",1');
});

test('the two copies of the web files are identical', () => {
  for (const f of ['core.js', 'app.js', 'index.html']) {
    assert.equal(readFileSync(new URL(`../public/${f}`, import.meta.url), 'utf8'),
      readFileSync(new URL(`../../public/${f}`, import.meta.url), 'utf8'), f);
  }
});
