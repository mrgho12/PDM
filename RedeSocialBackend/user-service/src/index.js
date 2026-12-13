require('dotenv').config();

const crypto = require('node:crypto');
const { promisify } = require('node:util');
const express = require('express');
const cors = require('cors');
const { Pool } = require('pg');

// user service trata das contas login registo perfis e follows
// tem a sua propria base de dados user_db

const app = express();
// ligacao ao postgres os valores vem do docker-compose e estes sao so os de omissao
const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'user_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

// o segredo do jwt e o mesmo em todos os servicos para eles validarem o token sozinhos
const jwtSecret = process.env.JWT_SECRET;
const clipServiceUrl = (process.env.CLIP_SERVICE_URL || 'http://localhost:3002').replace(/\/+$/, '');
const scrypt = promisify(crypto.scrypt);
const passwordKeyLength = 64;
// o token dura 7 dias depois disso e preciso fazer login outra vez
const tokenLifetimeSeconds = 7 * 24 * 60 * 60;

// erro com codigo http o middleware no fim do ficheiro transforma isto na resposta json
class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

//-----------------

//const { router: clipsRouter } = require('./routes/clips');
//const internalRouter = require('./routes/internal');

//app.use('/api/clips', clipsRouter);
//app.use('/internal', internalRouter);

//-------------------


// sem segredo ou com um segredo curto nem arranca e melhor falhar logo do que aceitar tokens fracos
if (!jwtSecret || Buffer.byteLength(jwtSecret) < 32) {
  throw new Error('JWT_SECRET é obrigatório e tem de ter pelo menos 32 bytes.');
}

// cors para aceitar pedidos de qualquer origem e json com limite de 1mb
app.use(cors());
app.use(express.json({ limit: '1mb' }));

