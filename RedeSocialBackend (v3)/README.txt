clipsnap-backend/
├── docker-compose.yml          # Orquestrador de todos os microsserviços e bases de dados
├── README.md                   # Documentação do projeto para a entrega
├── user-service/               # Microsserviço 1: Utilizadores & Autenticação
│   ├── Dockerfile
│   ├── package.json (ou main.py)
│   └── src/
│       ├── index.js            # Ponto de entrada / servidor HTTP
│       ├── routes/             # Definição dos endpoints REST
│       └── controllers/        # Lógica de negócio (registo, login, perfil)
├── clip-service/               # Microsserviço 2: Publicação e Gestão de Clips
│   ├── Dockerfile
│   ├── package.json
│   └── src/
│       ├── index.js
│       ├── routes/             # Endpoints (upload, feeds por categoria)
│       └── utils/              # Processamento/upload de ficheiros de vídeo
├── interaction-service/        # Microsserviço 3: Likes, Estrelas & Comentários
│   ├── Dockerfile
│   ├── package.json
│   └── src/
│       └── routes/             # Endpoints (comentar, avaliar, listas de favoritos)
└── stats-service/              # Microsserviço 4: Dashboard & Estatísticas de Gamer
    ├── Dockerfile
    ├── package.json
    └── src/
        └── routes/             # Endpoints (estatísticas acumuladas do perfil)


mkdir user-service && cd user-service
npm init -y
npm install express cors dotenv pg

Clip Service
------------
O `docker-compose.yml` inclui o Clip Service na porta 3002 e a sua base de
dados PostgreSQL na porta 5433. A tabela de clips é criada automaticamente.

Endpoints:
- GET /health
- POST /api/clips (JSON: title, category, videoUrl, userId; description opcional)
- GET /api/clips (opcional: ?category=...)
- GET /api/clips/:id

User Service
------------
O User Service usa PostgreSQL e cria a tabela `users` automaticamente. A base
de dados tem um volume Docker para manter as contas quando o serviço reinicia.
Inicia-o com `docker compose up --build -d user-service`.

Endpoints (porta 3001):
- GET /health
- POST /api/auth/register (JSON: gamertag, email, password; bio opcional)
- POST /api/auth/login (JSON: email, password)
- GET /api/users/:id (perfil público)
- PATCH /api/users/:id (gamertag e/ou bio; requer `Authorization: Bearer <token>`)

O registo e o login devolvem `{ "user": {...}, "token": "..." }`. A palavra-passe
tem de ter entre 8 e 128 caracteres; o gamertag aceita 3 a 30 letras, números,
`_` ou `-`. Emails e gamertags não podem repetir (sem distinção entre maiúsculas
e minúsculas). O perfil público nunca inclui email nem hash da palavra-passe.

Para produção, define `JWT_SECRET` como um valor aleatório com pelo menos 32
bytes; o valor predefinido do Compose serve apenas para desenvolvimento.

Interaction Service
-------------------
O Interaction Service (porta 3003) gere likes, avaliações de 1 a 5 estrelas, comentários e listas de favoritos personalizadas para cada clip.

Endpoints:
- GET /health
- POST /api/clips/:clipId/likes (JSON: userId)
- DELETE /api/clips/:clipId/likes (JSON: userId)
- GET /api/clips/:clipId/likes
- POST /api/clips/:clipId/ratings (JSON: userId, rating [1-5])
- GET /api/clips/:clipId/ratings
- POST /api/clips/:clipId/comments (JSON: userId, gamertag, content)
- GET /api/clips/:clipId/comments
- DELETE /api/comments/:id
- POST /api/favorites (JSON: userId, clipId, listName opcional)
- GET /api/users/:userId/favorites (Query opcional: ?listName=...)

Stats Service
-------------
O Stats Service (porta 3004) gere contagens de visualizações (views) de clips, análises e dashboards de estatísticas acumuladas do perfil do jogador.

Endpoints:
- GET /health
- POST /api/clips/:clipId/views (JSON: viewerId opcional)
- GET /api/clips/:clipId/stats
- GET /api/users/:userId/dashboard