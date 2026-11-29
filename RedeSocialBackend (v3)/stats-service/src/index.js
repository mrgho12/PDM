require('dotenv').config();
const express = require('express');
const cors = require('cors');
const { pool, migrate } = require('./db');

const app = express();
const port = process.env.PORT || 3004;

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
  res.json({ status: 'ok', service: 'stats-service' });
});

// 1. Record a clip view
app.post('/api/clips/:clipId/views', async (req, res, next) => {
  try {
    const { clipId } = req.params;
    const { viewerId } = req.body;
    const ipAddress = req.ip || req.socket.remoteAddress;

    await pool.query(
      `INSERT INTO clip_views (clip_id, viewer_id, ip_address) VALUES ($1, $2, $3)`,
      [clipId, viewerId || null, ipAddress]
    );

    const countResult = await pool.query(
      `SELECT COUNT(*) as views FROM clip_views WHERE clip_id = $1`,
      [clipId]
    );

    res.json({ success: true, totalViews: Number(countResult.rows[0].views) });
  } catch (err) {
    next(err);
  }
});

// 2. Get clip statistics & analytics
app.get('/api/clips/:clipId/stats', async (req, res, next) => {
  try {
    const { clipId } = req.params;

    const viewsResult = await pool.query(
      `SELECT COUNT(*) as views FROM clip_views WHERE clip_id = $1`,
      [clipId]
    );

    const uniqueViewersResult = await pool.query(
      `SELECT COUNT(DISTINCT viewer_id) as unique_viewers FROM clip_views WHERE clip_id = $1 AND viewer_id IS NOT NULL`,
      [clipId]
    );

    res.json({
      clipId,
      totalViews: Number(viewsResult.rows[0].views),
      uniqueViewers: Number(uniqueViewersResult.rows[0].unique_viewers),
    });
  } catch (err) {
    next(err);
  }
});

// 3. User Dashboard statistics
app.get('/api/users/:userId/dashboard', async (req, res, next) => {
  try {
    const { userId } = req.params;

    const cacheResult = await pool.query(
      `SELECT total_clips, total_views, total_likes, updated_at FROM user_stats_cache WHERE user_id = $1`,
      [userId]
    );

    if (cacheResult.rows.length === 0) {
      return res.json({
        userId,
        totalClips: 0,
        totalViews: 0,
        totalLikes: 0,
        message: 'Sem estatísticas acumuladas ainda.',
      });
    }

    res.json({
      userId,
      ...cacheResult.rows[0],
    });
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
      console.log(`Stats Service a correr na porta ${port}`);
    });
  })
  .catch((err) => {
    console.error('Erro ao migrar base de dados do Stats Service:', err);
    process.exit(1);
  });