function isObject(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

// validacoes dos campos do registo cada uma lanca 400 com a mensagem certa
function validateGamertag(value) {
  if (typeof value !== 'string' || !/^[a-zA-Z0-9_-]{3,30}$/.test(value)) {
    throw new HttpError(400, 'gamertag deve ter 3 a 30 caracteres: letras, números, _ ou -.');
  }
  return value;
}

function validateEmail(value) {
  if (
    typeof value !== 'string' ||
    value.length > 254 ||
    !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(value)
  ) {
    throw new HttpError(400, 'email tem de ser válido.');
  }
  return value.toLowerCase();
}

function validatePassword(value) {
  if (typeof value !== 'string' || value.length < 8 || value.length > 128) {
    throw new HttpError(400, 'password deve ter entre 8 e 128 caracteres.');
  }
  return value;
}

function validateBio(value) {
  if (typeof value !== 'string' || value.length > 500) {
    throw new HttpError(400, 'bio deve ser texto com, no máximo, 500 caracteres.');
  }
  return value;
}

// o que se pode mostrar de um user nunca vai o email nem o hash da password
function publicProfile(user) {
  return {
    id: user.id,
    gamertag: user.gamertag,
    bio: user.bio,
    createdAt: user.created_at,
  };
}

// pede ao clip service os clips deste user para mostrar no perfil
// timeout de 3s para nao ficar preso se o outro servico estiver lento
// 503 se nao responde e 502 se responde mal
async function getPublishedClips(userId) {
  let response;
  try {
    response = await fetch(
      `${clipServiceUrl}/api/clips?userId=${encodeURIComponent(userId)}`,
      { signal: AbortSignal.timeout(3000) },
    );
  } catch (error) {
    console.error('Não foi possível contactar o Clip Service:', error);
    throw new HttpError(503, 'O Clip Service não está disponível.');
  }

  if (!response.ok) {
    console.error(`O Clip Service respondeu com HTTP ${response.status} ao listar clips.`);
    throw new HttpError(502, 'Não foi possível carregar os clips do utilizador.');
  }

  let clips;
  try {
    clips = await response.json();
  } catch (error) {
    console.error('O Clip Service devolveu uma resposta inválida ao listar clips:', error);
    throw new HttpError(502, 'Não foi possível carregar os clips do utilizador.');
  }
  if (!Array.isArray(clips)) {
    console.error('O Clip Service devolveu uma lista de clips inválida.');
    throw new HttpError(502, 'Não foi possível carregar os clips do utilizador.');
  }

  return clips;
}

// a password nunca e guardada em texto usa scrypt com um salt aleatorio
// guarda tudo numa string algoritmo parametros salt e hash para dar para verificar depois
async function hashPassword(password) {
  const salt = crypto.randomBytes(16);
  const hash = await scrypt(password, salt, passwordKeyLength, {
    N: 16384,
    r: 8,
    p: 1,
    maxmem: 64 * 1024 * 1024,
  });
  return `scrypt$16384$8$1$${salt.toString('base64url')}$${hash.toString('base64url')}`;
}

// volta a calcular o hash com o mesmo salt e compara
// timingSafeEqual para a comparacao demorar sempre o mesmo e nao dar pistas
async function verifyPassword(password, storedHash) {
  const [algorithm, n, r, p, saltValue, hashValue] = storedHash.split('$');
  if (algorithm !== 'scrypt' || !n || !r || !p || !saltValue || !hashValue) {
    throw new Error('Formato de hash de palavra-passe inválido na base de dados.');
  }

  const salt = Buffer.from(saltValue, 'base64url');
  const expectedHash = Buffer.from(hashValue, 'base64url');
  const actualHash = await scrypt(password, salt, expectedHash.length, {
    N: Number(n),
    r: Number(r),
    p: Number(p),
    maxmem: 64 * 1024 * 1024,
  });
  return actualHash.length === expectedHash.length
    && crypto.timingSafeEqual(actualHash, expectedHash);
}

function encodeBase64Url(value) {
  return Buffer.from(value).toString('base64url');
}

// cria o jwt a mao header payload e assinatura hmac sha256
// sub e o id do user iat quando foi criado e exp quando expira
function createToken(userId) {
  const now = Math.floor(Date.now() / 1000);
  const header = encodeBase64Url(JSON.stringify({ alg: 'HS256', typ: 'JWT' }));
  const payload = encodeBase64Url(JSON.stringify({
    sub: userId,
    iat: now,
    exp: now + tokenLifetimeSeconds,
  }));
  const content = `${header}.${payload}`;
  const signature = crypto.createHmac('sha256', jwtSecret).update(content).digest('base64url');
  return `${content}.${signature}`;
}

// middleware das rotas que precisam de login
// le o header Authorization Bearer confirma a assinatura e se nao expirou
// se estiver tudo bem mete o id do user em req.auth
function authenticate(req, res, next) {
  const authorization = req.get('authorization');
  const match = authorization && authorization.match(/^Bearer ([^\s]+)$/);
  if (!match) {
    return res.status(401).json({ error: 'É necessário um token Bearer válido.' });
  }

  try {
    const parts = match[1].split('.');
    if (parts.length !== 3 || parts.some((part) => !part)) {
      throw new Error('Token inválido.');
    }
    const [headerValue, payloadValue, signatureValue] = parts;

    const content = `${headerValue}.${payloadValue}`;
    const expectedSignature = crypto.createHmac('sha256', jwtSecret).update(content).digest();
    const receivedSignature = Buffer.from(signatureValue, 'base64url');
    if (
      receivedSignature.length !== expectedSignature.length ||
      !crypto.timingSafeEqual(receivedSignature, expectedSignature)
    ) {
      throw new Error('Assinatura inválida.');
    }

    const header = JSON.parse(Buffer.from(headerValue, 'base64url').toString('utf8'));
    const payload = JSON.parse(Buffer.from(payloadValue, 'base64url').toString('utf8'));
    if (
      header.alg !== 'HS256' ||
      typeof payload.sub !== 'string' ||
      !Number.isFinite(payload.exp) ||
      payload.exp <= Math.floor(Date.now() / 1000)
    ) {
      throw new Error('Token inválido ou expirado.');
    }

    req.auth = { userId: payload.sub };
    next();
  } catch {
    res.status(401).json({ error: 'Token inválido ou expirado.' });
  }
}

// health check usado pelo seed e para ver se o servico e a bd estao vivos
app.get('/health', async (req, res, next) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'User Service a funcionar!' });
  } catch (error) {
    next(error);
  }
});

