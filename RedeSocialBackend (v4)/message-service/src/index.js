const express = require('express');
const cors = require('cors');
const { Pool } = require('pg');
const { requireAuth } = require('./middleware/auth');

// Message Service: mensagens diretas entre utilizadores e partilha de clips (mensagem com clipId).
const app = express();
const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'message_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

const userServiceUrl = (process.env.USER_SERVICE_URL || 'http://localhost:3001').replace(/\/+$/, '');
const clipServiceUrl = (process.env.CLIP_SERVICE_URL || 'http://localhost:3002').replace(/\/+$/, '');
const timeoutMs = Number(process.env.SERVICE_TIMEOUT_MS) || 3000;
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

if (!process.env.JWT_SECRET || Buffer.byteLength(process.env.JWT_SECRET) < 32) {
  throw new Error('JWT_SECRET é obrigatório e tem de ter pelo menos 32 bytes.');
}

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

app.use(cors());
app.use(express.json({ limit: '100kb' }));

function getUserId(value) {
  if (typeof value !== 'string' || !uuidPattern.test(value)) {
    throw new HttpError(400, 'O id do utilizador tem de ser um UUID válido.');
  }
  return value.toLowerCase();
}

// Confirma que um recurso existe noutro serviço; se o serviço estiver em baixo devolve 503.
async function assertExists(url, notFoundMessage, serviceName) {
  let response;
  try {
    response = await fetch(url, { signal: AbortSignal.timeout(timeoutMs) });
  } catch {
    throw new HttpError(503, `O ${serviceName} não está disponível.`);
  }
  if (response.status === 404) throw new HttpError(404, notFoundMessage);
  if (!response.ok) throw new HttpError(502, `O ${serviceName} respondeu com erro.`);
}

function toMessage(row) {
  return {
    id: row.id,
    senderId: row.sender_id,
    recipientId: row.recipient_id,
    content: row.content,
    clipId: row.clip_id,
    createdAt: row.created_at,
    readAt: row.read_at,
  };
}

app.get('/health', async (req, res, next) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'Message Service a funcionar!' });
  } catch (error) {
    next(error);
  }
});

// Envia uma mensagem; com clipId é uma partilha de clip.
app.post('/api/messages', requireAuth, async (req, res, next) => {
  try {
    const recipientId = getUserId(req.body?.recipientId);
    const content = typeof req.body?.content === 'string' ? req.body.content.trim() : '';
    const rawClipId = req.body?.clipId;
    const clipId = rawClipId === undefined || rawClipId === null ? null : Number(rawClipId);

    if (recipientId === req.user.id) throw new HttpError(400, 'Não podes enviar mensagens a ti próprio.');
    if (content.length > 1000) throw new HttpError(400, 'A mensagem pode ter no máximo 1000 caracteres.');
    if (clipId !== null && (!Number.isSafeInteger(clipId) || clipId < 1)) {
      throw new HttpError(400, 'clipId tem de ser um inteiro positivo.');
    }
    if (!content && clipId === null) throw new HttpError(400, 'Indica content ou clipId.');

    await assertExists(`${userServiceUrl}/api/users/${recipientId}`, 'Utilizador não encontrado.', 'User Service');
    if (clipId !== null) {
      await assertExists(`${clipServiceUrl}/api/clips/${clipId}`, 'Clip não encontrado.', 'Clip Service');
    }

    const result = await pool.query(
      `INSERT INTO messages (sender_id, recipient_id, content, clip_id)
       VALUES ($1, $2, $3, $4) RETURNING *`,
      [req.user.id, recipientId, content || null, clipId],
    );
    res.status(201).json(toMessage(result.rows[0]));
  } catch (error) {
    next(error);
  }
});

// Conversas do utilizador: última mensagem e número de não lidas por cada outro utilizador.
app.get('/api/messages/conversations', requireAuth, async (req, res, next) => {
  try {
    const result = await pool.query(
      `SELECT DISTINCT ON (other_id) other_id, m.*,
              (SELECT COUNT(*)::int FROM messages u
               WHERE u.sender_id = other_id AND u.recipient_id = $1 AND u.read_at IS NULL) AS unread
       FROM (
         SELECT *, CASE WHEN sender_id = $1 THEN recipient_id ELSE sender_id END AS other_id
         FROM messages WHERE sender_id = $1 OR recipient_id = $1
       ) m
       ORDER BY other_id, created_at DESC`,
      [req.user.id],
    );
    const conversations = result.rows
      .map((row) => ({ userId: row.other_id, unread: row.unread, lastMessage: toMessage(row) }))
      .sort((a, b) => new Date(b.lastMessage.createdAt) - new Date(a.lastMessage.createdAt));
    res.json({ conversations });
  } catch (error) {
    next(error);
  }
});

app.get('/api/messages/unread-count', requireAuth, async (req, res, next) => {
  try {
    const result = await pool.query(
      'SELECT COUNT(*)::int AS count FROM messages WHERE recipient_id = $1 AND read_at IS NULL',
      [req.user.id],
    );
    res.json({ count: result.rows[0].count });
  } catch (error) {
    next(error);
  }
});

// Mensagens trocadas com :userId (mais antigas primeiro); marca as recebidas como lidas.
app.get('/api/messages/with/:userId', requireAuth, async (req, res, next) => {
  try {
    const otherId = getUserId(req.params.userId);
    await pool.query(
      `UPDATE messages SET read_at = NOW()
       WHERE sender_id = $1 AND recipient_id = $2 AND read_at IS NULL`,
      [otherId, req.user.id],
    );
    const result = await pool.query(
      `SELECT * FROM messages
       WHERE (sender_id = $1 AND recipient_id = $2) OR (sender_id = $2 AND recipient_id = $1)
       ORDER BY created_at ASC LIMIT 500`,
      [req.user.id, otherId],
    );
    res.json({ messages: result.rows.map(toMessage) });
  } catch (error) {
    next(error);
  }
});

app.use((error, req, res, next) => {
  if (res.headersSent) return next(error);
  if (error instanceof HttpError) return res.status(error.status).json({ error: error.message });
  if (error.type === 'entity.parse.failed') return res.status(400).json({ error: 'JSON inválido.' });
  console.error('Erro no Message Service:', error);
  res.status(500).json({ error: 'Erro interno no serviço de mensagens.' });
});

async function initializeDatabase() {
  while (true) {
    try {
      await pool.query(`
        CREATE TABLE IF NOT EXISTS messages (
          id SERIAL PRIMARY KEY,
          sender_id UUID NOT NULL,
          recipient_id UUID NOT NULL,
          content VARCHAR(1000),
          clip_id INTEGER,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          read_at TIMESTAMPTZ,
          CHECK (content IS NOT NULL OR clip_id IS NOT NULL)
        )
      `);
      await pool.query(
        'CREATE INDEX IF NOT EXISTS messages_pair_idx ON messages (sender_id, recipient_id, created_at)',
      );
      await pool.query(
        'CREATE INDEX IF NOT EXISTS messages_unread_idx ON messages (recipient_id) WHERE read_at IS NULL',
      );
      return;
    } catch (error) {
      console.error('Não foi possível inicializar a base de dados de mensagens; nova tentativa em 2 segundos:', error);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}

const port = Number(process.env.PORT) || 3004;

initializeDatabase().then(() => {
  app.listen(port, () => {
    console.log(`Message Service a correr na porta ${port}`);
  });
});
