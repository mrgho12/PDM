const fs = require('node:fs');
const path = require('node:path');

const USER_URL = (process.env.USER_SERVICE_URL || 'http://user-service:3001').replace(/\/+$/, '');
const CLIP_URL = (process.env.CLIP_SERVICE_URL || 'http://clip-service:3002').replace(/\/+$/, '');
const INTERACTION_URL = (process.env.INTERACTION_SERVICE_URL || 'http://interaction-service:3003').replace(/\/+$/, '');
const MESSAGE_URL = (process.env.MESSAGE_SERVICE_URL || 'http://message-service:3004').replace(/\/+$/, '');
const VIDEOS_DIR = path.join(__dirname, 'videos');

const ACCOUNTS = [
  {
    key: 'mestre',
    gamertag: 'MestreFPS',
    email: 'mestre.fps@clipsnap.pt',
    password: 'ClipSnap2026!',
    bio: 'Jogador competitivo de FPS. Highlights de sniper, clutches e treinos de mira.',
  },
  {
    key: 'pixel',
    gamertag: 'PixelRaider',
    email: 'pixel.raider@clipsnap.pt',
    password: 'ClipSnap2026!',
    bio: 'Speedruns, RPGs de mundo aberto e segredos escondidos.',
  },
  {
    key: 'turbo',
    gamertag: 'TurboDrift',
    email: 'turbo.drift@clipsnap.pt',
    password: 'ClipSnap2026!',
    bio: 'Simulação automóvel, voltas rápidas e setups de drift.',
  },
];

