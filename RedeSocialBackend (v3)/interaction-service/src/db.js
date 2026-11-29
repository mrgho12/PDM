const { Pool } = require('pg');

const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'interaction_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

async function migrate() {
  await pool.query(`
    CREATE TABLE IF NOT EXISTS likes (
      id SERIAL PRIMARY KEY,
      clip_id VARCHAR(255) NOT NULL,
      user_id VARCHAR(255) NOT NULL,
      created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
      CONSTRAINT unique_clip_user_like UNIQUE (clip_id, user_id)
    );

    CREATE TABLE IF NOT EXISTS ratings (
      id SERIAL PRIMARY KEY,
      clip_id VARCHAR(255) NOT NULL,
      user_id VARCHAR(255) NOT NULL,
      rating INT CHECK (rating >= 1 AND rating <= 5) NOT NULL,
      created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
      CONSTRAINT unique_clip_user_rating UNIQUE (clip_id, user_id)
    );

    CREATE TABLE IF NOT EXISTS comments (
      id SERIAL PRIMARY KEY,
      clip_id VARCHAR(255) NOT NULL,
      user_id VARCHAR(255) NOT NULL,
      gamertag VARCHAR(255) NOT NULL,
      content TEXT NOT NULL,
      created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP
    );

    CREATE TABLE IF NOT EXISTS favorites (
      id SERIAL PRIMARY KEY,
      user_id VARCHAR(255) NOT NULL,
      list_name VARCHAR(100) DEFAULT 'Favoritos',
      clip_id VARCHAR(255) NOT NULL,
      created_at TIMESTAMP WITH TIME ZONE DEFAULT CURRENT_TIMESTAMP,
      CONSTRAINT unique_user_list_clip UNIQUE (user_id, list_name, clip_id)
    );
  `);
  console.log('Interaction Service database tables migrated successfully.');
}

module.exports = { pool, migrate };
