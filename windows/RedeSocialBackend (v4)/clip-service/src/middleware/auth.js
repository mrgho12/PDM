const jwt = require('jsonwebtoken');

function requireAuth(req, res, next) {
  const authorization = req.get('authorization');
  const match = authorization && authorization.match(/^Bearer ([^\s]+)$/i);
  if (!match) {
    return res.status(401).json({ error: 'É necessário um token Bearer válido.' });
  }

  try {
    const payload = jwt.verify(match[1], process.env.JWT_SECRET, {
      algorithms: ['HS256'],
    });
    if (typeof payload.sub !== 'string' || !payload.sub) {
      return res.status(401).json({ error: 'Token inválido ou expirado.' });
    }
    req.user = { id: payload.sub };
    next();
  } catch {
    res.status(401).json({ error: 'Token inválido ou expirado.' });
  }
}

module.exports = { requireAuth };
