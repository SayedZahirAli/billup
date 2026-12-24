import { createHash, timingSafeEqual } from 'node:crypto';
import { neon } from '@neondatabase/serverless';
import { pgStore } from '../lib/pgstore.js';
import { handleSync, HttpError } from '../lib/sync.js';

let storePromise = null;

function getStore() {
  if (!storePromise) {
    const url = process.env.DATABASE_URL;
    if (!url) throw new HttpError(500, 'DATABASE_URL is not set. Connect a Postgres database in Vercel.');
    const store = pgStore(neon(url));
    storePromise = store.init().then(() => store).catch((e) => {
      storePromise = null;
      throw e;
    });
  }
  return storePromise;
}

function keyMatches(given, expected) {
  const a = createHash('sha256').update(String(given ?? '')).digest();
  const b = createHash('sha256').update(String(expected)).digest();
  return timingSafeEqual(a, b);
}

export default async function handler(req, res) {
  try {
    if (req.method === 'GET') {
      res.status(200).json({
        ok: true,
        syncKeySet: !!process.env.SYNC_KEY && process.env.SYNC_KEY.length >= 12,
        databaseSet: !!process.env.DATABASE_URL
      });
      return;
    }
    if (req.method !== 'POST') throw new HttpError(405, 'Use POST');
    const expected = process.env.SYNC_KEY;
    if (!expected || expected.length < 12) {
      throw new HttpError(500, 'SYNC_KEY is not set (use at least 12 characters) in Vercel environment variables.');
    }
    if (!keyMatches(req.headers['x-sync-key'], expected)) throw new HttpError(401, 'Wrong sync key');

    let body = req.body;
    if (typeof body === 'string') body = JSON.parse(body);
    const store = await getStore();
    const result = await handleSync(store, body || {});
    res.status(200).json(result);
  } catch (e) {
    const status = e instanceof HttpError ? e.status : 500;
    res.status(status).json({ error: status === 500 && !(e instanceof HttpError) ? 'Server error' : e.message });
    if (status === 500) console.error(e);
  }
}
