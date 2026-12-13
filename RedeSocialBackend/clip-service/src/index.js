const crypto = require('node:crypto');
const fs = require('node:fs');
const fsPromises = require('node:fs/promises');
const path = require('node:path');
const express = require('express');
const cors = require('cors');
const multer = require('multer');
const { Pool } = require('pg');
const { requireAuth } = require('./middleware/auth');

// clip service trata dos clips upload de videos comentarios views categorias e dashboard
// tem a sua propria base de dados clip_db

const app = express();
const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'clip_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

// os videos ficam numa pasta que no docker e um volume para nao se perderem ao reiniciar
const uploadDir = path.resolve(process.env.UPLOAD_DIR || path.join(__dirname, '..', 'uploads'));
const maxVideoSizeMb = Number(process.env.MAX_VIDEO_SIZE_MB || 100);
const jwtSecret = process.env.JWT_SECRET;
const internalApiKey = process.env.INTERNAL_API_KEY;
// so aceitamos estes formatos de video
const videoExtensions = {
  'video/mp4': 'mp4',
  'video/quicktime': 'mov',
  'video/webm': 'webm',
};

// se faltar configuracao importante o servico nem arranca
if (!Number.isFinite(maxVideoSizeMb) || maxVideoSizeMb <= 0) {
  throw new Error('MAX_VIDEO_SIZE_MB deve ser um número positivo.');
}
if (!jwtSecret || Buffer.byteLength(jwtSecret) < 32) {
  throw new Error('JWT_SECRET é obrigatório e tem de ter pelo menos 32 bytes.');
}
if (!internalApiKey) {
  throw new Error('INTERNAL_API_KEY é obrigatório.');
}

fs.mkdirSync(uploadDir, { recursive: true });

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

// multer guarda o video no disco com um nome aleatorio uuid
// assim dois uploads com o mesmo nome nao se apagam um ao outro
// limita o tamanho a 100mb e a um ficheiro por pedido
const upload = multer({
  storage: multer.diskStorage({
    destination: (req, file, callback) => callback(null, uploadDir),
    filename: (req, file, callback) => {
      callback(null, `${crypto.randomUUID()}.${videoExtensions[file.mimetype]}`);
    },
  }),
  limits: {
    fileSize: maxVideoSizeMb * 1024 * 1024,
    files: 1,
    fields: 10,
    parts: 12,
  },
  fileFilter: (req, file, callback) => {
    if (!videoExtensions[file.mimetype]) {
      return callback(new HttpError(415, 'Formato não suportado. Usa MP4, MOV ou WebM.'));
    }
    callback(null, true);
  },
});

app.use(cors());
app.use(express.json({ limit: '1mb' }));
// os videos sao servidos diretamente em /uploads e e daqui que o exoplayer os vai buscar
app.use('/uploads', express.static(uploadDir, { index: false }));

// colunas que se devolvem sempre para nao repetir em todas as queries
const clipColumns = `
  id, title, description, category, video_url, user_id, views,
  likes_count, comments_count, rating_count, rating_sum, rating_avg,
  duration_seconds, latitude, longitude, sensor_data, created_at
`;

