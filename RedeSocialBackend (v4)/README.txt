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
- POST /api/clips (requer `Authorization: Bearer <token>`; multipart com title,
  category e video ou JSON com title, category e videoUrl; description opcional)
- GET /api/clips (filtros `category` e `userId`; ordena com `sort=recent|rating|views|interactions`
  e `order=asc|desc`, ambos opcionais)
- GET /api/clips/:id
- GET /api/clips/:id/comments (público; devolve `{ "comments": [...] }`, mais recentes primeiro)
- POST /api/clips/:id/comments (requer token; JSON com `content` até 500 caracteres)
- POST /api/clips/:id/view (regista uma visualização; chamar quando a reprodução começa)
- PATCH /api/clips/:id e DELETE /api/clips/:id (requer token do autor)
- PATCH /internal/clips/:id/counters (atualização interna de likes, comentários e ratings;
  requer `X-Internal-Key`)

Interaction Service
-------------------
O Interaction Service usa PostgreSQL próprio, persistido no volume
`interaction-db-data`, e partilha `JWT_SECRET` com o User Service.

Endpoints (porta 3003):
- GET /health
- POST /api/clips/:id/like (requer token; cria like, repetição é segura)
- DELETE /api/clips/:id/like (requer token; remove o like do utilizador autenticado)
- GET /api/clips/:id/like (requer token; consulta se o utilizador já gostou)
- GET /api/clips/:id/likes (público; devolve a contagem)

Os likes ficam guardados por utilizador e clip. O serviço confirma que o clip
existe e atualiza o contador interno do Clip Service com `INTERNAL_API_KEY`.
Usa uma chave própria em produção; nunca a coloques na app Android.

User Service
------------
O User Service usa PostgreSQL e cria a tabela `users` automaticamente. A base
de dados tem um volume Docker para manter as contas quando o serviço reinicia.
Inicia-o com `docker compose up --build -d user-service`.

Endpoints (porta 3001):
- GET /health
- POST /api/auth/register (JSON: gamertag, email, password; bio opcional)
- POST /api/auth/login (JSON: email, password)
- GET /api/users?q=<texto>&page=1&limit=20 (pesquisa pública por gamertag; limit máximo 50)
- GET /api/users/:id (perfil público, incluindo `clips` publicados por esse utilizador)
- PATCH /api/users/:id (gamertag e/ou bio; requer `Authorization: Bearer <token>`)

O registo e o login devolvem `{ "user": {...}, "token": "..." }`. A palavra-passe
tem de ter entre 8 e 128 caracteres; o gamertag aceita 3 a 30 letras, números,
`_` ou `-`. Emails e gamertags não podem repetir (sem distinção entre maiúsculas
e minúsculas). O perfil público nunca inclui email nem hash da palavra-passe.
O endpoint do perfil devolve também `clips`, uma lista dos clips publicados pelo
utilizador, obtida do Clip Service. Se o Clip Service estiver indisponível, o
perfil responde com HTTP 503 em vez de devolver uma lista incompleta.

Para produção, define `JWT_SECRET` como um valor aleatório com pelo menos 32
bytes; o valor predefinido do Compose serve apenas para desenvolvimento.



Testes automatizados
--------------------
Os testes são de integração HTTP e usam os serviços e as bases de dados do
Docker Compose. Iniciar os serviços:

    sudo docker compose up --build -d user-service clip-service interaction-service

Executar os testes dentro dos contentores:

    sudo docker compose exec -T user-service npm test
    sudo docker compose exec -T clip-service npm test
    sudo docker compose exec -T interaction-service npm test

O teste do User Service cria uma conta temporária e remove-a no fim. O teste
do Clip Service regista dois utilizadores temporários, testa que só o autor
pode criar, atualizar e apagar clips, e remove os registos de teste, o clip e
o ficheiro carregado no fim. O teste do Interaction Service verifica likes,
autenticação, repetição idempotente, estado por utilizador e contagem; elimina
os dados de teste ao terminar.

As escritas de clips requerem `Authorization: Bearer <token>` emitido pelo
User Service. O serviço associa o clip ao `sub` do token; `userId` já não é
obrigatório no pedido e, se enviado, tem de corresponder ao utilizador
autenticado. O valor de `JWT_SECRET` tem de ser igual nos três serviços.
O endpoint interno de contadores usa `INTERNAL_API_KEY`; o valor predefinido
do Compose serve apenas para desenvolvimento. As rotas de listagem dos clips
devolvem uma lista, filtrável por utilizador e categoria.

Exemplos rápidos:

    curl --get --data-urlencode 'q=Jogador' 'http://localhost:3001/api/users'
    curl 'http://localhost:3002/api/clips?userId=UUID&sort=views&order=desc'
    curl -X POST 'http://localhost:3002/api/clips/1/view'
    curl -X POST 'http://localhost:3003/api/clips/1/like' -H 'Authorization: Bearer TOKEN'
    curl 'http://localhost:3003/api/clips/1/likes'

Para a ordenação por rating/interações, os contadores são atualizados por
serviços internos, usando a chave configurada em `INTERNAL_API_KEY`.


Teste para registar views (depois de iniciar user-service e clip-service)
--------------------

Registar uma conta de teste:
curl -i -X POST http://localhost:3001/api/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"gamertag":"JogadorDemo2026","email":"jogador.demo.2026@example.com","password":"TesteSeguro2026"}'

Fazer login na conta de teste(caso já exista):
curl -i -X POST http://localhost:3001/api/auth/login \
  -H 'Content-Type: application/json' \
  -d '{"email":"jogador.demo.2026@example.com","password":"TesteSeguro2026"}'

Criar um clip autenticado e usar o token devolvido ao registar/login:
TOKEN='cola_aqui_o_valor_de_token'
curl -i -X POST http://localhost:3002/api/clips \
  -H "Authorization: Bearer $TOKEN" \
  -H 'Content-Type: application/json' \
  -d '{"title":"Clip de teste","category":"gaming","videoUrl":"https://example.com/video.mp4"}'

Usar id do clip acima para registar uma view:
curl -i -X POST http://localhost:3002/api/clips/ID_DO_CLIP/view

Para ver os clips de um user específico:
curl -i http://localhost:3001/api/users/ID_DO_USER