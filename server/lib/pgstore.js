// Postgres storage (Neon on Vercel). `sql` is the tagged-template function from
// @neondatabase/serverless: neon(process.env.DATABASE_URL).

export function pgStore(sql) {
  const nextCounter = async (name) => {
    const rows = await sql`
      INSERT INTO counters (name, value) VALUES (${name}, 1)
      ON CONFLICT (name) DO UPDATE SET value = counters.value + 1
      RETURNING value`;
    return Number(rows[0].value);
  };

  return {
    async init() {
      await sql`CREATE TABLE IF NOT EXISTS records (
        kind text NOT NULL,
        id text NOT NULL,
        data jsonb NOT NULL,
        updated_at bigint NOT NULL,
        server_ts bigint NOT NULL,
        PRIMARY KEY (kind, id))`;
      await sql`CREATE INDEX IF NOT EXISTS records_server_ts ON records (server_ts)`;
      await sql`CREATE TABLE IF NOT EXISTS counters (
        name text PRIMARY KEY,
        value bigint NOT NULL)`;
    },

    async get(kind, id) {
      const rows = await sql`SELECT data, updated_at FROM records WHERE kind = ${kind} AND id = ${id}`;
      if (rows.length === 0) return null;
      return { data: rows[0].data, updatedAt: Number(rows[0].updated_at) };
    },

    async put(kind, id, data, updatedAt) {
      const ts = await nextCounter('change');
      const json = JSON.stringify(data);
      await sql`
        INSERT INTO records (kind, id, data, updated_at, server_ts)
        VALUES (${kind}, ${id}, ${json}::jsonb, ${updatedAt}, ${ts})
        ON CONFLICT (kind, id) DO UPDATE SET
          data = EXCLUDED.data,
          updated_at = EXCLUDED.updated_at,
          server_ts = EXCLUDED.server_ts`;
    },

    async numberTaken(n, id) {
      const rows = await sql`
        SELECT 1 FROM records
        WHERE kind = 'bill' AND id <> ${id}
          AND data->>'number' = ${String(n)}
          AND COALESCE(data->>'deleted', 'false') <> 'true'
        LIMIT 1`;
      return rows.length > 0;
    },

    async nextNumber() {
      return nextCounter('bill');
    },

    async bumpCounter(n) {
      await sql`
        INSERT INTO counters (name, value) VALUES ('bill', ${n})
        ON CONFLICT (name) DO UPDATE SET value = GREATEST(counters.value, EXCLUDED.value)`;
    },

    async changedSince(since) {
      const rows = await sql`
        SELECT kind, data FROM records
        WHERE server_ts > ${since}
        ORDER BY server_ts
        LIMIT 20000`;
      return rows.map((r) => ({ kind: r.kind, data: r.data }));
    },

    async cursor() {
      const rows = await sql`SELECT COALESCE(MAX(server_ts), 0) AS c FROM records`;
      return Number(rows[0].c);
    },
  };
}
