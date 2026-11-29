require('dotenv').config();
const express = require('express');
const cors = require('cors');
const { pool, migrate } = require('./db');

const app = express();
const port = process.env.PORT || 3003;

app.use(cors());
app.use(express.json({ limit: '1mb' }));

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

// Health check
app.get('/health', (req, res) => {
  res.json({ status: 'ok', service: 'interaction-service' });
});

// 1. Likes
app.post('/api/clips/:clipId/likes', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const { userId } = req.body;
    if (!userId) throw new HttpError(400, 'userId é obrigatório.');

    await pool.query(
      `INSERT INTO likes (clip_id, user_id) VALUES ($1, $2) ON CONFLICT (clip_id, user_id) DO NOTHING`,
      [clipId, userId]
    );

    const countResult = await pool.query(`SELECT COUNT(*) FROM likes WHERE clip_id = $1`, [clipId]);
    res.json({ success: true, likesCount: Number(countResult.rows[0].count) });
  } catch (err) {
    next(err);
  }
});

app.delete('/api/clips/:clipId/likes', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const { userId } = req.body;
    if (!userId) throw new HttpError(400, 'userId é obrigatório.');

    await pool.query(`DELETE FROM likes WHERE clip_id = $1 AND user_id = $2`, [clipId, userId]);

    const countResult = await pool.query(`SELECT COUNT(*) FROM likes WHERE clip_id = $1`, [clipId]);
    res.json({ success: true, likesCount: Number(countResult.rows[0].count) });
  } catch (err) {
    next(err);
  }
});

app.get('/api/clips/:clipId/likes', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const countResult = await pool.query(`SELECT COUNT(*) FROM likes WHERE clip_id = $1`, [clipId]);
    res.json({ clipId, likesCount: Number(countResult.rows[0].count) });
  } catch (err) {
    next(err);
  }
});

// 2. Ratings (1 to 5 stars)
app.post('/api/clips/:clipId/ratings', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const { userId, rating } = req.body;
    if (!userId) throw new HttpError(400, 'userId é obrigatório.');
    const numRating = Number(rating);
    if (!Number.isInteger(numRating) || numRating < 1 || numRating > 5) {
      throw new HttpError(400, 'rating deve ser um inteiro entre 1 e 5.');
    }

    await pool.query(
      `INSERT INTO ratings (clip_id, user_id, rating) VALUES ($1, $2, $3)
       ON CONFLICT (clip_id, user_id) DO UPDATE SET rating = EXCLUDED.rating`,
      [clipId, userId, numRating]
    );

    const statsResult = await pool.query(
      `SELECT COALESCE(AVG(rating), 0) as average, COUNT(*) as count FROM ratings WHERE clip_id = $1`,
      [clipId]
    );

    res.json({
      success: true,
      averageRating: Number(statsResult.rows[0].average).toFixed(2),
      ratingsCount: Number(statsResult.rows[0].count),
    });
  } catch (err) {
    next(err);
  }
});

app.get('/api/clips/:clipId/ratings', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const statsResult = await pool.query(
      `SELECT COALESCE(AVG(rating), 0) as average, COUNT(*) as count FROM ratings WHERE clip_id = $1`,
      [clipId]
    );
    const distResult = await pool.query(
      `SELECT rating, COUNT(*) as count FROM ratings WHERE clip_id = $1 GROUP BY rating ORDER BY rating`,
      [clipId]
    );

    res.json({
      clipId,
      averageRating: Number(statsResult.rows[0].average).toFixed(2),
      ratingsCount: Number(statsResult.rows[0].count),
      distribution: distResult.rows,
    });
  } catch (err) {
    next(err);
  }
});

// 3. Comments
app.post('/api/clips/:clipId/comments', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const { userId, gamertag, content } = req.body;
    if (!userId || !gamertag || !content) {
      throw new HttpError(400, 'userId, gamertag e content são obrigatórios.');
    }

    const result = await pool.query(
      `INSERT INTO comments (clip_id, user_id, gamertag, content) VALUES ($1, $2, $3, $4) RETURNING id, clip_id, user_id, gamertag, content, created_at`,
      [clipId, userId, gamertag, content.trim()]
    );

    res.status(201).json({ success: true, comment: result.rows[0] });
  } catch (err) {
    next(err);
  }
});

app.get('/api/clips/:clipId/comments', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const result = await pool.query(
      `SELECT id, clip_id, user_id, gamertag, content, created_at FROM comments WHERE clip_id = $1 ORDER BY created_at DESC`,
      [clipId]
    );
    res.json({ clipId, comments: result.rows });
  } catch (err) {
    next(err);
  }
});

app.delete('/api/comments/:id', async (req, res, next) => {
  try {
    const { id } = req.params;
    const result = await pool.query(`DELETE FROM comments WHERE id = $1 RETURNING id`, [id]);
    if (result.rows.length === 0) {
      throw new HttpError(404, 'Comentário não encontrado.');
    }
    res.json({ success: true, message: 'Comentário apagado.' });
  } catch (err) {
    next(err);
  }
});

// 4. Favorites & Custom Lists
app.post('/api/favorites', async (req, res, next) => {
  try {
    const { userId, clipId, listName } = req.body;
    if (!userId || !clipId) {
      throw new HttpError(400, 'userId e clipId são obrigatórios.');
    }
    const name = listName && typeof listName === 'string' ? listName.trim() : 'Favoritos';

    await pool.query(
      `INSERT INTO favorites (user_id, list_name, clip_id) VALUES ($1, $2, $3) ON CONFLICT (user_id, list_name, clip_id) DO NOTHING`,
      [userId, name, clipId]
    );

    res.status(201).json({ success: true, message: 'Adicionado aos favoritos.' });
  } catch (err) {
    next(err);
  }
});

app.get('/api/users/:userId/favorites', async (req, res, next) => {
  try {
    const { userId } = req.params;
    const { listName } = req.query;

    let query = `SELECT id, user_id, list_name, clip_id, created_at FROM favorites WHERE user_id = $1`;
    let params = [userId];

    if (listName) {
      query += ` AND list_name = $2`;
      params.push(listName);
    }
    query += ` ORDER BY created_at DESC`;

    const result = await pool.query(query, params);
    res.json({ userId, favorites: result.rows });
  } catch (err) {
    next(err);
  }
});

// Error handling middleware
app.use((err, req, res, next) => {
  const status = err.status || 500;
  res.status(status).json({ error: err.message || 'Erro interno no servidor.' });
});

migrate()
  .then(() => {
    app.listen(port, () => {
      console.log(`Interaction Service a correr na porta ${port}`);
    });
  })
  .catch((err) => {
    console.error('Erro ao migrar base de dados do Interaction Service:', err);
    process.exit(1);
  });
