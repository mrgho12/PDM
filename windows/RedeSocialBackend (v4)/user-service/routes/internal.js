// src/routes/internal.js
const express = require('express');
const { pool } = require('../db');
const { requireInternalKey } = require('../middleware/auth');

const router = express.Router();
router.use(requireInternalKey);

// PATCH /internal/clips/:id/counters
// body: { likes: +1, comments: 0, ratingCount: +1, ratingSum: +4 }
// Valores são DELTAS (podem ser negativos, ex.: remover um like = -1).
// Mudar rating de 3 para 5: ratingCount: 0, ratingSum: +2
router.patch('/clips/:id/counters', async (req, res) => {
  try {
    const n = (v) => (Number.isInteger(v) ? v : 0);
    const { likes, comments, ratingCount, ratingSum } = req.body;

    const { rows } = await pool.query(
      `UPDATE clips SET
         likes_count    = GREATEST(0, likes_count    + $2),
         comments_count = GREATEST(0, comments_count + $3),
         rating_count   = GREATEST(0, rating_count   + $4),
         rating_sum     = GREATEST(0, rating_sum     + $5)
       WHERE id = $1
       RETURNING id, likes_count, comments_count, rating_count, rating_sum, rating_avg`,
      [req.params.id, n(likes), n(comments), n(ratingCount), n(ratingSum)]
    );
    if (!rows.length) return res.status(404).json({ error: 'Clip não encontrado' });
    res.json(rows[0]);
  } catch (err) {
    console.error(err);
    res.status(500).json({ error: 'Erro ao atualizar contadores' });
  }
});

module.exports = router;