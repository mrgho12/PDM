// src/db.js (ou onde crias a tabela)
const { Pool } = require('pg');

const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'user_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

async function migrate(poolInstance) {
  const p = poolInstance || pool;
  await p.query(`
    CREATE TABLE IF NOT EXISTS clips (
      id SERIAL PRIMARY KEY,
      title TEXT NOT NULL,
      description TEXT NOT NULL DEFAULT '',
      category TEXT NOT NULL,
      video_url TEXT NOT NULL,
      user_id TEXT NOT NULL,
      duration_seconds NUMERIC,
      latitude NUMERIC,
      longitude NUMERIC,
      sensor_data JSONB,
      created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
    );
  `);

  await p.query(`
    ALTER TABLE clips
      ADD COLUMN IF NOT EXISTS views          INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS likes_count    INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS comments_count INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS rating_count   INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS rating_sum     INTEGER NOT NULL DEFAULT 0;
  `);

  // Média calculada automaticamente pela BD (PostgreSQL 12+)
  await p.query(`
    ALTER TABLE clips
      ADD COLUMN IF NOT EXISTS rating_avg NUMERIC(3,2)
      GENERATED ALWAYS AS (
        CASE WHEN rating_count > 0
             THEN ROUND(rating_sum::numeric / rating_count, 2)
             ELSE 0 END
      ) STORED;
  `);

  await p.query(`CREATE INDEX IF NOT EXISTS idx_clips_category ON clips(category);`);
  await p.query(`CREATE INDEX IF NOT EXISTS idx_clips_user ON clips(user_id);`);
  await p.query(`CREATE INDEX IF NOT EXISTS idx_clips_created ON clips(created_at DESC);`);
}

module.exports = { pool, migrate };