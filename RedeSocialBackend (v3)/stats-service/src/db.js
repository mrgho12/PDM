const { Pool } = require('pg');

const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'stats_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

async function migrate() {
  await pool.query(`
    CREATE TABLE IF NOT EXISTS clip_views (
      id SERIAL PRIMARY KEY,
      clip_id VARCHAR(255) NOT NULL,
      viewer_id VARCHAR(255),
      ip_address VARCHAR(100),
      created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
    );

    CREATE TABLE IF NOT EXISTS user_stats_cache (
      user_id VARCHAR(255) PRIMARY KEY,
      total_clips INT DEFAULT 0,
      total_views INT DEFAULT 0,
      total_likes INT DEFAULT 0,
      updated_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
    );
  `);
  console.log('Stats Service database tables migrated successfully.');
}

module.exports = { pool, migrate };