function isObject(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

// funcoes de validacao dos campos que vem no pedido cada uma lanca 400 se estiver mal
function requireText(value, field) {
  if (typeof value !== 'string' || !value.trim()) {
    throw new HttpError(400, `${field} é obrigatório e deve ser texto.`);
  }
  return value.trim();
}

function requireVideoUrl(value, field) {
  const videoUrl = requireText(value, field);
  let parsed;
  try {
    parsed = new URL(videoUrl);
  } catch {
    throw new HttpError(400, `${field} tem de ser um URL HTTP ou HTTPS válido.`);
  }
  if (parsed.protocol !== 'http:' && parsed.protocol !== 'https:') {
    throw new HttpError(400, `${field} tem de usar HTTP ou HTTPS.`);
  }
  return videoUrl;
}

function optionalText(value, field) {
  if (typeof value !== 'string') {
    throw new HttpError(400, `${field} deve ser texto.`);
  }
  return value;
}

function optionalNumber(value, field, min, max = Number.MAX_SAFE_INTEGER) {
  if (value === undefined) {
    return undefined;
  }
  if (value === null || value === '') {
    return null;
  }

  const parsed = Number(value);
  if (!Number.isFinite(parsed) || parsed < min || parsed > max) {
    throw new HttpError(400, `${field} tem um valor inválido.`);
  }
  return parsed;
}

// os dados dos sensores chegam como texto json no multipart por isso e preciso fazer parse
function optionalSensorData(value) {
  if (value === undefined) {
    return undefined;
  }
  if (value === null || value === '') {
    return null;
  }

  let parsed = value;
  if (typeof value === 'string') {
    try {
      parsed = JSON.parse(value);
    } catch {
      throw new HttpError(400, 'sensorData tem de ser um objeto JSON válido.');
    }
  }
  if (!isObject(parsed)) {
    throw new HttpError(400, 'sensorData tem de ser um objeto JSON.');
  }
  return parsed;
}

// latitude sem longitude nao faz sentido tem de vir as duas ou nenhuma
function validateCoordinates(latitude, longitude) {
  if ((latitude === null) !== (longitude === null)) {
    throw new HttpError(400, 'latitude e longitude têm de ser indicadas ou removidas em conjunto.');
  }
}

function hasField(body, field) {
  return Object.prototype.hasOwnProperty.call(body, field);
}

async function removeFile(filePath) {
  try {
    await fsPromises.unlink(filePath);
  } catch (error) {
    if (error.code !== 'ENOENT') {
      throw error;
    }
  }
}

// passa o url /uploads/x.mp4 para o caminho no disco
// confirma que o nome e um uuid para ninguem conseguir apagar ficheiros fora da pasta com ../
function localUploadPath(videoUrl) {
  if (typeof videoUrl !== 'string' || !videoUrl.startsWith('/uploads/')) {
    return null;
  }

  const filename = videoUrl.slice('/uploads/'.length);
  if (
    path.basename(filename) !== filename ||
    !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}\.(mp4|mov|webm)$/i.test(filename)
  ) {
    return null;
  }
  return path.join(uploadDir, filename);
}

// nao confia so no tipo que o telemovel diz le os primeiros bytes do ficheiro
// mp4 e mov tem ftyp e webm tem uma assinatura propria
async function validateVideoContainer(file) {
  const handle = await fsPromises.open(file.path, 'r');
  try {
    const header = Buffer.alloc(12);
    const { bytesRead } = await handle.read(header, 0, header.length, 0);
    const isMp4OrMov = bytesRead >= 8 && header.toString('ascii', 4, 8) === 'ftyp';
    const isWebm = bytesRead >= 4 && header.subarray(0, 4).equals(Buffer.from('1a45dfa3', 'hex'));
    if (!isMp4OrMov && !isWebm) {
      throw new HttpError(415, 'O conteúdo do ficheiro não corresponde a um vídeo MP4, MOV ou WebM.');
    }
  } finally {
    await handle.close();
  }
}

app.get('/health', async (req, res, next) => {
  try {
    await pool.query('SELECT 1');
    res.json({ status: 'Clip Service a funcionar!' });
  } catch (error) {
    next(error);
  }
});