const CLIPS = [
  // MestreFPS (4 clips)
  {
    owner: 'mestre',
    title: 'Clutch 1v4 no último segundo',
    category: 'fps',
    description: 'Ronda decisiva sem tempo no relógio, quatro eliminações seguidas.',
    videoFile: 'clip_fps.mp4',
    durationSeconds: 5,
    latitude: 38.7223,
    longitude: -9.1393,
    views: 42,
    comments: [
      { author: 'pixel', content: 'Que reflexos absurdos no último tiro!' },
      { author: 'turbo', content: 'Esse posicionamento de mira foi perfeito.' },
    ],
    likes: ['pixel', 'turbo'],
    ratings: { pixel: 5, turbo: 5 },
  },
  {
    owner: 'mestre',
    title: 'Flick shot impossível na Mirage',
    category: 'fps',
    description: 'Sniper à queima-roupa mesmo no meio do smoke.',
    videoFile: 'clip_fps.mp4',
    durationSeconds: 5,
    views: 28,
    comments: [
      { author: 'turbo', content: 'Nem deu tempo de reagir!' },
      { author: 'pixel', content: 'Jogada da semana sem dúvida.' },
    ],
    likes: ['pixel'],
    ratings: { pixel: 5, turbo: 4 },
  },
  {
    owner: 'mestre',
    title: 'Rotina de aquecimento de mira (5 min)',
    category: 'tutorial',
    description: 'Exercícios rápidos antes de entrar em partidas competitivas.',
    videoFile: 'clip_tutorial.mp4',
    durationSeconds: 5,
    views: 19,
    comments: [
      { author: 'pixel', content: 'Já testei hoje e ajudou bastante na precisão.' },
      { author: 'turbo', content: 'Excelente guia, direto ao ponto.' },
    ],
    likes: ['turbo'],
    ratings: { pixel: 4, turbo: 5 },
  },
  {
    owner: 'mestre',
    title: 'Reação épica da equipa no torneio',
    category: 'gaming',
    description: 'Momento em que garantimos a passagem à final.',
    videoFile: 'clip_gaming.mp4',
    durationSeconds: 5,
    views: 35,
    comments: [
      { author: 'pixel', content: 'Ambiente brutal, parabéns pela vitória!' },
      { author: 'turbo', content: 'Dá gosto ver uma equipa tão coordenada.' },
    ],
    likes: ['pixel', 'turbo'],
    ratings: { pixel: 5, turbo: 4 },
  },

  // PixelRaider (3 clips)
  {
    owner: 'pixel',
    title: 'Boss final derrotado sem sofrer dano',
    category: 'rpg',
    description: 'Depois de 30 tentativas finalmente saiu a luta perfeita.',
    videoFile: 'clip_rpg.mp4',
    durationSeconds: 5,
    latitude: 41.1579,
    longitude: -8.6291,
    views: 51,
    comments: [
      { author: 'mestre', content: 'Desvio cirúrgico na segunda fase!' },
      { author: 'turbo', content: 'Paciência de ferro para conseguir no-hit.' },
    ],
    likes: ['mestre', 'turbo'],
    ratings: { mestre: 5, turbo: 5 },
  },
  {
    owner: 'pixel',
    title: 'Bug hilariante no meio da missão',
    category: 'funny',
    description: 'O cavalo decidiu voar a meio do diálogo principal.',
    videoFile: 'clip_gaming.mp4',
    durationSeconds: 5,
    views: 64,
    comments: [
      { author: 'mestre', content: 'Haha não estava nada à espera disto!' },
      { author: 'turbo', content: 'Clássico de jogos em mundo aberto.' },
    ],
    likes: ['mestre', 'turbo'],
    ratings: { mestre: 5, turbo: 4 },
  },
  {
    owner: 'pixel',
    title: 'Build secreta de mago nível 99',
    category: 'rpg',
    description: 'Combinação de feitiços para derreter bosses em segundos.',
    videoFile: 'clip_rpg.mp4',
    durationSeconds: 5,
    views: 23,
    comments: [
      { author: 'mestre', content: 'Vou experimentar esta build no fim de semana.' },
      { author: 'turbo', content: 'Dano absurdo com tão pouca mana.' },
    ],
    likes: ['mestre'],
    ratings: { mestre: 4, turbo: 4 },
  },

  // TurboDrift (3 clips)
  {
    owner: 'turbo',
    title: 'Drift perfeito na curva da montanha',
    category: 'racing',
    description: 'Entrada a 140 km/h a rasar o rail sem perder tração.',
    videoFile: 'clip_racing.mp4',
    durationSeconds: 5,
    latitude: 40.2033,
    longitude: -8.4103,
    views: 47,
    comments: [
      { author: 'mestre', content: 'Controlo incrível do ângulo do carro!' },
      { author: 'pixel', content: 'Passou a milímetros da barreira.' },
    ],
    likes: ['mestre', 'pixel'],
    ratings: { mestre: 5, pixel: 5 },
  },
  {
    owner: 'turbo',
    title: 'Ultrapassagem dupla na última volta',
    category: 'sports',
    description: 'Travagem tardia por fora para conquistar o primeiro lugar.',
    videoFile: 'clip_racing.mp4',
    durationSeconds: 5,
    views: 31,
    comments: [
      { author: 'pixel', content: 'Manobra limpa e super arriscada!' },
      { author: 'mestre', content: 'Que final de corrida!' },
    ],
    likes: ['pixel'],
    ratings: { mestre: 4, pixel: 5 },
  },
  {
    owner: 'turbo',
    title: 'Configuração ideal de volante e travões',
    category: 'tutorial',
    description: 'Sensibilidade, força do force-feedback e pressões recomendadas.',
    videoFile: 'clip_tutorial.mp4',
    durationSeconds: 5,
    views: 22,
    comments: [
      { author: 'mestre', content: 'Bem explicado, ajudou-me a baixar o tempo por volta.' },
      { author: 'pixel', content: 'Obrigado pelas dicas de travagem!' },
    ],
    likes: ['mestre', 'pixel'],
    ratings: { mestre: 4, pixel: 4 },
  },
];

const FOLLOWS = [
  ['mestre', 'pixel'],
  ['mestre', 'turbo'],
  ['pixel', 'mestre'],
  ['turbo', 'mestre'],
  ['turbo', 'pixel'],
];

async function waitForHealth(name, url) {
  for (let attempt = 1; attempt <= 45; attempt += 1) {
    try {
      const res = await fetch(`${url}/health`, { signal: AbortSignal.timeout(2000) });
      if (res.ok) return;
    } catch {
      // retry
    }
    await new Promise((r) => setTimeout(r, 1500));
  }
  throw new Error(`${name} não ficou disponível a tempo (${url}).`);
}

