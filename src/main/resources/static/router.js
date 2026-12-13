import { statusLabels } from './parcel-status.js';

const client = 'ROLE_CLIENT';
const operator = 'ROLE_OPERATOR';
const admin = 'ROLE_ADMIN';
const allRoles = [client, operator, admin];
const sections = new Map([
  ['overview', allRoles],
  ['parcels', allRoles],
  ['parcel-scan', [operator]],
  ['warehouse-address', [client]],
  ['delivery-calculator', [client]],
  ['tariffs', [admin]],
  ['facilities', [admin]],
  ['operators', [admin]],
  ['notifications', [client]],
  ['profile', allRoles],
]);
const parcelIdPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
export const parcelPageSize = 20;
const maxPage = Math.floor(2_147_483_647 / parcelPageSize) + 1;

export function canVisit(section, role) {
  return sections.get(section)?.includes(role) ?? false;
}

export function parcelHash(id, { page = 0, status = '' } = {}) {
  const params = new URLSearchParams();
  if (page > 0) params.set('page', String(page + 1));
  if (status) params.set('status', status);
  return `#/parcels${id ? '/' + id : ''}${params.size ? '?' + params : ''}`;
}

export function resolveRoute(hash, role) {
  const [path, query = ''] = hash.replace(/^#\/?/, '').split(/\?(.*)/s, 2);
  const [section, id, ...extra] = path.split('/');
  if (canVisit(section, role) && !extra.length) {
    if (section === 'parcels' && (id === undefined || parcelIdPattern.test(id))) {
      const params = new URLSearchParams(query);
      const rawPage = params.get('page') ?? '';
      const number = /^[1-9][0-9]*$/.test(rawPage) ? Number(rawPage) : 1;
      const page = number <= maxPage ? number - 1 : 0;
      const rawStatus = params.get('status');
      const status = Object.hasOwn(statusLabels, rawStatus) ? rawStatus : '';
      const parcelId = id?.toLowerCase();
      return { section, parcelId, page, status, hash: parcelHash(parcelId, { page, status }) };
    }
    if (id === undefined) return { section, hash: `#/${section}` };
  }
  return { section: 'overview', hash: '#/overview' };
}
