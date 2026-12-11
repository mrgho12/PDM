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

function getStars(value) {
  if (!Number.isInteger(value) || value < 1 || value > 5) {
    throw new HttpError(400, 'stars tem de ser um inteiro entre 1 e 5.');
  }
  return value;
}

async function updateClipRatingCounter(clipId, ratingCount, ratingSum) {
  await callClipService(`/internal/clips/${clipId}/counters`, {
    method: 'PATCH',
    headers: {
      'content-type': 'application/json',
      'x-internal-key': internalApiKey,
    },
    body: JSON.stringify({ ratingCount, ratingSum }),
  });
}

// Altera o rating dentro de uma transação; só faz commit se o Clip Service atualizar os contadores.
async function changeRating(userId, clipId, stars) {
  const client = await pool.connect();
  try {
    await client.query('BEGIN');
    await client.query('SELECT pg_advisory_xact_lock($1)', [clipId]);
    const old = await client.query(
      'SELECT stars FROM ratings WHERE user_id = $1 AND clip_id = $2',
      [userId, clipId],
    );
    const oldStars = old.rows[0]?.stars ?? null;

    if (stars === null) {
      if (oldStars === null) {
        await client.query('ROLLBACK');
        return;
      }
      await client.query('DELETE FROM ratings WHERE user_id = $1 AND clip_id = $2', [userId, clipId]);
      await updateClipRatingCounter(clipId, -1, -oldStars);
    } else {
      if (oldStars === stars) {
        await client.query('ROLLBACK');
        return;
      }
      await client.query(
        `INSERT INTO ratings (user_id, clip_id, stars)
         VALUES ($1, $2, $3)
         ON CONFLICT (user_id, clip_id) DO UPDATE SET stars = EXCLUDED.stars, updated_at = NOW()`,
        [userId, clipId, stars],
      );
      await updateClipRatingCounter(clipId, oldStars === null ? 1 : 0, stars - (oldStars ?? 0));
    }
    await client.query('COMMIT');
  } catch (error) {
    await client.query('ROLLBACK').catch(() => {});
    throw error;
  } finally {
    client.release();
  }
}

// Média, total e histograma (1 a 5 estrelas) de um clip.
app.get('/api/clips/:clipId/ratings', async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    await assertClipExists(clipId);
    const result = await pool.query(
      'SELECT stars, COUNT(*)::int AS count FROM ratings WHERE clip_id = $1 GROUP BY stars',
      [clipId],
    );
    const histogram = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 };
    let count = 0;
    let sum = 0;
    for (const row of result.rows) {
      histogram[row.stars] = row.count;
      count += row.count;
      sum += row.stars * row.count;
    }
    const average = count > 0 ? Math.round((sum / count) * 100) / 100 : 0;
    res.json({ clipId, count, average, histogram });
  } catch (error) {
    next(error);
  }
});

app.get('/api/clips/:clipId/rating', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    await assertClipExists(clipId);
    const result = await pool.query(
      'SELECT stars FROM ratings WHERE user_id = $1 AND clip_id = $2',
      [req.user.id, clipId],
    );
    res.json({ clipId, stars: result.rows[0]?.stars ?? null });
  } catch (error) {
    next(error);
  }
});

app.put('/api/clips/:clipId/rating', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    const stars = getStars(req.body?.stars);
    await assertClipExists(clipId);
    await changeRating(req.user.id, clipId, stars);
    res.json({ clipId, stars });
  } catch (error) {
    next(error);
  }
});

app.delete('/api/clips/:clipId/rating', requireAuth, async (req, res, next) => {
  try {
    const clipId = getClipId(req.params.clipId);
    await changeRating(req.user.id, clipId, null);
    res.status(204).end();
  } catch (error) {
    if (error.status === 404) {
      return res.status(204).end();
    }
    next(error);
  }
});

// ---------- Listas de favoritos ----------
function getListId(value) {
  if (!/^[1-9]\d*$/.test(value) || !Number.isSafeInteger(Number(value))) {
    throw new HttpError(400, 'O id da lista tem de ser um inteiro positivo.');
  }
  return Number(value);
}

function getListName(value) {
  const name = typeof value === 'string' ? value.trim() : '';
  if (name.length < 1 || name.length > 60) {
    throw new HttpError(400, 'name tem de ter entre 1 e 60 caracteres.');
  }
  return name;
}

async function getOwnList(userId, listId) {
  const result = await pool.query(
    'SELECT id, name, created_at FROM favorite_lists WHERE id = $1 AND user_id = $2',
    [listId, userId],
  );
  if (result.rowCount === 0) {
    throw new HttpError(404, 'Lista não encontrada.');
  }
  return result.rows[0];
}

function handleUniqueName(error) {
  if (error.code === '23505') {
    throw new HttpError(409, 'Já tens uma lista com esse nome.');
  }
  throw error;
}

// Listas do utilizador autenticado, com os ids dos clips de cada uma.
app.get('/api/favorites/lists', requireAuth, async (req, res, next) => {
  try {
    const result = await pool.query(
      `SELECT l.id, l.name, l.created_at,
              COALESCE(array_agg(i.clip_id ORDER BY i.added_at DESC)
                FILTER (WHERE i.clip_id IS NOT NULL), '{}') AS clip_ids
       FROM favorite_lists l
       LEFT JOIN favorite_items i ON i.list_id = l.id
       WHERE l.user_id = $1
       GROUP BY l.id
       ORDER BY l.created_at`,
      [req.user.id],
    );
    res.json({
      lists: result.rows.map((row) => ({
        id: row.id,
        name: row.name,
        createdAt: row.created_at,
        clipIds: row.clip_ids,
      })),
    });
  } catch (error) {
    next(error);
  }
});

