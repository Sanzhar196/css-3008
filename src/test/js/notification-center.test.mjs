import assert from 'node:assert/strict';
import { setImmediate } from 'node:timers/promises';
import test from 'node:test';
import { notificationRequests } from '../../main/resources/static/assets/notification-center.js';

test('periodic refresh waits for the active request to finish', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  let count = 0;
  const first = Promise.withResolvers();
  const requests = notificationRequests(() => ++count === 1 ? first.promise : undefined, 100);
  try {
    const started = requests.start();
    await setImmediate();
    t.mock.timers.tick(500);
    assert.equal(count, 1);
    first.resolve();
    await started;
    t.mock.timers.tick(99);
    await setImmediate();
    assert.equal(count, 1);
    t.mock.timers.tick(1);
    await setImmediate();
    assert.equal(count, 2);
  } finally {
    requests.stop();
  }
});

test('user changes and refreshes share a serial request queue', async () => {
  const phases = [];
  const first = Promise.withResolvers();
  const requests = notificationRequests(async () => {
    phases.push('refresh');
    if (phases.length === 1) await first.promise;
  });
  try {
    const started = requests.start();
    const changed = requests.change(() => phases.push('mark read'));
    const refreshed = requests.refresh();
    await setImmediate();
    assert.deepEqual(phases, ['refresh']);
    first.resolve();
    await Promise.all([started, changed, refreshed]);
    assert.deepEqual(phases, ['refresh', 'mark read', 'refresh']);
  } finally {
    requests.stop();
  }
});

test('logout aborts in-flight notification work and clears pending polling for that session', async t => {
  t.mock.timers.enable({ apis: ['setTimeout'] });
  let count = 0;
  let signal;
  const first = Promise.withResolvers();
  const requests = notificationRequests(async request => {
    signal = request;
    if (++count === 1) await first.promise;
  }, 100);
  try {
    const started = requests.start();
    const queued = requests.change(() => assert.fail('action from previous account'));
    await setImmediate();
    const previous = signal;
    requests.stop();
    assert.ok(previous.aborted);
    first.resolve();
    await Promise.all([started, queued]);
    t.mock.timers.tick(200);
    await setImmediate();
    assert.equal(count, 1);
    await requests.start();
    assert.equal(count, 2);
    assert.equal(signal.aborted, false);
  } finally {
    requests.stop();
  }
});
