import assert from 'node:assert/strict';
import { chromium } from 'playwright';

const base = process.env.POSTTRACK_SMOKE_URL;
const parcelId = process.env.POSTTRACK_BROWSER_PARCEL_ID;
const warehouseId = process.env.POSTTRACK_BROWSER_WAREHOUSE_ID;
assert.ok(base && parcelId && warehouseId, 'Run this test through the isolated runtime smoke script.');
assert.ok(['localhost', '127.0.0.1'].includes(new URL(base).hostname), 'Expected a local smoke server.');

const browser = await chromium.launch();
const errors = [];

async function signIn(role, hash, viewport) {
  const page = await browser.newPage({ viewport });
  page.setDefaultTimeout(15_000);
  page.on('pageerror', error => errors.push(error.message));
  await page.goto(base + '/' + hash);
  await page.locator('#email').fill(process.env[`POSTTRACK_BROWSER_${role}_EMAIL`]);
  await page.locator('#password').fill(process.env[`POSTTRACK_BROWSER_${role}_PASSWORD`]);
  await page.locator('#login button[type=submit]').click();
  await page.locator('#session').waitFor({ state: 'visible' });
  return page;
}

const hashIs = (page, hash) => page.waitForFunction(expected => location.hash === expected, hash);
const pageIs = (page, number) =>
  page.locator('#parcelPage').filter({ hasText: new RegExp(`^${number}-бет$`) }).waitFor();

try {
  const client = await signIn('CLIENT', '#/parcels', { width: 390, height: 844 });
  await pageIs(client, 1);
  const filtered = '#/parcels?status=REGISTERED';
  const second = '#/parcels?page=2&status=REGISTERED';
  await client.locator('#statusFilter').selectOption('REGISTERED');
  await hashIs(client, filtered);
  await client.locator('#parcelNext').click();
  await hashIs(client, second);
  await pageIs(client, 2);

  const row = client.locator('#parcelList a');
  const link = await row.getAttribute('href');
  assert.match(link, /^#\/parcels\/[a-f0-9-]+\?page=2&status=REGISTERED$/);
  await row.click();
  await hashIs(client, link);
  await client.locator('#parcelDetail').waitFor({ state: 'visible' });
  await client.locator('#trackingHistory li time').waitFor();
  assert.equal(await client.locator('#parcelBackToList').getAttribute('href'), second);

  await client.goBack();
  await hashIs(client, second);
  await client.locator('#parcelDetail').waitFor({ state: 'hidden' });
  await client.goForward();
  await hashIs(client, link);
  await client.locator('#trackingHistory li time').waitFor();

  const returning = await signIn('CLIENT', link);
  await returning.locator('#trackingHistory li time').waitFor();
  await returning.locator('#parcelBackToList').click();
  await hashIs(returning, second);
  await pageIs(returning, 2);
  assert.equal(await returning.locator('#statusFilter').inputValue(), 'REGISTERED');
  assert.equal(await returning.locator('#parcelList a').getAttribute('href'), link);
  await returning.evaluate(() => { location.hash = '#/facilities'; });
  await hashIs(returning, '#/overview');
  console.log('CLIENT: mobile list, status filter, page 2, history, Back/Forward, direct link after login and denied facilities route.');

  const other = await signIn('OTHER', link);
  await other.locator('#parcelRouteFeedback').filter({ hasText: 'Жөнелтілім табылмады.' }).waitFor();
  assert.equal(await other.locator('#parcelDetail').isVisible(), false);
  console.log('CLIENT: another account cannot open the same parcel link.');

  const operator = await signIn('OPERATOR', '#/parcels/' + parcelId, { width: 1280, height: 800 });
  await operator.locator('#parcelEdit').waitFor({ state: 'visible' });
  await operator.locator('#trackingHistory li time').waitFor();
  await operator.locator('#parcelTransition select[name="status"]').selectOption('AT_WAREHOUSE');
  const facility = operator.locator('#parcelTransition select[name="facilityId"]');
  await facility.selectOption(warehouseId);
  await operator.locator('#parcelTransition button[type="submit"]').click();
  await operator.locator('#transitionFeedback').filter({ hasText: 'Мәртебе жаңартылды.' }).waitFor();
  await operator.waitForFunction(() => document.querySelectorAll('#trackingHistory li').length === 2);
  console.log('OPERATOR: parcel route, warehouse selection and tracking history update.');

  const admin = await signIn('ADMIN', '#/overview');
  await admin.locator('#facilitiesLink').click();
  await hashIs(admin, '#/facilities');
  await admin.locator('#facilityList button').filter({ hasText: 'SMOKE-WH' }).click();
  assert.equal(await admin.locator('#facilityForm input[name="code"]').inputValue(), 'SMOKE-WH');
  const name = admin.locator('#facilityForm input[name="name"]');
  await name.fill('Smoke warehouse');
  await admin.locator('#facilityForm button[type="submit"]').click();
  await admin.locator('#facilityList button').filter({ hasText: 'Smoke warehouse' }).waitFor();
  console.log('ADMIN: facilities link, warehouse edit and refreshed list.');

  assert.deepEqual(errors, [], 'Uncaught browser errors');
  console.log('Browser navigation passed without uncaught JavaScript errors.');
} finally {
  await browser.close();
}
