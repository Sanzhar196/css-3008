import { jsonRequest } from './api-session.js';
import { $, note, setBusy } from './ui.js';

const facilitiesPath = '/api/v1/facilities';

export function setupFacilityManagement(request) {
  const warehouseFields = $('warehouseFields');
  const warehouseKeys = ['countryCode', 'province', 'postalCode', 'recipient', 'contactPhone'];
  const facilityForm = $('facilityForm');
  let editingFacility;
  let availableFacilities = [];

  function editFacility(facility) {
    editingFacility = facility?.id;
    facilityForm.reset();
    $('facilityFormTitle').textContent = facility ? 'Нысанды өңдеу' : 'Нысан қосу';
    $('facilityActiveLabel').hidden = $('cancelFacilityEdit').hidden = !facility;
    for (const name of ['code', 'type']) {
      facilityForm.elements.namedItem(name).disabled = Boolean(facility);
    }
    if (!facility) {
      updateWarehouseFields();
      return;
    }
    for (const name of ['code', 'type', 'name', 'city', 'address']) {
      facilityForm.elements.namedItem(name).value = facility[name];
    }
    facilityForm.elements.active.checked = facility.active;
    const details = facility.warehouseAddress;
    for (const name of warehouseKeys) facilityForm.elements.namedItem(name).value = details?.[name] ?? '';
    facilityForm.elements.defaultChineseWarehouse.checked = Boolean(details?.defaultChineseWarehouse);
    updateWarehouseFields();
  }

  function updateWarehouseFields() {
    const isWarehouse = facilityForm.elements.type.value === 'WAREHOUSE';
    warehouseFields.disabled = warehouseFields.hidden = !isWarehouse;
    const publish = facilityForm.elements.defaultChineseWarehouse;
    publish.disabled = !facilityForm.elements.active.checked;
    if (publish.disabled) publish.checked = false;
    for (const name of warehouseKeys) facilityForm.elements.namedItem(name).required = isWarehouse && publish.checked;
  }

  async function loadFacilities() {
    const facilities = await request(facilitiesPath, {}, 'facilityFeedback');
    if (!facilities) return;
    availableFacilities = facilities;
    $('statWarehouses').textContent = facilities.filter(facility => facility.active && facility.type === 'WAREHOUSE').length;
    $('statPickupPoints').textContent = facilities.filter(facility => facility.active && facility.type === 'PICKUP_POINT').length;
    $('facilityList').replaceChildren(...facilities.map(facility => {
      const row = document.createElement('li');
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'secondary parcel-item';
      button.textContent = `${facility.code} · ${facility.name}`;
      const label = document.createElement('span');
      label.className = 'badge';
      label.dataset.status = facility.active ? 'active' : 'inactive';
      label.textContent = facility.warehouseAddress?.defaultChineseWarehouse ? 'Қытайдағы әдепкі қойма'
        : `${facility.type === 'WAREHOUSE' ? 'Қойма' : 'Алу пункті'} · ${facility.active ? 'Белсенді' : 'Белсенді емес'}`;
      button.append(label);
      button.addEventListener('click', () => editFacility(facility));
      row.append(button);
      return row;
    }));
    if (!facilities.length) {
      const empty = document.createElement('li');
      empty.textContent = 'Нысандар әлі қосылмаған.';
      $('facilityList').append(empty);
    }
  }

  facilityForm.addEventListener('submit', async event => {
    event.preventDefault();
    const body = Object.fromEntries(new FormData(facilityForm));
    if (!warehouseFields.disabled) {
      body.warehouseAddress = Object.fromEntries(warehouseKeys.map(name => [name, body[name]]));
      body.warehouseAddress.defaultChineseWarehouse = facilityForm.elements.defaultChineseWarehouse.checked;
      for (const name of warehouseKeys) delete body[name];
      delete body.defaultChineseWarehouse;
    }
    const path = editingFacility ? `${facilitiesPath}/${editingFacility}` : facilitiesPath;
    if (editingFacility) body.active = facilityForm.elements.active.checked;
    const done = setBusy(event.submitter, 'Сақталуда…');
    try {
      const result = await request(path, jsonRequest(editingFacility ? 'PUT' : 'POST', body), 'facilityFeedback');
      if (!result) return;
      note('facilityFeedback', 'Нысан сақталды.');
      editFacility();
      await loadFacilities();
    } finally {
      done();
    }
  });

  for (const name of ['type', 'defaultChineseWarehouse', 'active']) {
    facilityForm.elements.namedItem(name).addEventListener('change', updateWarehouseFields);
  }

  $('cancelFacilityEdit').addEventListener('click', () => editFacility());

  function reset() {
    availableFacilities = [];
    editFacility();
    $('facilityList').replaceChildren();
    note('facilityFeedback', '');
  }

  function start(role) {
    $('statWarehouses').textContent = $('statPickupPoints').textContent = '—';
    if (role === 'ROLE_ADMIN') void loadFacilities();
  }

  return {
    start,
    reset,
    get available() { return availableFacilities; },
    read: options => request(facilitiesPath, options),
    remember(facilities) { availableFacilities = facilities; },
  };
}
