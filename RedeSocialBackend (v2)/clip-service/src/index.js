const crypto = require('node:crypto');
const fs = require('node:fs');
const fsPromises = require('node:fs/promises');
const path = require('node:path');
const express = require('express');
const cors = require('cors');
const multer = require('multer');
const { Pool } = require('pg');

const app = express();
const pool = new Pool({
  host: process.env.DB_HOST || 'localhost',
  port: Number(process.env.DB_PORT) || 5432,
  database: process.env.DB_NAME || 'clip_db',
  user: process.env.DB_USER || 'admin',
  password: process.env.DB_PASSWORD || 'secret',
});

const uploadDir = path.resolve(process.env.UPLOAD_DIR || path.join(__dirname, '..', 'uploads'));
const maxVideoSizeMb = Number(process.env.MAX_VIDEO_SIZE_MB || 100);
const videoExtensions = {
  'video/mp4': 'mp4',
  'video/quicktime': 'mov',
  'video/webm': 'webm',
};

if (!Number.isFinite(maxVideoSizeMb) || maxVideoSizeMb <= 0) {
  throw new Error('MAX_VIDEO_SIZE_MB deve ser um número positivo.');
}

fs.mkdirSync(uploadDir, { recursive: true });

class HttpError extends Error {
  constructor(status, message) {
    super(message);
    this.status = status;
  }
}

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
app.use('/uploads', express.static(uploadDir, { index: false }));

const clipColumns = `
  id, title, description, category, video_url, user_id,
  duration_seconds, latitude, longitude, sensor_data, created_at
`;

function isObject(value) {
  return value !== null && typeof value === 'object' && !Array.isArray(value);
}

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

app.post('/api/clips', upload.single('video'), async (req, res, next) => {
  try {
    const body = req.body || {};
    if (!isObject(body)) {
      throw new HttpError(400, 'O corpo do pedido tem de ser um objeto.');
    }

    const title = requireText(body.title, 'title');
    const category = requireText(body.category, 'category');
    const userId = requireText(body.userId, 'userId');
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
        userId,
        duration ?? null,
        latitude ?? null,
        longitude ?? null,
        sensorData ?? null,
      ],
    );
    res.status(201).json(result.rows[0]);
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

app.get('/api/clips', async (req, res, next) => {
  const { category } = req.query;
  if (category !== undefined && typeof category !== 'string') {
    return res.status(400).json({ error: 'category tem de ser um único valor de texto.' });
  }

  try {
    const result = category
      ? await pool.query(
        `SELECT ${clipColumns} FROM clips WHERE category = $1 ORDER BY created_at DESC`,
        [category],
      )
      : await pool.query(`SELECT ${clipColumns} FROM clips ORDER BY created_at DESC`);
    res.json(result.rows);
  } catch (error) {
    next(error);
  }
});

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

app.patch('/api/clips/:id', upload.single('video'), async (req, res, next) => {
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
    if (previousFilePath && previousFilePath !== (req.file && req.file.path)) {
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

app.delete('/api/clips/:id', async (req, res, next) => {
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
          duration_seconds NUMERIC,
          latitude NUMERIC,
          longitude NUMERIC,
          sensor_data JSONB,
          created_at TIMESTAMPTZ NOT NULL DEFAULT NOW()
        )
      `);
      await pool.query(`
        ALTER TABLE clips
          ADD COLUMN IF NOT EXISTS duration_seconds NUMERIC,
          ADD COLUMN IF NOT EXISTS latitude NUMERIC,
          ADD COLUMN IF NOT EXISTS longitude NUMERIC,
          ADD COLUMN IF NOT EXISTS sensor_data JSONB
      `);
      await pool.query(
        'CREATE INDEX IF NOT EXISTS clips_category_created_at_idx ON clips (category, created_at DESC)',
      );
      return;
    } catch (error) {
      console.error('Não foi possível inicializar a base de dados de clips; nova tentativa em 2 segundos:', error);
      await new Promise((resolve) => setTimeout(resolve, 2000));
    }
  }
}

const port = Number(process.env.PORT) || 3002;

initializeDatabase().then(() => {
  app.listen(port, () => {
    console.log(`Clip-Service a correr na porta ${port}`);
  });
});