// publicar clip precisa de login
// aceita um ficheiro de video ou um url mas nao os dois
// o autor e sempre o user do token nao o que vem no body
app.post('/api/clips', requireAuth, upload.single('video'), async (req, res, next) => {
  try {
    const body = req.body || {};
    if (!isObject(body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto.');
    }

    const title = requireText(body.title, 'title');
    const category = requireText(body.category, 'category');
    if (hasField(body, 'userId') && requireText(body.userId, 'userId') !== req.user.id) {
      throw new HttpError(403, 'userId tem de corresponder ao utilizador autenticado.');
    }
    const description = body.description === undefined ? '' : optionalText(body.description, 'description');
    const duration = optionalNumber(body.durationSeconds, 'durationSeconds', Number.MIN_VALUE);
    const latitude = optionalNumber(body.latitude, 'latitude', -90, 90);
    const longitude = optionalNumber(body.longitude, 'longitude', -180, 180);
    const sensorData = optionalSensorData(body.sensorData);
    validateCoordinates(latitude ?? null, longitude ?? null);

    if (req.file && body.videoUrl) {
      throw new HttpError(400, 'Envia um ficheiro video ou videoUrl, não ambos.');
    }
    if (req.file) {
      await validateVideoContainer(req.file);
    }
    const videoUrl = req.file
      ? `/uploads/${req.file.filename}`
      : requireVideoUrl(body.videoUrl, 'video ou videoUrl');

    const result = await pool.query(
      `INSERT INTO clips
        (title, description, category, video_url, user_id, duration_seconds, latitude, longitude, sensor_data)
       VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9)
       RETURNING ${clipColumns}`,
      [
        title,
        description,
        category,
        videoUrl,
        req.user.id,
        duration ?? null,
        latitude ?? null,
        longitude ?? null,
        sensorData ?? null,
      ],
    );
    res.status(201).json(result.rows[0]);
  } catch (error) {
    // se algo falhou o video ja estava no disco por isso apaga para nao ficar lixo
    if (req.file) {
      try {
        await removeFile(req.file.path);
      } catch (cleanupError) {
        console.error('Não foi possível remover um upload rejeitado:', cleanupError);
      }
    }
    next(error);
  }
});

// conta mais uma visualizacao a app chama isto quando o video comeca a dar
app.post('/api/clips/:id/view', async (req, res, next) => {
  if (!/^\d+$/.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const result = await pool.query(
      'UPDATE clips SET views = views + 1 WHERE id = $1 RETURNING id, views',
      [req.params.id],
    );
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }
    res.json(result.rows[0]);
  } catch (error) {
    next(error);
  }
});

