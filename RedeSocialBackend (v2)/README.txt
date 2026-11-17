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