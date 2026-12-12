const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { test } = require('node:test');
const { Pool } = require('pg');

const baseUrl = process.env.USER_SERVICE_URL || 'http://127.0.0.1:3001';
const clipServiceUrl = process.env.CLIP_SERVICE_URL
  || (process.env.DB_HOST ? 'http://clip-service:3002' : 'http://127.0.0.1:3002');
const testDb = new Pool({
  host: process.env.TEST_DB_HOST || process.env.DB_HOST || '127.0.0.1',
  port: Number(process.env.TEST_DB_PORT || process.env.DB_PORT) || 5432,
  database: process.env.TEST_DB_NAME || process.env.DB_NAME || 'user_db',
  user: process.env.TEST_DB_USER || process.env.DB_USER || 'admin',
  password: process.env.TEST_DB_PASSWORD || process.env.DB_PASSWORD || 'secret',
});

async function postJson(path, body) {
  return fetch(`${baseUrl}${path}`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify(body),
  });
}

test('regista, autentica, consulta e atualiza um perfil', async () => {
  const suffix = randomUUID().replaceAll('-', '');
  const email = `test-${suffix}@example.test`;
  const gamertag = `test_${suffix.slice(0, 20)}`;
  let userId;
  let token;
  let clipId;

  try {
    const registration = await postJson('/api/auth/register', {
      gamertag,
      email,
      password: 'integration-test-password',
      bio: 'Bio inicial',
    });
    assert.equal(registration.status, 201);
    const registered = await registration.json();
    userId = registered.user.id;
    assert.equal(typeof registered.token, 'string');
    assert.deepEqual(Object.keys(registered.user).sort(), [
      'bio',
      'createdAt',
      'gamertag',
      'id',
    ]);

    const login = await postJson('/api/auth/login', {
      email,
      password: 'integration-test-password',
    });
    assert.equal(login.status, 200);
    const loggedIn = await login.json();
    assert.equal(loggedIn.user.id, userId);
    assert.equal(typeof loggedIn.token, 'string');
    token = loggedIn.token;

    const emptyProfileResponse = await fetch(`${baseUrl}/api/users/${userId}`);
    assert.equal(emptyProfileResponse.status, 200);
    assert.deepEqual((await emptyProfileResponse.json()).clips, []);

    const createClipResponse = await fetch(`${clipServiceUrl}/api/clips`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        title: 'Clip do perfil de integração',
        category: 'profile-integration-test',
        videoUrl: `https://example.test/${suffix}.mp4`,
      }),
    });
    assert.equal(createClipResponse.status, 201);
    const createdClip = await createClipResponse.json();
    clipId = createdClip.id;

    const publicProfileResponse = await fetch(`${baseUrl}/api/users/${userId}`);
    assert.equal(publicProfileResponse.status, 200);
    const publicProfile = await publicProfileResponse.json();
    assert.deepEqual({
      id: publicProfile.id,
      gamertag: publicProfile.gamertag,
      bio: publicProfile.bio,
      createdAt: publicProfile.createdAt,
    }, registered.user);
    assert.deepEqual(publicProfile.clips.map((clip) => clip.id), [clipId]);
    assert.equal(publicProfile.clips[0].user_id, userId);

    const searchResponse = await fetch(
      `${baseUrl}/api/users?q=${encodeURIComponent(gamertag.slice(0, 12))}&page=1&limit=5`,
    );
    assert.equal(searchResponse.status, 200);
    const searchResults = await searchResponse.json();
    assert.ok(searchResults.data.some((user) => user.id === userId));
    assert.deepEqual(Object.keys(searchResults.data[0]).sort(), [
      'bio',
      'createdAt',
      'gamertag',
      'id',
    ]);

    const invalidSearchResponse = await fetch(`${baseUrl}/api/users?page=0`);
    assert.equal(invalidSearchResponse.status, 400);

    const update = await fetch(`${baseUrl}/api/users/${userId}`, {
      method: 'PATCH',
      headers: {
        authorization: `Bearer ${loggedIn.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({ bio: 'Bio atualizada' }),
    });
    assert.equal(update.status, 200);
    assert.equal((await update.json()).bio, 'Bio atualizada');

    const unauthorizedUpdate = await fetch(`${baseUrl}/api/users/${userId}`, {
      method: 'PATCH',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ bio: 'Alteração sem token' }),
    });
    assert.equal(unauthorizedUpdate.status, 401);

    const duplicateRegistration = await postJson('/api/auth/register', {
      gamertag: `other_${suffix.slice(0, 20)}`,
      email,
      password: 'integration-test-password',
    });
    assert.equal(duplicateRegistration.status, 409);

    const invalidLogin = await postJson('/api/auth/login', {
      email,
      password: 'wrong-password',
    });
    assert.equal(invalidLogin.status, 401);
  } finally {
    try {
      if (clipId && token) {
        const deleteClipResponse = await fetch(`${clipServiceUrl}/api/clips/${clipId}`, {
          method: 'DELETE',
          headers: { authorization: `Bearer ${token}` },
        });
        assert.equal(deleteClipResponse.status, 204);
      }
    } finally {
      try {
        if (userId) {
          await testDb.query('DELETE FROM users WHERE id = $1', [userId]);
        }
      } finally {
        await testDb.end();
      }
    }
  }
});