// novo comentario numa transacao
// sobe o comments_count e insere o comentario ou faz as duas coisas ou nenhuma
app.post('/api/clips/:clipId/comments', requireAuth, async (req, res, next) => {
  if (!/^\d+$/.test(req.params.clipId)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  const client = await pool.connect();
  try {
    const body = req.body || {};
    if (!isObject(body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto.');
    }
    const content = requireText(body.content, 'content');
    if (content.length > 500) {
      throw new HttpError(400, 'content não pode ter mais de 500 caracteres.');
    }

    await client.query('BEGIN');

    // incrementa o contador se o clip nao existir rowCount fica a 0
    const clip = await client.query(
      'UPDATE clips SET comments_count = comments_count + 1 WHERE id = $1 RETURNING id',
      [req.params.clipId],
    );
    if (clip.rowCount === 0) {
      throw new HttpError(404, 'Clip não encontrado.');
    }

    const comment = await client.query(
      `INSERT INTO comments (clip_id, user_id, content)
       VALUES ($1, $2, $3)
       RETURNING id, clip_id, user_id, content, created_at`,
      [req.params.clipId, req.user.id, content],
    );

    await client.query('COMMIT');
    res.status(201).json(comment.rows[0]);

  } catch (error) {
    await client.query('ROLLBACK').catch(() => {});
    next(error);

  } finally {
    client.release();
  }
});

// comentarios de um clip dos mais recentes para os mais antigos
app.get('/api/clips/:clipId/comments', async (req, res, next) => {
  if (!/^\d+$/.test(req.params.clipId)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const clip = await pool.query('SELECT 1 FROM clips WHERE id = $1', [req.params.clipId]);
    if (clip.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }

    const result = await pool.query(
      `SELECT id, clip_id, user_id, content, created_at
       FROM comments
       WHERE clip_id = $1
       ORDER BY created_at DESC, id DESC`,
      [req.params.clipId],
    );
    res.json({ comments: result.rows });
  } catch (error) {
    next(error);
  }
});

// categorias que existem e quantos clips tem cada uma
app.get('/api/categories', async (req, res, next) => {
  try {
    const result = await pool.query(
      'SELECT category, COUNT(*)::int AS count FROM clips GROUP BY category ORDER BY count DESC, category',
    );
    res.json({ categories: result.rows });
  } catch (error) {
    next(error);
  }
});

// lista de clips usada no feed e no perfil
// da para filtrar por categoria ou autor e ordenar por recentes rating views ou interacoes
app.get('/api/clips', async (req, res, next) => {
  try {
    const { category, userId, sort: sortValue, order: orderValue } = req.query;
    for (const [field, value] of Object.entries({ category, userId, sort: sortValue, order: orderValue })) {
      if (value !== undefined && typeof value !== 'string') {
        throw new HttpError(400, `${field} tem de ser um único valor de texto.`);
      }
    }

    const sort = sortValue === undefined ? 'recent' : sortValue;
    const order = orderValue === undefined ? 'desc' : orderValue.toLowerCase();
    // so deixa ordenar por estas colunas assim nao da para meter sql no parametro sort
    const sortFields = {
      recent: 'created_at',
      rating: 'rating_avg',
      views: 'views',
      interactions: '(likes_count + comments_count + rating_count)',
    };
    if (!Object.hasOwn(sortFields, sort)) {
      throw new HttpError(400, 'sort tem de ser recent, rating, views ou interactions.');
    }
    if (order !== 'asc' && order !== 'desc') {
      throw new HttpError(400, 'order tem de ser asc ou desc.');
    }

    const filters = [];
    const params = [];
    if (category !== undefined) {
      params.push(category);
      filters.push(`category = $${params.length}`);
    }
    if (userId !== undefined) {
      if (!userId.trim()) {
        throw new HttpError(400, 'userId não pode estar vazio.');
      }
      params.push(userId);
      filters.push(`user_id = $${params.length}`);
    }
    const where = filters.length ? `WHERE ${filters.join(' AND ')}` : '';
    const result = await pool.query(
      `SELECT ${clipColumns} FROM clips
       ${where}
       ORDER BY ${sortFields[sort]} ${order.toUpperCase()}, id DESC`,
      params,
    );
    res.json(result.rows);
  } catch (error) {
    if (error instanceof HttpError) {
      return res.status(error.status).json({ error: error.message });
    }
    next(error);
  }
});

// detalhe de um clip usado tambem pelos outros servicos para ver se o clip existe
app.get('/api/clips/:id', async (req, res, next) => {
  if (!/^\d+$/.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const result = await pool.query(
      `SELECT ${clipColumns} FROM clips WHERE id = $1`,
      [req.params.id],
    );
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }
    res.json(result.rows[0]);
  } catch (error) {
    next(error);
  }
});

// estatisticas de um clip
app.get('/api/clips/:clipId/stats', async (req, res, next) => {
  if (!/^\d+$/.test(req.params.clipId)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const result = await pool.query(
      `SELECT id, views, likes_count, rating_count, rating_avg
       FROM clips WHERE id = $1`,
      [req.params.clipId],
    );
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }

    const clip = result.rows[0];
    res.json({
      clipId: clip.id,
      views: clip.views,
      likes: clip.likes_count,
      ratingCount: clip.rating_count,
      ratingAvg: Number(clip.rating_avg),
    });
  } catch (error) {
    next(error);
  }
});


// dashboard do autor so o proprio pode ver
// as duas queries correm ao mesmo tempo totais e o clip mais visto
app.get('/api/users/:userId/dashboard', requireAuth, async (req, res, next) => {
  const { userId } = req.params;

  if (userId !== req.user.id) {
    return res.status(403).json({ error: 'Só podes ver o teu próprio dashboard.' });
  }

  try {
    const [totals, topClip] = await Promise.all([
      pool.query(
        `SELECT COUNT(*)::int                  AS total_clips,
                COALESCE(SUM(views), 0)::int       AS total_views,
                COALESCE(SUM(likes_count), 0)::int AS total_likes
         FROM clips WHERE user_id = $1`,
        [userId],
      ),
      pool.query(
        `SELECT id, title, views
         FROM clips WHERE user_id = $1
         ORDER BY views DESC, id DESC
         LIMIT 1`,
        [userId],
      ),
    ]);

    const t = totals.rows[0];
    res.json({
      userId,
      totalClips: t.total_clips,
      totalViews: t.total_views,
      totalLikes: t.total_likes,
      mostViewedClip: topClip.rows[0] ?? null,
    });
  } catch (error) {
    next(error);
  }
});



