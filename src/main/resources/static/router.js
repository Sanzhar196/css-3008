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

export function canVisit(section, role) {
  return sections.get(section)?.includes(role) ?? false;
}

export function parcelHash(id) {
  return `#/parcels/${id}`;
}

export function resolveRoute(hash, role) {
  const [section, id, ...extra] = hash.replace(/^#\/?/, '').split('/');
  if (canVisit(section, role) && !extra.length) {
    if (id === undefined) return { section, hash: `#/${section}` };
    if (section === 'parcels' && parcelIdPattern.test(id)) {
      const parcelId = id.toLowerCase();
      return { section, parcelId, hash: parcelHash(parcelId) };
    }
  }
  return { section: 'overview', hash: '#/overview' };
}
