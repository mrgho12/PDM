clipsnap-backend & client/
├── docker-compose.yml          # Orquestrador de todos os microsserviços e respetivas bases de dados PostgreSQL
├── README.txt                  # Documentação completa do projeto
├── user-service/               # Microsserviço 1: Utilizadores & Autenticação (Porta 3001)
│   ├── Dockerfile
│   ├── package.json
│   └── src/
│       ├── index.js            # Servidor HTTP Express, rotas de auth e perfis
│       └── db.js               # Conexão PostgreSQL e migrações da tabela users
├── clip-service/               # Microsserviço 2: Publicação e Gestão de Clips (Porta 3002)
│   ├── Dockerfile
│   ├── package.json
│   └── src/
│       └── index.js            # Upload de ficheiros de vídeo (Multer), geolocalização e rotas de clips
├── interaction-service/        # Microsserviço 3: Likes, Estrelas, Comentários & Favoritos (Porta 3003)
│   ├── Dockerfile
│   ├── package.json
│   └── src/
│       ├── index.js            # Endpoints REST para interações dos utilizadores
│       └── db.js               # Migrações para likes, ratings, comments e favorites
└── stats-service/              # Microsserviço 4: Dashboard & Estatísticas de Gamer (Porta 3004)
    ├── Dockerfile
    ├── package.json
    └── src/
        ├── index.js            # Registo de visualizações (views) e métricas de perfil
        └── db.js               # Migrações para clip_views e user_stats_cache


- POR FAVOR TESTAR QUANDO POSSIVEL
RedeSocialFrontend/         # Frontend / App Android (Kotlin & Jetpack Compose)
└── src/
    └── main/java/com/clipsnap/app/
       ├── data/           # Interfaces Retrofit (ApiService.kt) para os 4 microsserviços
       └── ui/             # ViewModels e Ecrãs (FeedScreen.kt)


Visão Geral da Arquitetura
--------------------------
O projeto segue uma arquitetura de microsserviços no backend desenvolvida em Node.js com Express e PostgreSQL, isolados em contentores Docker e orquestrados via Docker Compose. Do lado do cliente, temos uma aplicação nativa Android em Kotlin com Jetpack Compose que consome estas APIs REST.

Clip Service
------------
O `docker-compose.yml` inclui o Clip Service na porta 3002 e a sua base de
dados PostgreSQL na porta 5437. A tabela de clips é criada automaticamente.

Endpoints:
- GET /health
- POST /api/clips (Multipart form: video, title, category, userId, durationSeconds, etc.)
- GET /api/clips (opcional: ?category=...)
- GET /api/clips/:id

User Service
------------
O User Service usa PostgreSQL (porta 5436) e cria a tabela `users` automaticamente.

Endpoints (porta 3001):
- GET /health
- POST /api/auth/register (JSON: gamertag, email, password; bio opcional)
- POST /api/auth/login (JSON: email, password)
- GET /api/users/:id (perfil público)
- PATCH /api/users/:id (gamertag e/ou bio; requer `Authorization: Bearer <token>`)

Interaction Service
-------------------
O Interaction Service (porta 3003, base de dados na porta 5438) gere likes, avaliações de 1 a 5 estrelas, comentários e listas de favoritos personalizadas para cada clip.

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
O Stats Service (porta 3004, base de dados na porta 5439) gere contagens de visualizações (views) de clips, análises e dashboards de estatísticas acumuladas do perfil do jogador.

Endpoints:
- GET /health
- POST /api/clips/:clipId/views (JSON: viewerId opcional)
- GET /api/clips/:clipId/stats
- GET /api/users/:userId/dashboard
