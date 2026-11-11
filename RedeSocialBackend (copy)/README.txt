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