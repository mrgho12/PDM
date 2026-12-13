const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { test } = require('node:test');
const { Pool } = require('pg');

const baseUrl = process.env.INTERACTION_SERVICE_URL || 'http://127.0.0.1:3003';
const userServiceUrl = process.env.USER_SERVICE_URL
  || (process.env.DB_HOST ? 'http://user-service:3001' : 'http://127.0.0.1:3001');
const clipServiceUrl = process.env.CLIP_SERVICE_URL
  || (process.env.DB_HOST ? 'http://clip-service:3002' : 'http://127.0.0.1:3002');
const internalApiKey = process.env.INTERNAL_API_KEY || 'dev-internal-key';
const interactionDb = new Pool({
  host: process.env.TEST_DB_HOST || process.env.DB_HOST || '127.0.0.1',
  port: Number(process.env.TEST_DB_PORT || process.env.DB_PORT) || 5432,
  database: process.env.TEST_DB_NAME || process.env.DB_NAME || 'interaction_db',
  user: process.env.TEST_DB_USER || process.env.DB_USER || 'admin',
  password: process.env.TEST_DB_PASSWORD || process.env.DB_PASSWORD || 'secret',
});
const userDb = new Pool({
  host: process.env.TEST_USER_DB_HOST || (process.env.DB_HOST ? 'user-db' : '127.0.0.1'),
  port: Number(process.env.TEST_USER_DB_PORT) || 5432,
  database: process.env.TEST_USER_DB_NAME || 'user_db',
  user: process.env.TEST_USER_DB_USER || process.env.DB_USER || 'admin',
  password: process.env.TEST_USER_DB_PASSWORD || process.env.DB_PASSWORD || 'secret',
});

async function registerTestUser(suffix, label) {
  const response = await fetch(`${userServiceUrl}/api/auth/register`, {
    method: 'POST',
    headers: { 'content-type': 'application/json' },
    body: JSON.stringify({
      gamertag: `like_${label}_${suffix.slice(0, 15)}`,
      email: `like-${label}-${suffix}@example.test`,
      password: 'integration-test-password',
    }),
  });
  assert.equal(response.status, 201);
  return response.json();
}

test('stores an authenticated like and keeps it idempotent', async () => {
  const suffix = randomUUID();
  let owner;
  let otherUser;
  let clipId;

  try {
    owner = await registerTestUser(suffix, 'owner');
    otherUser = await registerTestUser(suffix, 'other');

    const clipResponse = await fetch(`${clipServiceUrl}/api/clips`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${owner.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        title: 'Like integration test',
        category: `likes-${suffix}`,
        videoUrl: 'https://example.test/like-integration.mp4',
      }),
    });
    assert.equal(clipResponse.status, 201);
    clipId = (await clipResponse.json()).id;

    const unauthenticatedLike = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      method: 'POST',
    });
    assert.equal(unauthenticatedLike.status, 401);

    const firstLike = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      method: 'POST',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(firstLike.status, 201);
    assert.deepEqual(await firstLike.json(), { clipId, liked: true });

    const repeatedLike = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      method: 'POST',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(repeatedLike.status, 200);

    const ownerLikeState = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.deepEqual(await ownerLikeState.json(), { clipId, liked: true });

    const otherUserLikeState = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      headers: { authorization: `Bearer ${otherUser.token}` },
    });
    assert.deepEqual(await otherUserLikeState.json(), { clipId, liked: false });

    const publicCount = await fetch(`${baseUrl}/api/clips/${clipId}/likes`);
    assert.deepEqual(await publicCount.json(), { clipId, count: 1 });

    const clipDetails = await fetch(`${clipServiceUrl}/api/clips/${clipId}`);
    assert.equal((await clipDetails.json()).likes_count, 1);

    const removeLike = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(removeLike.status, 204);

    const repeatedRemove = await fetch(`${baseUrl}/api/clips/${clipId}/like`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(repeatedRemove.status, 204);

    const finalCount = await fetch(`${baseUrl}/api/clips/${clipId}/likes`);
    assert.deepEqual(await finalCount.json(), { clipId, count: 0 });
  } finally {
    try {
      if (clipId !== undefined) {
        await interactionDb.query('DELETE FROM likes WHERE clip_id = $1', [clipId]);
        if (owner) {
          await fetch(`${clipServiceUrl}/api/clips/${clipId}`, {
            method: 'DELETE',
            headers: { authorization: `Bearer ${owner.token}` },
          });
        }
      }
      if (owner) {
        await userDb.query('DELETE FROM users WHERE id = $1', [owner.user.id]);
      }
      if (otherUser) {
        await userDb.query('DELETE FROM users WHERE id = $1', [otherUser.user.id]);
      }
    } finally {
      await interactionDb.end();
      await userDb.end();
    }
  }
});
