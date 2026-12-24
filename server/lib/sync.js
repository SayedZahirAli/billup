// Sync logic. It talks to storage only through the small "store" interface below,
// so it can be tested without a database (see test/sync.test.js).
//
// store.get(kind, id)            -> { data, updatedAt } | null
// store.put(kind, id, data, ts)  -> saves the record and stamps it with a new change number
// store.numberTaken(n, id)       -> true if another live bill already uses number n
// store.nextNumber()             -> next bill number (always increasing)
// store.bumpCounter(n)           -> makes sure the bill counter is at least n
// store.changedSince(since)      -> [{ kind, data }] stamped after change number `since`
// store.cursor()                 -> highest change number so far

export const MAX_RECORDS = 10000;

export class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

const num = (v) => {
  const n = Number(v);
  return Number.isFinite(n) ? n : 0;
};
const str = (v, max = 200) => String(v ?? '').slice(0, max);
const list = (v) => (Array.isArray(v) ? v : []);

export function cleanProduct(p) {
  if (!p || p.id === undefined || p.id === null || String(p.id) === '') return null;
  return {
    id: str(p.id, 40),
    name: str(p.name),
    purchase: num(p.purchase),
    price: num(p.price),
    from: str(p.from),
    updatedAt: num(p.updatedAt),
    deleted: p.deleted === true,
  };
}

export function cleanBill(b) {
  if (!b || b.id === undefined || b.id === null || String(b.id) === '') return null;
  const items = list(b.items)
    .slice(0, 500)
    .map((i) => ({ name: str(i?.name), price: num(i?.price), qty: Math.trunc(num(i?.qty)) }));
  return {
    id: str(b.id, 40),
    number: Math.max(0, Math.trunc(num(b.number))),
    date: num(b.date),
    items,
    updatedAt: num(b.updatedAt),
    deleted: b.deleted === true,
  };
}

async function putProduct(store, rec) {
  const existing = await store.get('product', rec.id);
  if (existing && existing.updatedAt > rec.updatedAt) return; // server copy is newer
  await store.put('product', rec.id, rec, rec.updatedAt);
}

async function putBill(store, rec) {
  const existing = await store.get('bill', rec.id);
  if (existing && existing.updatedAt > rec.updatedAt) return; // server copy is newer

  let number = rec.number;
  const existingNumber = existing ? num(existing.data.number) : 0;
  if (existingNumber > 0) {
    number = existingNumber; // once the server has given a number it never changes
  } else if (number > 0 && (await store.numberTaken(number, rec.id))) {
    number = 0; // clash with a different bill: get a fresh number
  }
  if (number <= 0 && !rec.deleted) number = await store.nextNumber();
  else if (number > 0) await store.bumpCounter(number);

  await store.put('bill', rec.id, { ...rec, number }, rec.updatedAt);
}

export async function handleSync(store, body) {
  const since = Math.max(0, num(body?.since));
  const products = list(body?.products);
  const bills = list(body?.bills);
  if (products.length > MAX_RECORDS || bills.length > MAX_RECORDS) {
    throw new HttpError(413, 'Too many records in one request');
  }

  for (const p of products.map(cleanProduct).filter(Boolean)) {
    await putProduct(store, p);
  }
  // Oldest bills first so numbers follow the order the bills were made.
  const cleanBills = bills.map(cleanBill).filter(Boolean).sort((a, b) => a.date - b.date);
  for (const b of cleanBills) {
    await putBill(store, b);
  }

  const rows = await store.changedSince(since);
  const cursor = await store.cursor();
  return {
    cursor,
    products: rows.filter((r) => r.kind === 'product').map((r) => r.data),
    bills: rows.filter((r) => r.kind === 'bill').map((r) => r.data),
  };
}