// registo valida os campos guarda o user e devolve logo o token para nao ter de fazer login a seguir
// se o email ou gamertag ja existir a bd da erro 23505 e o middleware devolve 409
app.post('/api/auth/register', async (req, res, next) => {
  try {
    if (!isObject(req.body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto JSON.');
    }

    const gamertag = validateGamertag(req.body.gamertag);
    const email = validateEmail(req.body.email);
    const password = validatePassword(req.body.password);
    const bio = req.body.bio === undefined ? '' : validateBio(req.body.bio);
    const passwordHash = await hashPassword(password);
    const result = await pool.query(
      `INSERT INTO users (id, gamertag, email, password_hash, bio)
       VALUES ($1, $2, $3, $4, $5)
       RETURNING id, gamertag, bio, created_at`,
      [crypto.randomUUID(), gamertag, email, passwordHash, bio],
    );
    const user = result.rows[0];
    res.status(201).json({ user: publicProfile(user), token: createToken(user.id) });
  } catch (error) {
    next(error);
  }
});

// login com email e password
// a mensagem de erro e igual quer o email nao exista quer a password esteja errada
app.post('/api/auth/login', async (req, res, next) => {
  try {
    if (!isObject(req.body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto JSON.');
    }
    if (typeof req.body.email !== 'string' || typeof req.body.password !== 'string') {
      throw new HttpError(400, 'email e password são obrigatórios.');
    }

    const email = req.body.email.toLowerCase();
    const result = await pool.query(
      'SELECT id, gamertag, bio, created_at, password_hash FROM users WHERE email = $1',
      [email],
    );
    const user = result.rows[0];
    if (!user || !(await verifyPassword(req.body.password, user.password_hash))) {
      throw new HttpError(401, 'Email ou palavra-passe incorretos.');
    }
    res.json({ user: publicProfile(user), token: createToken(user.id) });
  } catch (error) {
    next(error);
  }
});

// pesquisa de users por gamertag com paginacao
// tambem funciona para visitantes
app.get('/api/users', async (req, res, next) => {
  try {
    const { q, page: pageValue, limit: limitValue } = req.query;
    if (q !== undefined && typeof q !== 'string') {
      throw new HttpError(400, 'q tem de ser um único valor de texto.');
    }
    if (
      (pageValue !== undefined && typeof pageValue !== 'string')
      || (limitValue !== undefined && typeof limitValue !== 'string')
    ) {
      throw new HttpError(400, 'page e limit têm de ser valores únicos.');
    }

    const page = pageValue === undefined ? 1 : Number(pageValue);
    const limit = limitValue === undefined ? 20 : Number(limitValue);
    if (!Number.isSafeInteger(page) || page < 1) {
      throw new HttpError(400, 'page tem de ser um inteiro positivo.');
    }
    if (!Number.isSafeInteger(limit) || limit < 1 || limit > 50) {
      throw new HttpError(400, 'limit tem de ser um inteiro entre 1 e 50.');
    }
    const offset = (page - 1) * limit;
    if (!Number.isSafeInteger(offset)) {
      throw new HttpError(400, 'page é demasiado elevado.');
    }

    const search = q === undefined ? '' : q.trim();
    if (search.length > 100) {
      throw new HttpError(400, 'q não pode exceder 100 caracteres.');
    }

    const params = [];
    let where = '';
    if (search) {
      // escapa o % e o _ para a pesquisa ser literal no ILIKE
      params.push(`%${search.replace(/[%_\\]/g, '\\$&')}%`);
      where = `WHERE gamertag ILIKE $${params.length}`;
    }
    const countResult = await pool.query(
      `SELECT COUNT(*)::int AS total FROM users ${where}`,
      params,
    );
    const pageParams = [...params, limit, offset];
    const result = await pool.query(
      `SELECT id, gamertag, bio, created_at FROM users
       ${where}
       ORDER BY LOWER(gamertag), id
       LIMIT $${pageParams.length - 1} OFFSET $${pageParams.length}`,
      pageParams,
    );

    res.json({
      data: result.rows.map(publicProfile),
      page,
      limit,
      total: countResult.rows[0].total,
    });
  } catch (error) {
    next(error);
  }
});

// perfil publico com seguidores a seguir e os clips publicados
// os clips e os contadores sao pedidos ao mesmo tempo com Promise.all
app.get('/api/users/:id', async (req, res, next) => {
  if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do utilizador tem de ser um UUID válido.' });
  }

  try {
    const result = await pool.query(
      'SELECT id, gamertag, bio, created_at FROM users WHERE id = $1',
      [req.params.id],
    );
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Utilizador não encontrado.' });
    }
    const user = result.rows[0];
    // se o clip service estiver em baixo devolve o perfil na mesma so sem clips
    let clipsUnavailable = false;
    const [clips, counts] = await Promise.all([
      getPublishedClips(user.id).catch(() => {
        clipsUnavailable = true;
        return [];
      }),
      pool.query(
        `SELECT
           (SELECT COUNT(*)::int FROM follows WHERE followee_id = $1) AS followers,
           (SELECT COUNT(*)::int FROM follows WHERE follower_id = $1) AS following`,
        [user.id],
      ),
    ]);
    res.json({
      ...publicProfile(user),
      followersCount: counts.rows[0].followers,
      followingCount: counts.rows[0].following,
      clips,
      clipsUnavailable,
    });
  } catch (error) {
    next(error);
  }
});

