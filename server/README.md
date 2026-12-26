# BillUp sync server (Vercel)

1. Create a Vercel account and import the `billup` repo. Set **Root Directory** to `server`.
2. In the project: Storage -> Marketplace -> **Neon (Postgres)** -> connect it to the project. This adds `DATABASE_URL`.
3. Settings -> Environment Variables: add `SYNC_KEY` = a long random string (12+ characters). Redeploy.
4. In the app: Backup tab -> *Sync between phones*. Enter your Vercel address and the same key on every phone.

Notes: the Hobby plan is for personal, non-commercial use only; use Pro for a real shop. Never commit the key.

## Web version

Open the server address in a browser (for example on a computer) and log in with the sync key.
It shows New Bill, Bills (edit, print, delete) and Products (add, edit, delete, bulk upload) and uses the same data as the phones.

The web files live in `server/public/` and, as an identical copy, in `public/` at the repository root
(so it works whether Vercel's Root Directory is `server` or empty). Edit both together; `npm test` checks they match.
