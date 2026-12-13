import assert from 'node:assert/strict';
import { setImmediate } from 'node:timers/promises';
import test from 'node:test';
import { createApiSession } from '../../main/resources/static/assets/api-session.js';
import { notificationRequests } from '../../main/resources/static/assets/notification-center.js';

const unauthorized = () => new Response('{}', { status: 401 });

test('a protected 401 clears the session and stops notification polling', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  let calls = 0;
  let expired = 0;
  const session = createApiSession(() => {
    expired++;
    polling.stop();
  }, async (_, options) => {
    calls++;
    assert.equal(options.headers.Authorization, 'Bearer session-token');
    return unauthorized();
  });
  const polling = notificationRequests(signal => session.request('/api/v1/notifications/unread-count', { signal }), 100);
  session.start('session-token');
  await polling.start();

  assert.equal(expired, 1);
  assert.equal(session.current(), undefined);
  t.mock.timers.tick(500);
  await setImmediate();
  assert.equal(calls, 1);
});

test('a login 401 leaves the session handler alone and sends no bearer token', async () => {
  const session = createApiSession(() => assert.fail('public 401 expired the session'), async (_, options) => {
    assert.equal(options.headers.Authorization, undefined);
    return unauthorized();
  });
  session.start('session-token');
  const original = session.current();
  const { response } = await session.request('/api/v1/auth/login', { authenticated: false });
  assert.equal(response.status, 401);
  assert.equal(session.current(), original);
});

test('a delayed 401 from the previous login cannot expire a new session', async () => {
  const pending = Promise.withResolvers();
  const session = createApiSession(() => assert.fail('stale 401 expired the new session'), () => pending.promise);
  session.start('same-token');
  const oldRequest = session.request('/api/me');
  session.clear();
  session.start('same-token');
  const active = session.current();

  pending.resolve(unauthorized());
  await oldRequest;
  assert.equal(session.current(), active);
});
