import assert from 'node:assert/strict';
import test from 'node:test';
import { canVisit, parcelHash, resolveRoute } from '../../main/resources/static/router.js';

const client = 'ROLE_CLIENT';
const operator = 'ROLE_OPERATOR';
const admin = 'ROLE_ADMIN';
const id = '1eed16a3-8899-4491-8f32-e065e5218c47';

test('existing section links resolve to one canonical address', () => {
  for (const section of ['overview', 'parcels', 'profile']) {
    assert.deepEqual(resolveRoute(`#${section}`, client), { section, hash: `#/${section}` });
  }
});

test('restricted and unknown sections go to the overview', () => {
  assert.equal(canVisit('operators', admin), true);
  assert.equal(canVisit('parcel-scan', operator), true);
  assert.equal(canVisit('notifications', client), true);
  for (const [hash, role] of [['#/operators', client], ['#/parcel-scan', admin],
    ['#/notifications', operator], ['#/unknown', client], ['#/__proto__', admin]]) {
    assert.deepEqual(resolveRoute(hash, role), { section: 'overview', hash: '#/overview' });
  }
});

test('parcel links preserve a valid ID for each role', () => {
  for (const role of [client, operator, admin]) {
    assert.deepEqual(resolveRoute(parcelHash(id.toUpperCase()), role),
      { section: 'parcels', parcelId: id, hash: parcelHash(id) });
  }
});

test('malformed parcel links cannot become parcel API paths', () => {
  for (const hash of ['#/parcels/xyz', `#/parcels/${id}/history`, `#/parcels/${id}?foo=1`,
    '#/parcels/%2e%2e', '#/profile/extra']) {
    assert.deepEqual(resolveRoute(hash, client), { section: 'overview', hash: '#/overview' });
  }
});
