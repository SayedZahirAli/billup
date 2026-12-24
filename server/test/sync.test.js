import test from 'node:test';
import assert from 'node:assert/strict';
import { handleSync } from '../lib/sync.js';

// In-memory store with the same behaviour as lib/pgstore.js
function memStore() {
  const records = new Map(); // "kind:id" -> { kind, data, updatedAt, ts }
  const counters = { change: 0, bill: 0 };
  return {
    async get(kind, id) {
      const r = records.get(`${kind}:${id}`);
      return r ? { data: structuredClone(r.data), updatedAt: r.updatedAt } : null;
    },
    async put(kind, id, data, updatedAt) {
      records.set(`${kind}:${id}`, { kind, data: structuredClone(data), updatedAt, ts: ++counters.change });
    },
    async numberTaken(n, id) {
      return [...records.values()].some(
        (r) => r.kind === 'bill' && r.data.id !== id && r.data.number === n && !r.data.deleted,
      );
    },
    async nextNumber() { return ++counters.bill; },
    async bumpCounter(n) { counters.bill = Math.max(counters.bill, n); },
    async changedSince(since) {
      return [...records.values()].filter((r) => r.ts > since).sort((a, b) => a.ts - b.ts)
        .map((r) => ({ kind: r.kind, data: structuredClone(r.data) }));
    },
    async cursor() { return Math.max(0, ...[...records.values()].map((r) => r.ts)); },
  };
}

const bill = (id, number, date, updatedAt = date, extra = {}) => ({
  id, number, date, updatedAt, items: [{ name: 'Ball', price: 10, qty: 2 }], ...extra,
});
const prod = (id, name, updatedAt, extra = {}) => ({ id, name, purchase: 1, price: 2, from: 'x', updatedAt, ...extra });

test('pending bills get unique increasing numbers, and resending keeps the number', async () => {
  const s = memStore();
  const r1 = await handleSync(s, { since: 0, bills: [bill('b2', 0, 200), bill('b1', 0, 100)] });
  const nums = Object.fromEntries(r1.bills.map((b) => [b.id, b.number]));
  assert.deepEqual(nums, { b1: 1, b2: 2 }); // oldest first
  const r2 = await handleSync(s, { since: 0, bills: [bill('b1', 0, 100)] });
  assert.equal(r2.bills.find((b) => b.id === 'b1').number, 1);
  const r3 = await handleSync(s, { since: 0, bills: [bill('b3', 0, 300)] });
  assert.equal(r3.bills.find((b) => b.id === 'b3').number, 3);
});

test('clashing numbers from two phones are resolved, counter moves past existing numbers', async () => {
  const s = memStore();
  await handleSync(s, { since: 0, bills: [bill('a1', 1, 100), bill('a2', 2, 200)] });
  const r = await handleSync(s, { since: 0, bills: [bill('b1', 1, 150), bill('b2', 7, 250)] });
  const n = Object.fromEntries(r.bills.map((b) => [b.id, b.number]));
  assert.equal(n.a1, 1);
  assert.equal(n.a2, 2);
  assert.equal(n.b2, 7);
  assert.ok(n.b1 > 2 && n.b1 !== 7, 'b1 renumbered');
  const r2 = await handleSync(s, { since: 0, bills: [bill('c1', 0, 400)] });
  const c1 = r2.bills.find((b) => b.id === 'c1').number;
  assert.ok(c1 > 7, 'new numbers continue after the highest number');
  const all = r2.bills.map((b) => b.number);
  assert.equal(new Set(all).size, all.length, 'all numbers unique');
});

test('server number is final: a stale client number does not override it', async () => {
  const s = memStore();
  await handleSync(s, { since: 0, bills: [bill('a1', 1, 100), bill('b1', 1, 150)] });
  const before = (await handleSync(s, { since: 0 })).bills.find((b) => b.id === 'b1').number;
  assert.notEqual(before, 1);
  // client edits the bill offline and still thinks it is #1
  const r = await handleSync(s, { since: 0, bills: [bill('b1', 1, 150, 999)] });
  assert.equal(r.bills.find((b) => b.id === 'b1').number, before);
  assert.equal(r.bills.find((b) => b.id === 'b1').updatedAt, 999);
});

test('newest edit wins, older edit is ignored', async () => {
  const s = memStore();
  await handleSync(s, { products: [prod('p1', 'Ball', 100, { price: 5 })] });
  await handleSync(s, { products: [prod('p1', 'Ball', 200, { price: 9 })] });
  const r = await handleSync(s, { products: [prod('p1', 'Ball', 150, { price: 7 })] });
  assert.equal(r.products.find((p) => p.id === 'p1').price, 9);
});

test('deletes (tombstones) reach the other phone', async () => {
  const s = memStore();
  const a = await handleSync(s, { since: 0, products: [prod('p1', 'Ball', 100)], bills: [bill('b1', 0, 100)] });
  const cursorB = a.cursor;
  await handleSync(s, { since: 0, products: [{ id: 'p1', updatedAt: 300, deleted: true }], bills: [{ id: 'b1', updatedAt: 300, deleted: true }] });
  const r = await handleSync(s, { since: cursorB });
  assert.equal(r.products.find((p) => p.id === 'p1').deleted, true);
  const deletedBill = r.bills.find((b) => b.id === 'b1');
  assert.equal(deletedBill.deleted, true);
  assert.equal(deletedBill.number, 1, 'deleted bill keeps its number');
  // an older edit cannot bring it back
  const r2 = await handleSync(s, { since: 0, products: [prod('p1', 'Ball', 200)] });
  assert.equal(r2.products.find((p) => p.id === 'p1').deleted, true);
});

test('since only returns newer changes, and deleted bills never take a new number', async () => {
  const s = memStore();
  const a = await handleSync(s, { since: 0, products: [prod('p1', 'A', 1)] });
  const b = await handleSync(s, { since: a.cursor, products: [prod('p2', 'B', 2)] });
  assert.deepEqual(b.products.map((p) => p.id), ['p2']);
  const c = await handleSync(s, { since: b.cursor, bills: [{ id: 'gone', updatedAt: 5, deleted: true }] });
  assert.equal(c.bills[0].number, 0);
  const d = await handleSync(s, { since: 0, bills: [bill('next', 0, 10)] });
  assert.equal(d.bills.find((x) => x.id === 'next').number, 1);
});

test('bad input is cleaned', async () => {
  const s = memStore();
  const r = await handleSync(s, { products: [null, { id: '' }, { id: 7, name: 'x'.repeat(500), price: 'abc' }], bills: 'nope' });
  assert.equal(r.products.length, 1);
  assert.equal(r.products[0].name.length, 200);
  assert.equal(r.products[0].price, 0);
});