// rota interna so para o interaction service atualizar likes e ratings
// protegida pela chave X-Internal-Key a app nao a usa
app.patch('/internal/clips/:id/counters', async (req, res, next) => {
  if (req.get('x-internal-key') !== internalApiKey) {
    return res.status(403).json({ error: 'Acesso interno negado.' });
  }
  if (!/^\d+$/.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }
  if (!isObject(req.body)) {
    return res.status(400).json({ error: 'O corpo do pedido tem de ser um objeto JSON.' });
  }

  const fields = ['likes', 'comments', 'ratingCount', 'ratingSum'];
  const deltas = {};
  for (const field of fields) {
    const value = req.body[field] === undefined ? 0 : req.body[field];
    if (!Number.isInteger(value)) {
      return res.status(400).json({ error: `${field} tem de ser um inteiro.` });
    }
    deltas[field] = value;
  }

  try {
    // atualiza tudo numa query so o que e atomico
    // as condicoes do WHERE impedem contadores negativos ou medias acima de 5
    const result = await pool.query(
      `UPDATE clips SET
         likes_count = likes_count + $2,
         comments_count = comments_count + $3,
         rating_count = rating_count + $4,
         rating_sum = rating_sum + $5
       WHERE id = $1
         AND likes_count + $2 >= 0
         AND comments_count + $3 >= 0
         AND rating_count + $4 >= 0
         AND rating_sum + $5 >= 0
         AND rating_sum + $5 <= (rating_count + $4) * 5
       RETURNING id, likes_count, comments_count, rating_count, rating_sum, rating_avg`,
      [
        req.params.id,
        deltas.likes,
        deltas.comments,
        deltas.ratingCount,
        deltas.ratingSum,
      ],
    );
    if (result.rowCount > 0) {
      return res.json(result.rows[0]);
    }

    // se nao atualizou nada ve se foi porque o clip nao existe ou porque os valores eram invalidos
    const exists = await pool.query('SELECT 1 FROM clips WHERE id = $1', [req.params.id]);
    if (exists.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }
    res.status(400).json({ error: 'As alterações deixariam os contadores ou ratings inválidos.' });
  } catch (error) {
    next(error);
  }
});

// middleware que deixa passar so o autor do clip para editar ou apagar
async function requireOwner(req, res, next) {
  if (!/^\d+$/.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const result = await pool.query('SELECT user_id FROM clips WHERE id = $1', [
      req.params.id,
    ]);
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }
    if (String(result.rows[0].user_id) !== req.user.id) {
      return res.status(403).json({ error: 'Só o autor pode alterar este clip.' });
    }
    next();
  } catch (error) {
    next(error);
  }
}

