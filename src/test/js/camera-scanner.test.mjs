import assert from 'node:assert/strict';
import test from 'node:test';
import { cameraScanner, normalizeTracking } from '../../main/resources/static/assets/camera-scanner.js';

const tracking = 'PT-' + 'ABC123'.repeat(5) + 'AA';

test('accepts a PostTrack number and rejects URLs and external codes', () => {
  assert.equal(normalizeTracking(' ' + tracking.toLowerCase() + ' '), tracking);
  assert.equal(normalizeTracking(`https://example.test/${tracking}`), null);
  assert.equal(normalizeTracking('marketplace-123'), null);
});

test('reports camera denial while leaving the manual input usable', async () => {
  const states = [];
  const video = { hidden: true };
  class Detector {
    static async getSupportedFormats() { return ['qr_code', 'code_128']; }
  }
  const camera = cameraScanner(video, state => states.push(state), () => assert.fail('unexpected detection'), {
    Detector,
    media: { async getUserMedia() { throw new DOMException('denied', 'NotAllowedError'); } },
  });
  await camera.start();
  assert.deepEqual(states, ['starting', 'denied']);
  assert.equal(video.hidden, true);
  assert.equal(normalizeTracking(tracking), tracking);
});

test('skips other codes and stops capture after one matching result', async () => {
  let frame;
  let stops = 0;
  const scans = [];
  const video = { readyState: 2, async play() {} };
  class Detector {
    static async getSupportedFormats() { return ['qr_code', 'code_128', 'ean_13']; }
    constructor({ formats }) { assert.deepEqual(formats, ['qr_code', 'code_128']); }
    async detect() {
      return [{ rawValue: 'https://example.test/' }, { rawValue: tracking }, { rawValue: tracking }];
    }
  }
  const camera = cameraScanner(video, () => {}, code => scans.push(code), {
    Detector,
    media: { async getUserMedia() { return { getTracks: () => [{ stop() { stops++; } }] }; } },
    schedule(callback) { frame = callback; return 1; },
    cancel() {},
  });
  await camera.start();
  await frame();
  await frame();
  assert.deepEqual(scans, [tracking]);
  assert.equal(stops, 1);
  assert.equal(video.srcObject, null);
});

test('does not request camera permission without a supported barcode format', async () => {
  const states = [];
  class Detector {
    static async getSupportedFormats() { return ['ean_13']; }
  }
  const camera = cameraScanner({}, state => states.push(state), () => {}, {
    Detector,
    media: { async getUserMedia() { assert.fail('unexpected camera request'); } },
  });
  await camera.start();
  assert.deepEqual(states, ['starting', 'unsupported']);
});
