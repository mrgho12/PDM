// src/middleware/auth.js
const jwt = require('jsonwebtoken');

function requireAuth(req, res, next) {
  const [type, token] = (req.headers.authorization || '').split(' ');
  if (type !== 'Bearer' || !token) {
    return res.status(401).json({ error: 'Token em falta' });
  }
  try {
    const payload = jwt.verify(token, process.env.JWT_SECRET);
    const id = payload.sub || payload.id || payload.userId;
    if (!id) return res.status(401).json({ error: 'Token inválido' });
    req.user = { id: String(id) };
    next();
  } catch {
    res.status(401).json({ error: 'Token inválido ou expirado' });
  }
}

// Serviço-para-serviço (Interaction Service -> Clip Service)
function requireInternalKey(req, res, next) {
  if (req.headers['x-internal-key'] !== process.env.INTERNAL_API_KEY) {
    return res.status(403).json({ error: 'Acesso interno negado' });
  }
  next();
}

module.exports = { requireAuth, requireInternalKey };