app.post('/api/favorites/lists', requireAuth, async (req, res, next) => {
  try {
    const name = getListName(req.body?.name);
    const result = await pool
      .query(
        `INSERT INTO favorite_lists (user_id, name) VALUES ($1, $2)
         RETURNING id, name, created_at`,
        [req.user.id, name],
      )
      .catch(handleUniqueName);
    const row = result.rows[0];
    res.status(201).json({ id: row.id, name: row.name, createdAt: row.created_at, clipIds: [] });
  } catch (error) {
    next(error);
  }
});

app.patch('/api/favorites/lists/:listId', requireAuth, async (req, res, next) => {
  try {
    const listId = getListId(req.params.listId);
    const name = getListName(req.body?.name);
    await getOwnList(req.user.id, listId);
    await pool
      .query('UPDATE favorite_lists SET name = $1 WHERE id = $2', [name, listId])
      .catch(handleUniqueName);
    res.json({ id: listId, name });
  } catch (error) {
    next(error);
  }
});

app.delete('/api/favorites/lists/:listId', requireAuth, async (req, res, next) => {
  try {
    const listId = getListId(req.params.listId);
    await getOwnList(req.user.id, listId);
    await pool.query('DELETE FROM favorite_lists WHERE id = $1', [listId]);
    res.status(204).end();
  } catch (error) {
    next(error);
  }
});

app.post('/api/favorites/lists/:listId/clips', requireAuth, async (req, res, next) => {
  try {
    const listId = getListId(req.params.listId);
    const clipId = getClipId(String(req.body?.clipId ?? ''));
    await getOwnList(req.user.id, listId);
    await assertClipExists(clipId);
    await pool.query(
      `INSERT INTO favorite_items (list_id, clip_id) VALUES ($1, $2)
       ON CONFLICT (list_id, clip_id) DO NOTHING`,
      [listId, clipId],
    );
    res.status(201).json({ listId, clipId });
  } catch (error) {
    next(error);
  }
});

app.delete('/api/favorites/lists/:listId/clips/:clipId', requireAuth, async (req, res, next) => {
  try {
    const listId = getListId(req.params.listId);
    const clipId = getClipId(req.params.clipId);
    await getOwnList(req.user.id, listId);
    await pool.query('DELETE FROM favorite_items WHERE list_id = $1 AND clip_id = $2', [listId, clipId]);
    res.status(204).end();
  } catch (error) {
    next(error);
  }
});

// Histograma de ratings agregado de vários clips (?clipIds=1,2,3): usado no dashboard do autor.
app.get('/api/ratings/histogram', async (req, res, next) => {
  try {
    const raw = typeof req.query.clipIds === 'string' ? req.query.clipIds : '';
    const clipIds = raw.split(',').filter(Boolean).map((value) => getClipId(value.trim()));
    if (clipIds.length > 500) {
      throw new HttpError(400, 'No máximo 500 clips por pedido.');
    }
    const histogram = { 1: 0, 2: 0, 3: 0, 4: 0, 5: 0 };
    let count = 0;
    let sum = 0;
    if (clipIds.length > 0) {
      const result = await pool.query(
        'SELECT stars, COUNT(*)::int AS count FROM ratings WHERE clip_id = ANY($1::int[]) GROUP BY stars',
        [clipIds],
      );
      for (const row of result.rows) {
        histogram[row.stars] = row.count;
        count += row.count;
        sum += row.stars * row.count;
      }
    }
    const average = count > 0 ? Math.round((sum / count) * 100) / 100 : 0;
    res.json({ count, average, histogram });
  } catch (error) {
    next(error);
  }
});

// Interações do utilizador autenticado: usadas pela app para personalizar o feed.
app.get('/api/me/interactions', requireAuth, async (req, res, next) => {
  try {
    const [likes, ratings, favorites] = await Promise.all([
      pool.query('SELECT clip_id FROM likes WHERE user_id = $1', [req.user.id]),
      pool.query('SELECT clip_id, stars FROM ratings WHERE user_id = $1', [req.user.id]),
      pool.query(
        `SELECT DISTINCT i.clip_id FROM favorite_items i
         JOIN favorite_lists l ON l.id = i.list_id
         WHERE l.user_id = $1`,
        [req.user.id],
      ),
    ]);
    res.json({
      likedClipIds: likes.rows.map((row) => row.clip_id),
      ratings: ratings.rows.map((row) => ({ clipId: row.clip_id, stars: row.stars })),
      favoriteClipIds: favorites.rows.map((row) => row.clip_id),
    });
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
      await pool.query(`
        CREATE TABLE IF NOT EXISTS ratings (
          user_id UUID NOT NULL,
          clip_id INTEGER NOT NULL,
          stars SMALLINT NOT NULL CHECK (stars BETWEEN 1 AND 5),
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          updated_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          PRIMARY KEY (user_id, clip_id)
        )
      `);
      await pool.query(`
        CREATE TABLE IF NOT EXISTS favorite_lists (
          id SERIAL PRIMARY KEY,
          user_id UUID NOT NULL,
          name VARCHAR(60) NOT NULL,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          UNIQUE (user_id, name)
        )
      `);
      await pool.query(`
        CREATE TABLE IF NOT EXISTS favorite_items (
          list_id INTEGER NOT NULL REFERENCES favorite_lists(id) ON DELETE CASCADE,
          clip_id INTEGER NOT NULL,
          added_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          PRIMARY KEY (list_id, clip_id)
        )
      `);
      await pool.query("CREATE INDEX IF NOT EXISTS ratings_clip_idx ON ratings (clip_id)");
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