// editar clip so muda os campos que vierem no pedido o resto fica como estava
// se vier video novo apaga o antigo do disco
app.patch('/api/clips/:id', requireAuth, requireOwner, upload.single('video'), async (req, res, next) => {
  try {
    if (!/^\d+$/.test(req.params.id)) {
      throw new HttpError(400, 'O id do clip tem de ser numérico.');
    }
    const body = req.body || {};
    if (!isObject(body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto.');
    }
    if (hasField(body, 'userId')) {
      throw new HttpError(400, 'userId não pode ser alterado.');
    }
    if (req.file && body.videoUrl) {
      throw new HttpError(400, 'Envia um ficheiro video ou videoUrl, não ambos.');
    }

    const currentResult = await pool.query(
      `SELECT ${clipColumns} FROM clips WHERE id = $1`,
      [req.params.id],
    );
    if (currentResult.rowCount === 0) {
      throw new HttpError(404, 'Clip não encontrado.');
    }
    const current = currentResult.rows[0];

    const title = hasField(body, 'title') ? requireText(body.title, 'title') : current.title;
    const description = hasField(body, 'description')
      ? optionalText(body.description, 'description')
      : current.description;
    const category = hasField(body, 'category')
      ? requireText(body.category, 'category')
      : current.category;
    const duration = hasField(body, 'durationSeconds')
      ? optionalNumber(body.durationSeconds, 'durationSeconds', Number.MIN_VALUE)
      : optionalNumber(current.duration_seconds, 'durationSeconds', Number.MIN_VALUE);
    const latitude = hasField(body, 'latitude')
      ? optionalNumber(body.latitude, 'latitude', -90, 90)
      : optionalNumber(current.latitude, 'latitude', -90, 90);
    const longitude = hasField(body, 'longitude')
      ? optionalNumber(body.longitude, 'longitude', -180, 180)
      : optionalNumber(current.longitude, 'longitude', -180, 180);
    const sensorData = hasField(body, 'sensorData')
      ? optionalSensorData(body.sensorData)
      : current.sensor_data;
    validateCoordinates(latitude ?? null, longitude ?? null);

    if (req.file) {
      await validateVideoContainer(req.file);
    }
    const videoUrl = req.file
      ? `/uploads/${req.file.filename}`
      : hasField(body, 'videoUrl')
        ? requireVideoUrl(body.videoUrl, 'videoUrl')
        : current.video_url;

    const result = await pool.query(
      `UPDATE clips
       SET title = $2, description = $3, category = $4, video_url = $5,
           duration_seconds = $6, latitude = $7, longitude = $8, sensor_data = $9
       WHERE id = $1
       RETURNING ${clipColumns}`,
      [
        req.params.id,
        title,
        description,
        category,
        videoUrl,
        duration ?? null,
        latitude ?? null,
        longitude ?? null,
        sensorData ?? null,
      ],
    );

    const previousFilePath = localUploadPath(current.video_url);
    if (req.file && previousFilePath && previousFilePath !== req.file.path) {
      try {
        await removeFile(previousFilePath);
      } catch (error) {
        console.error('Clip atualizado, mas não foi possível remover o ficheiro anterior:', error);
        return res.status(500).json({
          error: 'Clip atualizado, mas não foi possível remover o ficheiro de vídeo anterior.',
        });
      }
    }
    res.json(result.rows[0]);
  } catch (error) {
    if (req.file) {
      try {
        await removeFile(req.file.path);
      } catch (cleanupError) {
        console.error('Não foi possível remover um upload rejeitado:', cleanupError);
      }
    }
    next(error);
  }
});

// apagar clip apaga da bd os comentarios vao com o cascade e depois apaga o video do disco
app.delete('/api/clips/:id', requireAuth, requireOwner, async (req, res, next) => {
  if (!/^\d+$/.test(req.params.id)) {
    return res.status(400).json({ error: 'O id do clip tem de ser numérico.' });
  }

  try {
    const result = await pool.query(
      `DELETE FROM clips WHERE id = $1 RETURNING video_url`,
      [req.params.id],
    );
    if (result.rowCount === 0) {
      return res.status(404).json({ error: 'Clip não encontrado.' });
    }

    const filePath = localUploadPath(result.rows[0].video_url);
    if (filePath) {
      try {
        await removeFile(filePath);
      } catch (error) {
        console.error('Clip removido da base de dados, mas não foi possível remover o vídeo:', error);
        return res.status(500).json({
          error: 'Clip removido da base de dados, mas não foi possível remover o ficheiro de vídeo.',
        });
      }
    }
    res.status(204).end();
  } catch (error) {
    next(error);
  }
});

// middleware de erros transforma tudo em json com o codigo certo
// 413 quando o video e grande demais
app.use((error, req, res, next) => {
  if (res.headersSent) {
    return next(error);
  }
  if (error instanceof multer.MulterError) {
    const status = error.code === 'LIMIT_FILE_SIZE' ? 413 : 400;
    return res.status(status).json({ error: error.message });
  }
  if (error.status) {
    return res.status(error.status).json({ error: error.message });
  }
  if (error.statusCode === 404) {
    return res.status(404).json({ error: 'Ficheiro não encontrado.' });
  }
  console.error('Erro no Clip Service:', error);
  res.status(500).json({ error: 'Erro interno no serviço de clips.' });
});

// cria as tabelas e indices se nao existirem e tenta outra vez de 2 em 2 segundos se a bd ainda nao estiver pronta
// rating_avg e uma coluna gerada o postgres calcula sozinho a partir do sum e do count
// os ALTER TABLE sao para bds antigas que ainda nao tinham estas colunas
async function initializeDatabase() {
  while (true) {
    try {
      await pool.query(`
        CREATE TABLE IF NOT EXISTS clips (
          id SERIAL PRIMARY KEY,
          title TEXT NOT NULL,
          description TEXT NOT NULL DEFAULT '',
          category TEXT NOT NULL,
          video_url TEXT NOT NULL,
          user_id TEXT NOT NULL,
          views INTEGER NOT NULL DEFAULT 0,
          likes_count INTEGER NOT NULL DEFAULT 0,
          comments_count INTEGER NOT NULL DEFAULT 0,
          rating_count INTEGER NOT NULL DEFAULT 0,
          rating_sum INTEGER NOT NULL DEFAULT 0,
          rating_avg NUMERIC(3, 2) GENERATED ALWAYS AS (
            CASE WHEN rating_count > 0
              THEN ROUND(rating_sum::numeric / rating_count, 2)
              ELSE 0
            END
          ) STORED,
          duration_seconds NUMERIC,
          latitude NUMERIC,
          longitude NUMERIC,
          sensor_data JSONB,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
        )
      `);
      await pool.query(`
        ALTER TABLE clips
          ADD COLUMN IF NOT EXISTS views INTEGER NOT NULL DEFAULT 0,
          ADD COLUMN IF NOT EXISTS likes_count INTEGER NOT NULL DEFAULT 0,
          ADD COLUMN IF NOT EXISTS comments_count INTEGER NOT NULL DEFAULT 0,
          ADD COLUMN IF NOT EXISTS rating_count INTEGER NOT NULL DEFAULT 0,
          ADD COLUMN IF NOT EXISTS rating_sum INTEGER NOT NULL DEFAULT 0,
          ADD COLUMN IF NOT EXISTS duration_seconds NUMERIC,
          ADD COLUMN IF NOT EXISTS latitude NUMERIC,
          ADD COLUMN IF NOT EXISTS longitude NUMERIC,
          ADD COLUMN IF NOT EXISTS sensor_data JSONB
      `);
      await pool.query(`
        ALTER TABLE clips
          ADD COLUMN IF NOT EXISTS rating_avg NUMERIC(3, 2)
          GENERATED ALWAYS AS (
            CASE WHEN rating_count > 0
              THEN ROUND(rating_sum::numeric / rating_count, 2)
              ELSE 0
            END
          ) STORED
      `);
      // indices para as ordenacoes e filtros do feed nao ficarem lentos
      await pool.query(
        'CREATE INDEX IF NOT EXISTS clips_category_created_at_idx ON clips (category, created_at DESC)',
      );
      await pool.query(
        'CREATE INDEX IF NOT EXISTS clips_user_created_at_idx ON clips (user_id, created_at DESC)',
      );
      await pool.query('CREATE INDEX IF NOT EXISTS clips_views_idx ON clips (views DESC)');
      await pool.query('CREATE INDEX IF NOT EXISTS clips_rating_idx ON clips (rating_avg DESC)');

      await pool.query(`
        CREATE TABLE IF NOT EXISTS comments (
        id SERIAL PRIMARY KEY,
        clip_id INTEGER NOT NULL REFERENCES clips(id) ON DELETE CASCADE,
        user_id TEXT NOT NULL,
        content TEXT NOT NULL,
        created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
      )
      `);

      await pool.query(
        'CREATE INDEX IF NOT EXISTS comments_clip_created_at_idx ON comments (clip_id, created_at DESC)',
      );


      return;
    } catch (error) {
      console.error('Não foi possível inicializar a base de dados de clips; nova tentativa em 2 segundos:', error);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}

const port = Number(process.env.PORT) || 3002;

// so aceita pedidos depois de a bd estar pronta
initializeDatabase().then(() => {
  app.listen(port, () => {
    console.log(`Clip-Service a correr na porta ${port}`);
  });
});