async function ensureUser(account) {
  let res = await fetch(`${USER_URL}/api/auth/login`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({ email: account.email, password: account.password }),
  });

  if (res.status === 401) {
    res = await fetch(`${USER_URL}/api/auth/register`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        gamertag: account.gamertag,
        email: account.email,
        password: account.password,
        bio: account.bio,
      }),
    });
  }

  if (!res.ok) {
    const text = await res.text();
    throw new Error(`Falha ao garantir utilizador ${account.gamertag}: ${res.status} ${text}`);
  }
  return res.json();
}

async function uploadClip(token, spec) {
  const filePath = path.join(VIDEOS_DIR, spec.videoFile);
  const buffer = fs.readFileSync(filePath);
  const form = new FormData();
  form.append('title', spec.title);
  form.append('category', spec.category);
  form.append('description', spec.description);
  if (spec.durationSeconds !== undefined) form.append('durationSeconds', String(spec.durationSeconds));
  if (spec.latitude !== undefined) form.append('latitude', String(spec.latitude));
  if (spec.longitude !== undefined) form.append('longitude', String(spec.longitude));
  form.append('video', new Blob([buffer], { type: 'video/mp4' }), spec.videoFile);

  const res = await fetch(`${CLIP_URL}/api/clips`, {
    method: 'POST',
    headers: { authorization: `Bearer ${token}` },
    body: form,
  });
  if (!res.ok) {
    const text = await res.text();
    throw new Error(`Falha ao criar clip "${spec.title}": ${res.status} ${text}`);
  }
  return res.json();
}

async function seed() {
  await Promise.all([
    waitForHealth('user-service', USER_URL),
    waitForHealth('clip-service', CLIP_URL),
    waitForHealth('interaction-service', INTERACTION_URL),
    waitForHealth('message-service', MESSAGE_URL),
  ]);

  const authByKey = {};
  for (const account of ACCOUNTS) {
    authByKey[account.key] = await ensureUser(account);
  }

  for (const [followerKey, followeeKey] of FOLLOWS) {
    const follower = authByKey[followerKey];
    const followee = authByKey[followeeKey];
    await fetch(`${USER_URL}/api/users/${followee.user.id}/follow`, {
      method: 'POST',
      headers: { authorization: `Bearer ${follower.token}` },
    });
  }

  for (const spec of CLIPS) {
    const owner = authByKey[spec.owner];
    const existingRes = await fetch(
      `${CLIP_URL}/api/clips?userId=${encodeURIComponent(owner.user.id)}`,
    );
    const existingClips = existingRes.ok ? await existingRes.json() : [];
    if (existingClips.some((c) => c.title === spec.title)) {
      continue;
    }

    const created = await uploadClip(owner.token, spec);
    const clipId = created.id;

    for (const comment of spec.comments) {
      const commenter = authByKey[comment.author];
      const commentRes = await fetch(`${CLIP_URL}/api/clips/${clipId}/comments`, {
        method: 'POST',
        headers: {
          authorization: `Bearer ${commenter.token}`,
          'content-type': 'application/json',
        },
        body: JSON.stringify({ content: comment.content }),
      });
      if (!commentRes.ok) {
        throw new Error(`Falha ao comentar clip ${clipId}: ${await commentRes.text()}`);
      }
    }

    for (const likerKey of spec.likes) {
      const liker = authByKey[likerKey];
      await fetch(`${INTERACTION_URL}/api/clips/${clipId}/like`, {
        method: 'POST',
        headers: { authorization: `Bearer ${liker.token}` },
      });
    }

    for (const [raterKey, stars] of Object.entries(spec.ratings)) {
      const rater = authByKey[raterKey];
      await fetch(`${INTERACTION_URL}/api/clips/${clipId}/rating`, {
        method: 'PUT',
        headers: {
          authorization: `Bearer ${rater.token}`,
          'content-type': 'application/json',
        },
        body: JSON.stringify({ stars }),
      });
    }

    for (let i = 0; i < (spec.views || 0); i += 1) {
      await fetch(`${CLIP_URL}/api/clips/${clipId}/view`, { method: 'POST' });
    }
  }

  console.log('Seed base concluído com sucesso (3 contas, 10 clips e comentários).');
}

seed().catch((error) => {
  console.error('Erro ao executar seed:', error);
  process.exit(1);
});
