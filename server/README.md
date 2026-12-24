# BillUp sync server (Vercel)

1. Create a Vercel account and import the `billup` repo. Set **Root Directory** to `server`.
2. In the project: Storage -> Marketplace -> **Neon (Postgres)** -> connect it to the project. This adds `DATABASE_URL`.
3. Settings -> Environment Variables: add `SYNC_KEY` = a long random string (12+ characters). Redeploy.
4. In the app: Backup tab -> *Sync between phones*. Enter your Vercel address and the same key on every phone.

Notes: the Hobby plan is for personal, non-commercial use only; use Pro for a real shop. Never commit the key.
