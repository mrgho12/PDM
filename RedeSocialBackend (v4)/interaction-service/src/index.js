const express = require('express');
const cors = require('cors');
const { Pool } = require('pg');
const { requireAuth } = require('./middleware/auth');

const app = express();
const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'interaction_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

const jwtSecret = process.env.JWT_SECRET;
const internalApiKey = process.env.INTERNAL_API_KEY;
const clipServiceUrl = (process.env.CLIP_SERVICE_URL || 'http://localhost:3002').replace(/\/+$/, '');
const clipServiceTimeoutMs = Number(process.env.CLIP_SERVICE_TIMEOUT_MS) || 3000;

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

if (!jwtSecret || Buffer.byteLength(jwtSecret) < 32) {
  throw new Error('JWT_SECRET é obrigatório e tem de ter pelo menos 32 bytes.');
}
if (!internalApiKey) {
  throw new Error('INTERNAL_API_KEY é obrigatório.');
}
if (!Number.isFinite(clipServiceTimeoutMs) || clipServiceTimeoutMs <= 0) {
  throw new Error('CLIP_SERVICE_TIMEOUT_MS tem de ser um número positivo.');
}

app.use(cors());
app.use(express.json({ limit: '1mb' }));

function getClipId(value) {
  if (!/^[1-9]\d*$/.test(value) || !Number.isSafeInteger(Number(value))) {
    throw new HttpError(400, 'O id do clip tem de ser um inteiro positivo.');
  }
  return Number(value);
}

async function callClipService(path, options = {}) {
  let response;
  try {
    response = await fetch(`${clipServiceUrl}${path}`, {
      ...options,
      signal: AbortSignal.timeout(clipServiceTimeoutMs),
    });
  } catch (error) {
    console.error('Não foi possível contactar o Clip Service:', error);
    throw new HttpError(503, 'O Clip Service não está disponível.');
  }

  if (response.status === 404) {
    throw new HttpError(404, 'Clip não encontrado.');
  }
  if (!response.ok) {
    console.error(`O Clip Service respondeu com HTTP ${response.status}.`);
    throw new HttpError(502, 'Não foi possível atualizar o clip.');
  }
  return response;
}

async function assertClipExists(clipId) {
  await callClipService(`/api/clips/${clipId}`);
}

async function updateClipLikeCounter(clipId, delta) {
  await callClipService(`/internal/clips/${clipId}/counters`, {
    method: 'PATCH',
    headers: {
      'content-type': 'application/json',
      'x-internal-key': internalApiKey,
    },
    body: JSON.stringify({ likes: delta }),
  });
}

async function restoreLike(userId, clipId, liked) {
  try {
    if (liked) {
      await pool.query('DELETE FROM likes WHERE user_id = $1 AND clip_id = $2', [
        userId,
        clipId,
      ]);
    } else {
      await pool.query(
        `INSERT INTO likes (user_id, clip_id)
         VALUES ($1, $2)
         ON CONFLICT (user_id, clip_id) DO NOTHING`,
        [userId, clipId],
      );
    }
  } catch (error) {
    console.error('Não foi possível reverter o like após falha no Clip Service:', error);
  }
}

app.get('/health', async (req, res, next) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'Interaction Service a funcionar!' });
  } catch (error) {
    next(error);
  }
});

app.get('/api/clips/:clipId/likes', async (req, res, next) => {
  let clipId;
  try {
    clipId = getClipId(req.params.clipId);
    await assertClipExists(clipId);
    const result = await pool.query(
      'SELECT COUNT(*)::int AS count FROM likes WHERE clip_id = $1',
      [clipId],
    );
    res.json({ clipId, count: result.rows[0].count });
  } catch (error) {
    next(error);
  }
});

app.get('/api/clips/:clipId/like', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    await assertClipExists(clipId);
    const result = await pool.query(
      'SELECT 1 FROM likes WHERE user_id = $1 AND clip_id = $2',
      [req.user.id, clipId],
    );
    res.json({ clipId, liked: result.rowCount > 0 });
  } catch (error) {
    next(error);
  }
});

app.post('/api/clips/:clipId/like', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    await assertClipExists(clipId);
    const result = await pool.query(
      `INSERT INTO likes (user_id, clip_id)
       VALUES ($1, $2)
       ON CONFLICT (user_id, clip_id) DO NOTHING
       RETURNING user_id`,
      [req.user.id, clipId],
    );

    if (result.rowCount === 0) {
      return res.json({ clipId, liked: true });
    }

    try {
      await updateClipLikeCounter(clipId, 1);
    } catch (error) {
      await restoreLike(req.user.id, clipId, true);
      throw error;
    }

    res.status(201).json({ clipId, liked: true });
  } catch (error) {
    next(error);
  }
});

app.delete('/api/clips/:clipId/like', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    const result = await pool.query(
      `DELETE FROM likes
       WHERE user_id = $1 AND clip_id = $2
       RETURNING user_id`,
      [req.user.id, clipId],
    );
    if (result.rowCount === 0) {
      return res.status(204).end();
    }

    try {
      await updateClipLikeCounter(clipId, -1);
    } catch (error) {
      if (error.status !== 404) {
        await restoreLike(req.user.id, clipId, false);
        throw error;
      }
    }

    res.status(204).end();
  } catch (error) {
    next(error);
  }
});

app.use((error, req, res, next) => {
  if (res.headersSent) {
    return next(error);
  }
  if (error instanceof HttpError) {
    return res.status(error.status).json({ error: error.message });
  }
  console.error('Erro no Interaction Service:', error);
  res.status(500).json({ error: 'Erro interno no serviço de interações.' });
});

async function initializeDatabase() {
  while (true) {
    try {
      await pool.query(`
        CREATE TABLE IF NOT EXISTS likes (
          user_id UUID NOT NULL,
          clip_id INTEGER NOT NULL,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          PRIMARY KEY (user_id, clip_id)
        )
      `);
      await pool.query(
        'CREATE INDEX IF NOT EXISTS likes_clip_created_at_idx ON likes (clip_id, created_at DESC)',
      );
      return;
    } catch (error) {
      console.error('Não foi possível inicializar a base de dados de likes; nova tentativa em 2 segundos:', error);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}

const port = Number(process.env.PORT) || 3003;

initializeDatabase().then(() => {
  app.listen(port, () => {
    console.log(`Interaction Service a correr na porta ${port}`);
  });
});
