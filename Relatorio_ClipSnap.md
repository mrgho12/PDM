# Relatório do Trabalho Prático: ClipSnap

**Unidade Curricular:** Programação de Dispositivos Móveis  
**Projeto:** ClipSnap: Rede social de partilha de clips de vídeojogos  
**Data:** 15/12/2026   
**Código-fonte:** [https://github.com/mrgho12/PDM](https://github.com/mrgho12/PDM)  
**Vídeo de demonstração:** [Vídeo de demonstração](https://drive.google.com/file/d/1IVf1LulCxFvBMtRhzwbzZ_xNs9hhmAiA/view?usp=drive_link)  
---

## 1. Descrição da Aplicação

O **ClipSnap** é uma aplicação móvel social para publicação, descoberta e partilha de clips de vídeo curtos. A aplicação foi criada para um público interessado em conteúdos de gaming ou entretenimento, permitindo que utilizadores publiquem os seus melhores momentos, interajam com a comunidade e acompanhem o desempenho das suas publicações.

A aplicação suporta dois tipos de utilização:
- **Visitante (não autenticado):** pode consultar o feed, pesquisar/filtrar conteúdos, ver perfis públicos e consultar comentários/ratings/contagens públicas.
- **Utilizador (autenticado):** dispõe de todas as funcionalidades do visitante e, adicionalmente, pode publicar clips, comentar, gostar (like), avaliar (1–5 estrelas), criar listas de favoritos, seguir outros utilizadores, trocar mensagens/partilhar clips e consultar o seu dashboard pessoal.

O sistema segue uma arquitetura **cliente móvel (Kotlin) + backend (Docker), distribuído de microsserviços**, com comunicação via **REST/JSON**.

### 1.1. Funcionalidades principais

| Requisito do enunciado | Implementação no ClipSnap |
|---|---|
| Utilização por visitantes e registados | Feed/perfis públicos sem token; ações de escrita em JWT Bearer |
| Ver e pesquisar conteúdos | `GET /api/clips` (filtros `category`, `userId`, `sort`, `order`) e `GET /api/categories`; pesquisa no feed por título/descrição/categoria/autor |
| Ver e pesquisar utilizadores registados | `GET /api/users?q=` (pesquisa por gamertag, paginada) e `GET /api/users/:id` |
| Perfil com **username**, descrição e conteúdos publicados | Perfil público devolve `gamertag`, `bio`, `createdAt`, contadores de seguidores e lista `clips` |
| Conteúdos categorizados | Campo `category` no clip; endpoint `GET /api/categories` |
| Apresentação por ratings/visualizações/interações | Ordenação `rating`, `views`, `interactions`, `recent`; feed "Populares"/"Mais vistos"/"Rating" |
| Feed personalizado para **Utilizadores** | Modo "Para ti": pontuação com base em seguidos, categorias de interesse (likes/ratings/favoritos) e popularidade |
| Publicar novos conteúdos | `POST /api/clips` (multipart com ficheiro de vídeo ou JSON com `videoUrl`) |
| Comentar conteúdos | `POST/GET /api/clips/:id/comments` |
| Avaliar conteúdos | Ratings de 1–5 estrelas (`PUT/DELETE/GET /api/clips/:id/rating`, resumo em `/ratings`) |
| Listas de favoritos com nome | CRUD de listas e adição/remoção de clips em `/api/favorites/lists` |
| Partilhar conteúdos com outros utilizadores | Mensagem com `clipId` via Message Service (`POST /api/messages`) |
| Publicação por dados locais ou gravação ao vivo | App permite escolher vídeo da galeria ou gravar com a câmara (`ACTION_VIDEO_CAPTURE`) |
| Metadados/hardware na gravação | GPS (latitude/longitude) e acelerómetro recolhidos na app e enviados em `sensorData`/campos do clip |
| Histórico e dashboard de estatísticas | Dashboard do autor com totais, clip mais visto e histograma de ratings; histórico no perfil |
| Ferramentas sociais (seguir, likes, mensagens) | Follow/unfollow, likes, conversas/mensagens e partilha de clips |
| Notificações de novos conteúdos | WorkManager periódico + verificação na app aberta; notificações locais Android |
| Degradação Graciosa | Timeouts entre serviços, respostas 503 quando dependências indisponíveis, falhas isoladas no cliente; parcialmente implementado |
| Offline | Guarda sessão localmente (`SharedPreferences`); cache em memória no ViewModel; não garante que feed esteja disponível offline |

---

## 2. Arquitetura Geral

### 2.1. Visão global

A solução é composta por:
- **Aplicação móvel Android** (Kotlin + Jetpack Compose), com arquitetura **MVVM** (Model-View-ViewModel).
- **4 microsserviços backend** (Node.js/Express), cada um com a sua base de dados PostgreSQL e API REST.
- **Docker Compose** para orquestração dos serviços e bases de dados.

## Arquitetura do Sistema

A aplicação Android está construída com **Jetpack Compose** e **MVVM**, separando a interface da lógica e do acesso aos dados.

## App Android

* **UI (Screens):** os ecrãs que o utilizador vê e onde faz as ações.
* **`ClipViewModel`:** segura o estado do ecrã e coordena o que acontece quando o utilizador interage com a app.
* **Retrofit APIs:** a camada de rede que fala com os serviços de _backend_.
* **`SessionManager`:** guarda a sessão ativa no `SharedPreferences` para o utilizador não ter de fazer login sempre.
* **`NotificationChecker`:** usa o `WorkManager` para correr verificações em segundo plano.

## Backend 

Em vez de termos um backend único, cada área tem o seu próprio serviço e a sua base de dados **PostgreSQL** separada:

* **`user-service` (`:3001`)** → `user-db`: login, registo, perfis e relações de *follow*.
* **`clip-service` (`:3002`)** → `clip-db`: upload e gestão de clips, mais os comentários.
* **`interaction-service` (`:3003`)** → `interaction-db`: likes, ratings e favoritos.
* **`message-service` (`:3004`)** → `message-db`: mensagens diretas e partilha de clips.

## Interligação

A app envia pedidos HTTP para as portas `:3001` a `:3004` consoante a funcionalidade usada, e cada microserviço lê e escreve apenas na sua própria base de dados.

### 2.2. Princípios aplicados

- **Separação de responsabilidades:** cada microsserviço gere um domínio funcional e os seus dados.
- **Base de dados por serviço:** isolamento de dados -> padrão _database-per-service_.
- **REST stateless:** autenticação por JWT Bearer onde os serviços validam o token localmente com segredo partilhado.
- **Comunicação inter-serviços controlada:** 
  - `user-service` consulta o `clip-service` para incluir clips no perfil.
  - `interaction-service` valida clips e atualiza contadores no `clip-service` via endpoint interno protegido por `X-Internal-Key`.
  - `message-service` valida utilizador/clip nos serviços respetivos.
- **Graceful degradation:** timeouts (3s) nas chamadas entre serviços; erros de dependência originam 502/503. No frontend, falhas de likes/ratings/mensagens são tratadas localmente sem bloquear o feed.

---

## 3. Infraestrutura e Desenvolvimento

### 3.1. Docker Compose
O ficheiro `docker-compose.yml` contém 8 contentores (4 serviços + 4 bases de dados PostgreSQL).

| Serviço | Porta host | Base de dados | Porta BD (host) | Volume |
|---|---:|---|---:|---|
| user-service | 3001 | user-db (`user_db`) | 5432 | `user-db-data` |
| clip-service | 3002 | clip-db (`clip_db`) | 5433 | `clip-db-data` (BD) e `clip-uploads` (ficheiros de vídeo) |
| interaction-service | 3003 | interaction-db (`interaction_db`) | — | `interaction-db-data` |
| message-service | 3004 | message-db (`message_db`) | — | `message-db-data` |

As bases de dados `interaction-db` e `message-db` não são expostas no host; só são acessíveis aos respetivos serviços dentro da rede Docker.

### 3.2. Configuração (variáveis de ambiente)
- `JWT_SECRET`: segredo partilhado para assinatura/validação de JWT.
- `INTERNAL_API_KEY`: chave para chamadas internas de contadores.
- `CLIP_SERVICE_URL` e `USER_SERVICE_URL`: URLs internox na rede Docker.
- `DB_HOST/PORT/NAME/USER/PASSWORD`: configuração PostgreSQL por serviço.
- `UPLOAD_DIR`, `MAX_VIDEO_SIZE_MB`: armazenamento e limite de upload (100 MB).

### 3.3. Execução e testes
```bash
# Arrancar serviços
docker compose up --build -d user-service clip-service interaction-service message-service

# Testes de integração (dentro dos contentores)
docker compose exec -T user-service npm test
docker compose exec -T clip-service npm test
docker compose exec -T interaction-service npm test
```
Os testes são de integração HTTP contra os serviços/bases de dados em execução no Docker Compose. Existem testes para o User Service, Clip Service e Interaction Service. Message Service não tem testes automáticos.

---

## 4. Design dos Microsserviços (Backend)

## 4.1. User Service (:3001)

### Responsabilidade
Gestão de contas, autenticação, perfis públicos, pesquisa de utilizadores e relações de _follow_.

### Modelo de dados

**Tabela `users`**
| Campo | Tipo | Restrições/Notas |
|---|---|---|
| id | UUID | PK |
| gamertag | VARCHAR(30) | único (case-insensitive, índice em `LOWER(gamertag)`), `[a-zA-Z0-9_-]` |
| email | VARCHAR(254) | único; normalizado para minúsculas antes de ser guardado |
| password_hash | TEXT | hash `scrypt` (não necessário, mas utilizado em apps reais) |
| bio | VARCHAR(500) | máx. 500 chars, default `''` |
| created_at | TIMESTAMPTZ | default `NOW()` |

**Tabela `follows`**
| Campo | Tipo | Restrições/Notas |
|---|---|---|
| follower_id | UUID | FK -> `users(id)` ON DELETE CASCADE (seguidor) |
| followee_id | UUID | FK -> `users(id)` ON DELETE CASCADE (seguido) |
| created_at | TIMESTAMPTZ | default `NOW()` |
| PK | (follower_id, followee_id) | impede duplicados |
| CHECK | follower_id <> followee_id | impede auto-follow |

Índice: `follows_followee_idx (followee_id)`.

### API REST

| Método | Endpoint | Autenticação | Descrição |
|---|---|---:|---|
| GET | `/health` | Não | Health check + teste à BD |
| POST | `/api/auth/register` | Não | Registo (gamertag, email, password, bio opcional); devolve `{user, token}` |
| POST | `/api/auth/login` | Não | Login; devolve `{user, token}` |
| GET | `/api/users?q=&page=&limit=` | Não | Pesquisa paginada por gamertag (`limit` máx. 50) |
| GET | `/api/users/:id` | Não | Perfil público + `followersCount`, `followingCount` e `clips` publicados |
| PATCH | `/api/users/:id` | Sim | Edita o próprio perfil (`gamertag` e/ou `bio`) |
| GET | `/api/users/:id/followers` | Não | Lista seguidores |
| GET | `/api/users/:id/following` | Não | Lista utilizadores seguidos |
| GET | `/api/users/:id/follow` | Sim | Indica se o utilizador autenticado segue `:id` |
| POST | `/api/users/:id/follow` | Sim | Seguir utilizador |
| DELETE | `/api/users/:id/follow` | Sim | Deixar de seguir |

### Decisões de design
- **Password hashing:** `scrypt` com salt aleatório (padrão em _cybersecurity_).
- **JWT:** token HS256 com `sub`, `iat`, `exp` (validade 7 dias), gerado/validado no serviço.
- **Privacidade:** perfil público nunca expõe email nem hash da password.
- **Integração com Clip Service:** `GET /api/users/:id` obtém clips publicados via `GET {CLIP_SERVICE_URL}/api/clips?userId=...` com timeout de 3s. Se o Clip Service falhar, responde **503** (evita devolver perfil inconsistente).
- **Validação robusta:** validação de UUID, gamertag, email, password, paginação e body JSON.

## 4.2. Clip Service (:3002)

### Responsabilidade
Publicação e gestão de clips de vídeo, armazenamento de ficheiros, metadados de gravação, comentários, visualizações, listagem/ordenação/categorias e dashboard do autor.

### Modelo de dados

**Tabela `clips`**
| Campo | Tipo | Notas |
|---|---|---|
| id | SERIAL | PK |
| title | TEXT | obrigatório |
| description | TEXT | default `''` |
| category | TEXT | categoria do conteúdo |
| video_url | TEXT | URL externo ou caminho local `/uploads/...` |
| user_id | TEXT (UUID do autor) | dono do clip |
| views | INTEGER | default 0 |
| likes_count | INTEGER | default 0 (atualizado por serviço interno) |
| comments_count | INTEGER | default 0 |
| rating_count | INTEGER | default 0 |
| rating_sum | INTEGER | default 0 |
| rating_avg | NUMERIC(3,2) | **coluna gerada** (`rating_sum/rating_count`) |
| duration_seconds | NUMERIC | opcional |
| latitude / longitude | NUMERIC | opcionais (GPS) |
| sensor_data | JSONB | metadados de sensores/dispositivo |
| created_at | TIMESTAMPTZ | default `NOW()` |

**Tabela `comments`**
| Campo | Tipo | Notas |
|---|---|---|
| id | SERIAL | PK |
| clip_id | INTEGER | FK -> `clips(id)` ON DELETE CASCADE |
| user_id | TEXT | autor |
| content | TEXT | 1–500 chars |
| created_at | TIMESTAMPTZ | default `NOW()` |


### API REST

| Método | Endpoint | Auth | Descrição |
|---|---|---:|---|
| GET | `/health` | Não | Health check |
| POST | `/api/clips` | Sim | Cria clip (multipart `video` + campos, ou JSON com `videoUrl`) |
| GET | `/api/clips` | Não | Lista clips; filtros `category`, `userId`; `sort=recent|rating|views|interactions`; `order=asc|desc` |
| GET | `/api/clips/:id` | Não | Detalhe de um clip |
| GET | `/api/clips/:id/stats` | Não | Estatísticas de um clip |
| POST | `/api/clips/:id/view` | Não | Incrementa visualizações (chamado ao iniciar reprodução) |
| GET | `/api/clips/:clipId/comments` | Não | Lista comentários do clip |
| POST | `/api/clips/:clipId/comments` | Sim | Adiciona comentário (atualiza `comments_count` em transação) |
| GET | `/api/categories` | Não | Categorias existentes com contagem |
| GET | `/api/users/:userId/dashboard` | Sim (próprio) | Dashboard agregado do autor |
| PATCH | `/api/clips/:id` | Sim (autor) | Atualiza metadados/ficheiro |
| DELETE | `/api/clips/:id` | Sim (autor) | Remove clip e ficheiro local |
| PATCH | `/internal/clips/:id/counters` | Interna (`X-Internal-Key`) | Atualiza contadores (likes/comments/rating) de forma atómica |


## 4.3. Interaction Service (:3003)

### Responsabilidade
Gestão de interações sociais sobre clips: likes, ratings (1–5 estrelas), listas de favoritos e agregação de interações do utilizador.

### Modelo de dados

**Tabela `likes`**
| Campo | Tipo | Notas |
|---|---|---|
| user_id | UUID | PK composta |
| clip_id | INTEGER | PK composta |
| created_at | TIMESTAMPTZ | default `NOW()` |

**Tabela `ratings`**
| Campo | Tipo | Notas |
|---|---|---|
| user_id | UUID | PK composta |
| clip_id | INTEGER | PK composta |
| stars | SMALLINT | 1..5 (`CHECK`) |
| created_at / updated_at | TIMESTAMPTZ | |

**Tabela `favorite_lists`**
| Campo | Tipo | Notas |
|---|---|---|
| id | SERIAL | PK |
| user_id | UUID | dono da lista |
| name | VARCHAR(60) | único por utilizador |
| created_at | TIMESTAMPTZ | |

**Tabela `favorite_items`**
| Campo | Tipo | Notas |
|---|---|---|
| list_id | INTEGER | FK -> `favorite_lists(id)` ON DELETE CASCADE |
| clip_id | INTEGER | clip guardado |
| added_at | TIMESTAMPTZ | |
| PK | (list_id, clip_id) | evita duplicados |

### API REST

| Método | Endpoint | Auth | Descrição |
|---|---|---:|---|
| GET | `/health` | Não | Health check |
| GET | `/api/clips/:clipId/likes` | Não | Contagem de likes |
| GET | `/api/clips/:clipId/like` | Sim | Estado do like do utilizador |
| POST | `/api/clips/:clipId/like` | Sim | Dar like|
| DELETE | `/api/clips/:clipId/like` | Sim | Remover like |
| GET | `/api/clips/:clipId/ratings` | Não | Média, total e histograma do clip |
| GET | `/api/clips/:clipId/rating` | Sim | Rating do utilizador |
| PUT | `/api/clips/:clipId/rating` | Sim | Criar/atualizar rating (1–5) |
| DELETE | `/api/clips/:clipId/rating` | Sim | Remover rating |
| GET | `/api/ratings/histogram?clipIds=...` | Não | Histograma agregado (dashboard) |
| GET | `/api/favorites/lists` | Sim | Listas do utilizador com `clipIds` |
| POST | `/api/favorites/lists` | Sim | Criar lista |
| PATCH | `/api/favorites/lists/:listId` | Sim | Renomear lista |
| DELETE | `/api/favorites/lists/:listId` | Sim | Apagar lista |
| POST | `/api/favorites/lists/:listId/clips` | Sim | Adicionar clip à lista |
| DELETE | `/api/favorites/lists/:listId/clips/:clipId` | Sim | Remover clip da lista |
| GET | `/api/me/interactions` | Sim | Likes/ratings/favoritos do utilizador (personalização do feed) |

## 4.4. Message Service (:3004)

### Responsabilidade
Mensagens diretas entre utilizadores e partilha de clips por mensagem.

### Modelo de dados

**Tabela `messages`**
| Campo | Tipo | Notas |
|---|---|---|
| id | SERIAL | PK |
| sender_id | UUID | remetente |
| recipient_id | UUID | destinatário |
| content | VARCHAR(1000) | texto opcional |
| clip_id | INTEGER | opcional (partilha de clip) |
| created_at | TIMESTAMPTZ | default `NOW()` |
| read_at | TIMESTAMPTZ | marcação de leitura |
| CHECK | `content IS NOT NULL OR clip_id IS NOT NULL` | mensagem tem texto e/ou clip |

Índices: par de conversa + data; índice parcial para não lidas.

### API REST

| Método | Endpoint | Auth | Descrição |
|---|---|---:|---|
| GET | `/health` | Não | Health check |
| POST | `/api/messages` | Sim | Envia mensagem (`recipientId`, `content?`, `clipId?`) |
| GET | `/api/messages/conversations` | Sim | Lista conversas, última mensagem e não lidas |
| GET | `/api/messages/with/:userId` | Sim | Mensagens da conversa; marca recebidas como lidas |
| GET | `/api/messages/unread-count` | Sim | Número de mensagens não lidas |

### Decisões de design
- **Validação inter-serviços:** confirma destinatário no User Service e clip no Clip Service; se dependência indisponível devolve 503.
- **Regras de negócio:** impede envio para si próprio; valida UUID/clipId; limita tamanho da mensagem.
- **Leitura:** ao abrir conversa, marca mensagens recebidas como lidas (`read_at`).

---

## 5. Aplicação Móvel

- **Publicação:** vídeo da galeria (`GetContent`) ou gravado com a câmara (`ACTION_VIDEO_CAPTURE` + `FileProvider`); a duração é lida dos metadados do vídeo.
- **Sensores:** GPS (`LocationManager`, com permissão em runtime) envia latitude/longitude; o acelerómetro recolhe amostras e envia média/máximo em `sensorData`.
- **Feed:** modos Para ti, Populares, Recentes, Rating e Mais vistos, com filtro por categoria e pesquisa de clips e utilizadores.
- **Dashboard:** no perfil próprio mostra totais de clips, visualizações, likes, comentários e ratings, o clip mais visto e o histograma de ratings (1–5).
- **Notificações:** `WorkManager` verifica a cada 15 minutos (e ao abrir o feed) novos clips de quem o utilizador segue e mensagens não lidas.
- **Degradação no cliente:** falhas em chamadas secundárias são tratadas com `try/catch` sem bloquear o ecrã; `HostFallbackInterceptor` alterna entre `127.0.0.1` e `10.0.2.2`.

---

## 6. Limitações

- **Offline:** não existe cache persistente de conteúdos (Room/SQLite) nem fila de ações offline; apenas a sessão é guardada localmente.
- **Adaptação à conectividade e ao dispositivo:** a app não ajusta a qualidade dos vídeos nem o comportamento ao tipo de ligação ou às características do dispositivo.
- **Notificações:** são notificações locais geradas por polling (WorkManager a cada 15 minutos e ao abrir o feed), não notificações push enviadas pelo servidor.
- **Paginação do feed:** `GET /api/clips` devolve a lista filtrada/ordenada completa, sem paginação.
- **Funcionalidades só disponíveis na API:** a edição de perfil (`PATCH /api/users/:id`), a edição de clips (`PATCH /api/clips/:id`) e a renomeação de listas de favoritos (`PATCH /api/favorites/lists/:listId`) estão implementadas no backend, mas não têm ecrã na aplicação móvel.
- **Consistência entre serviços:** a sincronização de contadores entre o Interaction Service e o Clip Service usa transações locais, validação e compensação simples.

---

## 7. Discussão Crítica

Quanto ao resultado final do ClipSnap, estamos satisfeitos com a aplicação desenvolvida. O UI é intuitivo, o feed mostra clips recomendados para a pessoa, a visualização de vídeos é bastante prática (fullScreen funciona, só um vídeo dá som de cada vez), a partilha de clips é fácil, as estatísticas no perfil são úteis. Em termos de limitações com a versão final, diríamos que o problema principal é o load time dos clips ao pesquisar por categorias e ao aceder ao teu perfil. Haveria formas de otimizar estes processos, mas não tivemos tempo de aplicar essas melhorias. Outras melhorias possíveis seriam pôr partes da app a funcionar bem offline, e a criação de um servidor para correr o backend da aplicação(sem termos de estar a criar dockers e a ligar o telemóvel ao computador), mas isso já iria um pouco além do que o trabalho pedia.

---

## 8. Resumo Final

O ClipSnap cumpre os requisitos principais do trabalho prático: disponibiliza uma aplicação móvel Android para visualização, publicação e interação com clips de vídeo, suportada por uma infraestrutura de microsserviços REST independentes, cada um com a sua base de dados PostgreSQL e orquestrados por Docker Compose. A solução integra funcionalidades móveis importantes (câmara, GPS, acelerómetro, notificações) e mecanismos de robustez e degradação graciosa, seguindo uma arquitetura de aplicação móvel distribuída baseada em microsserviços e usando Model-View-ViewModel no frontend.


