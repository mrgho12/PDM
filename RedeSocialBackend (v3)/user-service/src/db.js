// src/db.js (ou onde crias a tabela)
async function migrate(pool) {
  await pool.query(`
    ALTER TABLE clips
      ADD COLUMN IF NOT EXISTS views          INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS likes_count    INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS comments_count INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS rating_count   INTEGER NOT NULL DEFAULT 0,
      ADD COLUMN IF NOT EXISTS rating_sum     INTEGER NOT NULL DEFAULT 0;
  `);

  // Média calculada automaticamente pela BD (PostgreSQL 12+)
  await pool.query(`
    ALTER TABLE clips
      ADD COLUMN IF NOT EXISTS rating_avg NUMERIC(3,2)
      GENERATED ALWAYS AS (
        CASE WHEN rating_count > 0
             THEN ROUND(rating_sum::numeric / rating_count, 2)
             ELSE 0 END
      ) STORED;
  `);

  await pool.query(`CREATE INDEX IF NOT EXISTS idx_clips_category ON clips(category);`);
  await pool.query(`CREATE INDEX IF NOT EXISTS idx_clips_user ON clips(user_id);`);
  await pool.query(`CREATE INDEX IF NOT EXISTS idx_clips_created ON clips(created_at DESC);`);
}

module.exports = { pool, migrate };