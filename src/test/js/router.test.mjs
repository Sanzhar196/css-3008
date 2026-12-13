import assert from 'node:assert/strict';
import test from 'node:test';
import { canVisit, parcelHash, resolveRoute } from '../../main/resources/static/assets/router.js';

const client = 'ROLE_CLIENT';
const operator = 'ROLE_OPERATOR';
const admin = 'ROLE_ADMIN';
const id = '1eed16a3-8899-4491-8f32-e065e5218c47';

test('existing section links resolve to one canonical address', () => {
  for (const section of ['overview', 'profile']) {
    assert.deepEqual(resolveRoute(`#${section}`, client), { section, hash: `#/${section}` });
  }
  assert.deepEqual(resolveRoute('#parcels', client),
    { section: 'parcels', parcelId: undefined, page: 0, status: '', hash: '#/parcels' });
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
      { section: 'parcels', parcelId: id, page: 0, status: '', hash: parcelHash(id) });
  }
});

test('malformed parcel links cannot become parcel API paths', () => {
  for (const hash of ['#/parcels/xyz', `#/parcels/${id}/history`,
    '#/parcels/%2e%2e', '#/profile/extra']) {
    assert.deepEqual(resolveRoute(hash, client), { section: 'overview', hash: '#/overview' });
  }
});

test('list and parcel URLs round trip a one-based page number and a status', () => {
  for (const parcelId of [undefined, id]) {
    const hash = parcelHash(parcelId, { page: 1, status: 'DELIVERED' });
    assert.match(hash, /\?page=2&status=DELIVERED$/);
    assert.deepEqual(resolveRoute(hash, client),
      { section: 'parcels', parcelId, page: 1, status: 'DELIVERED', hash });
  }
});

test('invalid URL parameters reset to defaults and tracking searches are not retained', () => {
  for (const page of ['0', '-1', '1.5', '1e1', '99999999999999']) {
    const route = resolveRoute(`#/parcels?page=${page}&status=UNKNOWN&trackingNumber=PRIVATE`, client);
    assert.equal(route.page, 0);
    assert.equal(route.status, '');
    assert.equal(route.hash, '#/parcels');
  }
  assert.equal(resolveRoute(`#/parcels/${id}?status=REGISTERED&foo=1`, client).hash,
    parcelHash(id, { status: 'REGISTERED' }));
});