// editar gamertag e ou bio so do proprio perfil
// COALESCE deixa ficar o valor antigo no campo que nao foi enviado
app.patch('/api/users/:id', authenticate, async (req, res, next) => {
  try {
    if (!/^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(req.params.id)) {
      throw new HttpError(400, 'O id do utilizador tem de ser um UUID válido.');
    }
    if (req.auth.userId !== req.params.id.toLowerCase()) {
      throw new HttpError(403, 'Só podes editar o teu próprio perfil.');
    }
    if (!isObject(req.body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto JSON.');
    }

    const hasGamertag = Object.hasOwn(req.body, 'gamertag');
    const hasBio = Object.hasOwn(req.body, 'bio');
    if (!hasGamertag && !hasBio) {
      throw new HttpError(400, 'Indica gamertag e/ou bio para atualizar.');
    }

    const gamertag = hasGamertag ? validateGamertag(req.body.gamertag) : null;
    const bio = hasBio ? validateBio(req.body.bio) : null;
    const result = await pool.query(
      `UPDATE users
       SET gamertag = COALESCE($2, gamertag), bio = COALESCE($3, bio)
       WHERE id = $1
       RETURNING id, gamertag, bio, created_at`,
      [req.params.id, gamertag, bio],
    );
    if (result.rowCount === 0) {
      throw new HttpError(404, 'Utilizador não encontrado.');
    }
    res.json(publicProfile(result.rows[0]));
  } catch (error) {
    next(error);
  }
});

// ---------- seguir utilizadores ----------
const uuidPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i;

// valida o uuid e passa para minusculas para comparar sempre igual
function getUserId(value) {
  if (!uuidPattern.test(value)) {
    const error = new Error('O id do utilizador tem de ser um UUID válido.');
    error.status = 400;
    throw error;
  }
  return value.toLowerCase();
}

// funcao comum as duas listas seguidores e a seguir so muda o sql
async function listFollows(sql, userId, res, next) {
  try {
    const id = getUserId(userId);
    const result = await pool.query(sql, [id]);
    res.json({ users: result.rows.map(publicProfile) });
  } catch (error) {
    if (error.status) return res.status(error.status).json({ error: error.message });
    next(error);
  }
}

// quem segue o id
app.get('/api/users/:id/followers', (req, res, next) =>
  listFollows(
    `SELECT u.id, u.gamertag, u.bio, u.created_at FROM follows f
     JOIN users u ON u.id = f.follower_id
     WHERE f.followee_id = $1 ORDER BY f.created_at DESC`,
    req.params.id, res, next,
  ));

// quem o id segue
app.get('/api/users/:id/following', (req, res, next) =>
  listFollows(
    `SELECT u.id, u.gamertag, u.bio, u.created_at FROM follows f
     JOIN users u ON u.id = f.followee_id
     WHERE f.follower_id = $1 ORDER BY f.created_at DESC`,
    req.params.id, res, next,
  ));

// ver se o user autenticado segue o id
app.get('/api/users/:id/follow', authenticate, async (req, res, next) => {
  try {
    const id = getUserId(req.params.id);
    const result = await pool.query(
      'SELECT 1 FROM follows WHERE follower_id = $1 AND followee_id = $2',
      [req.auth.userId, id],
    );
    res.json({ userId: id, following: result.rowCount > 0 });
  } catch (error) {
    if (error.status) return res.status(error.status).json({ error: error.message });
    next(error);
  }
});

// seguir alguem
// ON CONFLICT DO NOTHING faz com que seguir duas vezes nao de erro
app.post('/api/users/:id/follow', authenticate, async (req, res, next) => {
  try {
    const id = getUserId(req.params.id);
    if (id === req.auth.userId.toLowerCase()) {
      return res.status(400).json({ error: 'Não te podes seguir a ti próprio.' });
    }
    const exists = await pool.query('SELECT 1 FROM users WHERE id = $1', [id]);
    if (exists.rowCount === 0) {
      return res.status(404).json({ error: 'Utilizador não encontrado.' });
    }
    await pool.query(
      `INSERT INTO follows (follower_id, followee_id) VALUES ($1, $2)
       ON CONFLICT DO NOTHING`,
      [req.auth.userId, id],
    );
    res.status(201).json({ userId: id, following: true });
  } catch (error) {
    if (error.status) return res.status(error.status).json({ error: error.message });
    next(error);
  }
});

// deixar de seguir devolve 204 mesmo que ja nao seguisse
app.delete('/api/users/:id/follow', authenticate, async (req, res, next) => {
  try {
    const id = getUserId(req.params.id);
    await pool.query('DELETE FROM follows WHERE follower_id = $1 AND followee_id = $2', [
      req.auth.userId,
      id,
    ]);
    res.status(204).end();
  } catch (error) {
    if (error.status) return res.status(error.status).json({ error: error.message });
    next(error);
  }
});

// middleware de erros apanha tudo o que as rotas mandam para o next
// assim o servico nunca vai abaixo por causa de um erro num pedido
app.use((error, req, res, next) => {
  if (res.headersSent) {
    return next(error);
  }
  if (error instanceof HttpError) {
    return res.status(error.status).json({ error: error.message });
  }
  if (error.code === '23505') {
    return res.status(409).json({ error: 'O email ou gamertag já está registado.' });
  }
  if (error instanceof SyntaxError && error.status === 400 && 'body' in error) {
    return res.status(400).json({ error: 'O corpo do pedido contém JSON inválido.' });
  }
  console.error('Erro no User Service:', error);
  res.status(500).json({ error: 'Erro interno no serviço de utilizadores.' });
});

// cria as tabelas e os indices se ainda nao existirem
// o postgres pode ainda estar a arrancar por isso tenta outra vez de 2 em 2 segundos
async function initializeDatabase() {
  while (true) {
    try {
      await pool.query(`
        CREATE TABLE IF NOT EXISTS users (
          id UUID PRIMARY KEY,
          gamertag VARCHAR(30) NOT NULL,
          email VARCHAR(254) NOT NULL,
          password_hash TEXT NOT NULL,
          bio VARCHAR(500) NOT NULL DEFAULT '',
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
        )
      `);
      await pool.query(
        'CREATE UNIQUE INDEX IF NOT EXISTS users_email_unique_idx ON users (email)',
      );
      await pool.query(
        'CREATE UNIQUE INDEX IF NOT EXISTS users_gamertag_lower_unique_idx ON users (LOWER(gamertag))',
      );
      await pool.query(`
        CREATE TABLE IF NOT EXISTS follows (
          follower_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          followee_id UUID NOT NULL REFERENCES users(id) ON DELETE CASCADE,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
          PRIMARY KEY (follower_id, followee_id),
          CHECK (follower_id <> followee_id)
        )
      `);
      await pool.query('CREATE INDEX IF NOT EXISTS follows_followee_idx ON follows (followee_id)');
      return;
    } catch (error) {
      console.error('Não foi possível inicializar a base de dados de utilizadores; nova tentativa em 2 segundos:', error);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}

const port = Number(process.env.PORT) || 3001;

// so comeca a aceitar pedidos depois de a bd estar pronta
initializeDatabase().then(() => {
  app.listen(port, () => {
    console.log(`User-Service a correr na porta ${port}`);
  });
});






