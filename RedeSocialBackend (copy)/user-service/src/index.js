const express = require('express');
const cors = require('cors');
const app = express();

app.use(cors());
app.use(express.json());

// Rota de teste de saúde do serviço
app.get('/health', (req, res) => {
  res.json({ status: 'User Service a funcionar!' });
});

// Rota simples de perfil
app.get('/api/users/:id', (req, res) => {
  const { id } = req.params;
  res.json({ id, gamertag: 'ProGamer99', bio: 'Main Mid Laner', followers: 42 });
});

const PORT = process.env.PORT || 3001;
app.listen(PORT, () => {
  console.log(`User-Service a correr na porta ${PORT}`);
});