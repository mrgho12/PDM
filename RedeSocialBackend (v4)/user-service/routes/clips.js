// src/routes/clips.js
const express = require('express');
const { pool } = require('../db');
const { requireAuth } = require('../middleware/auth');

const router = express.Router();

// Lista branca: nunca metas req.query diretamente no SQL (SQL injection)
const SORT_FIELDS = {
  recent: 'created_at',
  rating: 'rating_avg',
  views: 'views',
  interactions: '(likes_count + comments_count + rating_count)',
};

// ---------- PÚBLICO: listar / pesquisar / ordenar ----------
// GET /api/clips?category=&q=&userId=&sort=&order=&page=&limit=
router.get('/', async (req, res) => {
  try {
    const { category, q, userId } = req.query;
    const sortKey = SORT_FIELDS[req.query.sort] ? req.query.sort : 'recent';
    const order = req.query.order === 'asc' ? 'ASC' : 'DESC';
    const limit = Math.min(parseInt(req.query.limit, 10) || 20, 50);
    const page = Math.max(parseInt(req.query.page, 10) || 1, 1);
    const offset = (page - 1) * limit;

    const where = [];
    const params = [];

    if (category) {
      params.push(category);
      where.push(`category = $${params.length}`);
    }
    if (userId) {
      params.push(String(userId));
      where.push(`user_id::text = $${params.length}`);
    }
    if (q && q.trim()) {
      // escapa % e _ para não funcionarem como wildcards
      const safe = q.trim().replace(/[%_\\]/g, '\\$&');
      params.push(`%${safe}%`);
      where.push(
        `(title ILIKE $${params.length} OR description ILIKE $${params.length})`
      );
    }

    const whereSql = where.length ? `WHERE ${where.join(' AND ')}` : '';

    const countResult = await pool.query(
      `SELECT COUNT(*)::int AS total FROM clips ${whereSql}`,
      params
    );

    const dataParams = [...params, limit, offset];
    const dataResult = await pool.query(
      `SELECT * FROM clips
       ${whereSql}
       ORDER BY ${SORT_FIELDS[sortKey]} ${order}, id DESC
       LIMIT $${dataParams.length - 1} OFFSET $${dataParams.length}`,
      dataParams
    );

    res.json({
      data: dataResult.rows,
      page,
      limit,
      total: countResult.rows[0].total,
      sort: sortKey,
      order: order.toLowerCase(),
    });
  } catch (err) {
    console.error(err);
    res.status(500).json({ error: 'Erro ao listar clips' });
  }
});

// ---------- PÚBLICO: detalhe ----------
router.get('/:id', async (req, res) => {
  try {
    const { rows } = await pool.query('SELECT * FROM clips WHERE id = $1', [
      req.params.id,
    ]);
    if (!rows.length) return res.status(404).json({ error: 'Clip não encontrado' });
    res.json(rows[0]);
  } catch (err) {
    console.error(err);
    res.status(500).json({ error: 'Erro ao obter clip' });
  }
});

// ---------- PÚBLICO: registar visualização ----------
// Endpoint separado: um GET /:id não deve contar como "view" (evita contar
// refreshes, pré-visualizações, crawlers). A app chama isto quando o vídeo
// começa a ser reproduzido.
router.post('/:id/view', async (req, res) => {
  try {
    const { rows } = await pool.query(
      'UPDATE clips SET views = views + 1 WHERE id = $1 RETURNING id, views',
      [req.params.id]
    );
    if (!rows.length) return res.status(404).json({ error: 'Clip não encontrado' });
    res.json(rows[0]);
  } catch (err) {
    console.error(err);
    res.status(500).json({ error: 'Erro ao registar visualização' });
  }
});

// ---------- PRIVADO: verificação de dono ----------
async function requireOwner(req, res, next) {
  try {
    const { rows } = await pool.query('SELECT user_id FROM clips WHERE id = $1', [
      req.params.id,
    ]);
    if (!rows.length) return res.status(404).json({ error: 'Clip não encontrado' });
    if (String(rows[0].user_id) !== req.user.id) {
      return res.status(403).json({ error: 'Só o autor pode alterar este clip' });
    }
    next();
  } catch (err) {
    console.error(err);
    res.status(500).json({ error: 'Erro de autorização' });
  }
}

// PATCH e DELETE: acrescenta requireAuth, requireOwner aos teus handlers
// existentes, por exemplo:
//   router.patch('/:id', requireAuth, requireOwner, handlerExistente);
//   router.delete('/:id', requireAuth, requireOwner, handlerExistente);

module.exports = { router, requireOwner };