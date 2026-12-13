const assert = require('node:assert/strict');
const { randomUUID } = require('node:crypto');
const { test } = require('node:test');
const { Pool } = require('pg');

const baseUrl = process.env.CLIP_SERVICE_URL || 'http://127.0.0.1:3002';
const userServiceUrl = process.env.USER_SERVICE_URL
  || (process.env.DB_HOST ? 'http://user-service:3001' : 'http://127.0.0.1:3001');
const internalApiKey = process.env.INTERNAL_API_KEY || 'dev-internal-key';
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
      gamertag: `test_${label}_${suffix.slice(0, 18)}`,
      email: `test-${label}-${suffix}@example.test`,
      password: 'integration-test-password',
    }),
  });
  assert.equal(response.status, 201);
  return response.json();
}

test('exige autenticação e limita criação, atualização e remoção ao autor', async () => {
  const suffix = randomUUID();
  const category = `test-${suffix}`;
  let owner;
  let otherUser;
  let clipId;
  let secondClipId;

  try {
    owner = await registerTestUser(suffix, 'owner');
    otherUser = await registerTestUser(suffix, 'other');

    const unauthenticatedCreate = await fetch(`${baseUrl}/api/clips`, {
      method: 'POST',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({
        title: 'Sem autenticação',
        category,
        videoUrl: 'https://example.test/video.mp4',
      }),
    });
    assert.equal(unauthenticatedCreate.status, 401);

    const invalidTokenCreate = await fetch(`${baseUrl}/api/clips`, {
      method: 'POST',
      headers: {
        authorization: 'Bearer invalid-token',
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        title: 'Token inválido',
        category,
        videoUrl: 'https://example.test/video.mp4',
      }),
    });
    assert.equal(invalidTokenCreate.status, 401);

    const mismatchedUserCreate = await fetch(`${baseUrl}/api/clips`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${owner.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        title: 'Utilizador falsificado',
        category,
        userId: otherUser.user.id,
        videoUrl: 'https://example.test/video.mp4',
      }),
    });
    assert.equal(mismatchedUserCreate.status, 403);

    const form = new FormData();
    form.set('title', 'Clip de integração');
    form.set('description', 'Teste automatizado');
    form.set('category', category);
    form.set('userId', owner.user.id);
    form.set('durationSeconds', '12.5');
    form.set('latitude', '38.7');
    form.set('longitude', '-9.1');
    form.set('sensorData', JSON.stringify({ accelerometer: { x: 0.1 } }));
    form.set(
      'video',
      new Blob([Buffer.from('0000ftypisom')], { type: 'video/mp4' }),
      'integration-test.mp4',
    );

    const createResponse = await fetch(`${baseUrl}/api/clips`, {
      method: 'POST',
      headers: { authorization: `Bearer ${owner.token}` },
      body: form,
    });
    assert.equal(createResponse.status, 201);
    const clip = await createResponse.json();
    clipId = clip.id;
    assert.equal(clip.title, 'Clip de integração');
    assert.equal(clip.category, category);
    assert.equal(clip.user_id, owner.user.id);
    assert.equal(clip.duration_seconds, '12.5');
    assert.match(clip.video_url, /^\/uploads\/[0-9a-f-]+\.mp4$/i);

    const emptyCommentsResponse = await fetch(`${baseUrl}/api/clips/${clipId}/comments`);
    assert.equal(emptyCommentsResponse.status, 200);
    assert.deepEqual((await emptyCommentsResponse.json()).comments, []);

    const missingClipCommentsResponse = await fetch(`${baseUrl}/api/clips/0/comments`);
    assert.equal(missingClipCommentsResponse.status, 404);

    for (const content of ['Primeiro comentário', 'Comentário mais recente']) {
      const createCommentResponse = await fetch(
        `${baseUrl}/api/clips/${clipId}/comments`,
        {
          method: 'POST',
          headers: {
            authorization: `Bearer ${owner.token}`,
            'content-type': 'application/json',
          },
          body: JSON.stringify({ content }),
        },
      );
      assert.equal(createCommentResponse.status, 201);
      assert.equal((await createCommentResponse.json()).content, content);
    }

    const commentsResponse = await fetch(`${baseUrl}/api/clips/${clipId}/comments`);
    assert.equal(commentsResponse.status, 200);
    const comments = (await commentsResponse.json()).comments;
    assert.deepEqual(comments.map((comment) => comment.content), [
      'Comentário mais recente',
      'Primeiro comentário',
    ]);
    assert.ok(comments.every((comment) => comment.user_id === owner.user.id));

    const firstView = await fetch(`${baseUrl}/api/clips/${clipId}/view`, { method: 'POST' });
    assert.equal(firstView.status, 200);
    assert.equal((await firstView.json()).views, 1);
    const secondView = await fetch(`${baseUrl}/api/clips/${clipId}/view`, { method: 'POST' });
    assert.equal((await secondView.json()).views, 2);

    const secondCreate = await fetch(`${baseUrl}/api/clips`, {
      method: 'POST',
      headers: {
        authorization: `Bearer ${owner.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({
        title: 'Segundo clip',
        category,
        videoUrl: 'https://example.test/second.mp4',
      }),
    });
    assert.equal(secondCreate.status, 201);
    const secondClip = await secondCreate.json();
    secondClipId = secondClip.id;
    assert.equal(secondClip.user_id, owner.user.id);

    const secondClipView = await fetch(`${baseUrl}/api/clips/${secondClipId}/view`, {
      method: 'POST',
    });
    assert.equal((await secondClipView.json()).views, 1);

    const filteredClipsResponse = await fetch(
      `${baseUrl}/api/clips?userId=${encodeURIComponent(owner.user.id)}`
        + `&category=${encodeURIComponent(category)}&sort=views&order=desc`,
    );
    assert.equal(filteredClipsResponse.status, 200);
    const filteredClips = await filteredClipsResponse.json();
    assert.deepEqual(filteredClips.slice(0, 2).map((item) => item.id), [clipId, secondClipId]);
    assert.ok(filteredClips.every((item) => item.user_id === owner.user.id));

    const unauthenticatedCounters = await fetch(
      `${baseUrl}/internal/clips/${clipId}/counters`,
      {
        method: 'PATCH',
        headers: { 'content-type': 'application/json' },
        body: JSON.stringify({ likes: 100 }),
      },
    );
    assert.equal(unauthenticatedCounters.status, 403);

    const countersForFirstClip = await fetch(
      `${baseUrl}/internal/clips/${clipId}/counters`,
      {
        method: 'PATCH',
        headers: {
          'content-type': 'application/json',
          'x-internal-key': internalApiKey,
        },
        body: JSON.stringify({ likes: 3, comments: 2, ratingCount: 2, ratingSum: 9 }),
      },
    );
    assert.equal(countersForFirstClip.status, 200);
    assert.equal(Number((await countersForFirstClip.json()).rating_avg), 4.5);

    const countersForSecondClip = await fetch(
      `${baseUrl}/internal/clips/${secondClipId}/counters`,
      {
        method: 'PATCH',
        headers: {
          'content-type': 'application/json',
          'x-internal-key': internalApiKey,
        },
        body: JSON.stringify({ likes: 8, comments: 1, ratingCount: 1, ratingSum: 1 }),
      },
    );
    assert.equal(countersForSecondClip.status, 200);

    const ratingSortedResponse = await fetch(
      `${baseUrl}/api/clips?userId=${encodeURIComponent(owner.user.id)}&sort=rating`,
    );
    assert.equal(ratingSortedResponse.status, 200);
    const ratingSorted = await ratingSortedResponse.json();
    assert.equal(ratingSorted[0].id, clipId);

    const interactionsSortedResponse = await fetch(
      `${baseUrl}/api/clips?userId=${encodeURIComponent(owner.user.id)}&sort=interactions`,
    );
    assert.equal(interactionsSortedResponse.status, 200);
    const interactionsSorted = await interactionsSortedResponse.json();
    assert.equal(interactionsSorted[0].id, secondClipId);

    const invalidSortResponse = await fetch(`${baseUrl}/api/clips?sort=unknown`);
    assert.equal(invalidSortResponse.status, 400);

    const unauthenticatedUpdate = await fetch(`${baseUrl}/api/clips/${clipId}`, {
      method: 'PATCH',
      headers: { 'content-type': 'application/json' },
      body: JSON.stringify({ title: 'Sem autenticação' }),
    });
    assert.equal(unauthenticatedUpdate.status, 401);

    const otherUserUpdate = await fetch(`${baseUrl}/api/clips/${clipId}`, {
      method: 'PATCH',
      headers: {
        authorization: `Bearer ${otherUser.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({ title: 'Alteração não autorizada' }),
    });
    assert.equal(otherUserUpdate.status, 403);

    const updateResponse = await fetch(`${baseUrl}/api/clips/${clipId}`, {
      method: 'PATCH',
      headers: {
        authorization: `Bearer ${owner.token}`,
        'content-type': 'application/json',
      },
      body: JSON.stringify({ title: 'Clip atualizado' }),
    });
    assert.equal(updateResponse.status, 200);
    assert.equal((await updateResponse.json()).title, 'Clip atualizado');

    const detailResponse = await fetch(`${baseUrl}/api/clips/${clipId}`);
    assert.equal(detailResponse.status, 200);
    assert.equal((await detailResponse.json()).id, clipId);

    const uploadedVideoResponse = await fetch(`${baseUrl}${clip.video_url}`);
    assert.equal(uploadedVideoResponse.status, 200);

    const listResponse = await fetch(
      `${baseUrl}/api/clips?category=${encodeURIComponent(category)}`,
    );
    assert.equal(listResponse.status, 200);
    const clips = await listResponse.json();
    assert.ok(clips.some((item) => item.id === clipId));

    const otherUserDelete = await fetch(`${baseUrl}/api/clips/${clipId}`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${otherUser.token}` },
    });
    assert.equal(otherUserDelete.status, 403);

    const deleteResponse = await fetch(`${baseUrl}/api/clips/${clipId}`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(deleteResponse.status, 204);
    clipId = undefined;

    const deleteSecondResponse = await fetch(`${baseUrl}/api/clips/${secondClipId}`, {
      method: 'DELETE',
      headers: { authorization: `Bearer ${owner.token}` },
    });
    assert.equal(deleteSecondResponse.status, 204);
    secondClipId = undefined;
  } finally {
    if (owner) {
      for (const id of [clipId, secondClipId]) {
        if (id !== undefined) {
          await fetch(`${baseUrl}/api/clips/${id}`, {
            method: 'DELETE',
            headers: { authorization: `Bearer ${owner.token}` },
          });
        }
      }
    }
    try {
      if (owner) {
        await userDb.query('DELETE FROM users WHERE id = $1', [owner.user.id]);
      }
      if (otherUser) {
        await userDb.query('DELETE FROM users WHERE id = $1', [otherUser.user.id]);
      }
    } finally {
      await userDb.end();
    }
  }
});
