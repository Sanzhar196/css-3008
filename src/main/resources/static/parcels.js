const parcelsPath = '/api/v1/parcels';
const facilitiesPath = '/api/v1/facilities';
const $ = id => document.getElementById(id);

const statusLabels = {
  REGISTERED: 'Тіркелді',
  AT_WAREHOUSE: 'Қоймада',
  IN_TRANSIT: 'Жолда',
  CUSTOMS: 'Кеденде',
  AT_DESTINATION: 'Межелі жерге жетті',
  READY_FOR_PICKUP: 'Алып кетуге дайын',
  DELIVERED: 'Тапсырылды',
  CANCELLED: 'Күші жойылды',
};
const deliverySteps = ['REGISTERED', 'AT_WAREHOUSE', 'IN_TRANSIT', 'AT_DESTINATION', 'READY_FOR_PICKUP', 'DELIVERED'];
const trackingDate = new Intl.DateTimeFormat('kk-KZ', { dateStyle: 'medium', timeStyle: 'short' });

function note(id, message) {
  const element = $(id);
  element.textContent = message;
  element.hidden = !message;
}

export function setupParcelWorkspace(api) {
  const registration = $('parcelRegister');
  const editor = $('parcelEdit');
  const transition = $('parcelTransition');
  const transitionButton = transition.querySelector('button');
  const facilityForm = $('facilityForm');
  let role;
  let session;
  let detailId;
  let editingFacility;
  let availableFacilities = [];
  let listRevision = 0;
  let detailRevision = 0;
  let selectedParcel;
  let pendingTransition;

  async function request(url, options = {}, feedback = 'parcelFeedback') {
    const current = session;
    if (!current) return null;
    try {
      const { response, body } = await api(url, { ...options, signal: current.signal });
      if (current.signal.aborted) return null;
      if (!response.ok) {
        note(feedback, feedback === 'transitionFeedback'
          ? [`HTTP ${response.status}`, body?.message, body?.correlationId].filter(Boolean).join(' · ')
          : body?.message ?? `Request failed (${response.status}).`);
        return null;
      }
      return body;
    } catch {
      if (!current.signal.aborted) note(feedback, 'Could not connect to PostTrack.');
      return null;
    }
  }

  function payload(method, data) {
    return {
      method,
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify(data),
    };
  }

  async function loadParcels(tracking = '') {
    const revision = ++listRevision;
    const query = tracking ? '?' + new URLSearchParams({ trackingNumber: tracking }) : '';
    const parcels = await request(parcelsPath + query);
    if (!parcels || revision !== listRevision) return;

    if (!tracking && role === 'ROLE_CLIENT') {
      const delivered = parcels.filter(parcel => parcel.status === 'DELIVERED').length;
      const cancelled = parcels.filter(parcel => parcel.status === 'CANCELLED').length;
      $('statTotal').textContent = parcels.length;
      $('statActive').textContent = parcels.length - delivered - cancelled;
      $('statDelivered').textContent = delivered;
    }

    note('parcelEmpty', parcels.length ? '' : tracking ? 'No parcels match that tracking number.'
      : role === 'ROLE_CLIENT' ? 'No parcels yet. Add a marketplace tracking number to get started.'
      : 'No parcels have been registered.');
    $('parcelList').replaceChildren(...parcels.map(parcel => {
      const item = document.createElement('li');
      const button = document.createElement('button');
      const status = document.createElement('span');
      button.type = 'button';
      button.className = 'parcel-item secondary';
      button.textContent = parcel.productName || parcel.externalTrackingNumber;
      button.setAttribute('aria-label', `View parcel ${parcel.externalTrackingNumber}`);
      status.textContent = statusLabels[parcel.status];
      button.append(status);
      button.addEventListener('click', () => {
        note('transitionFeedback', '');
        void loadDetail(parcel.id);
      });
      item.append(button);
      return item;
    }));
  }

  function facilityName(id) {
    if (!id) return null;
    const facility = availableFacilities.find(item => item.id === id);
    return facility ? `${facility.code} · ${facility.name}` : id;
  }

  function facilityOptions(select, selected, type) {
    select.replaceChildren(new Option('Unassigned', ''));
    for (const facility of availableFacilities) {
      if (facility.active && (!type || facility.type === type)) {
        select.add(new Option(`${facility.code} · ${facility.name}`, facility.id));
      }
    }
    if (selected && !Array.from(select.options).some(option => option.value === selected)) {
      select.add(new Option('Inactive facility — choose a replacement', selected));
    }
    select.value = selected ?? '';
  }

  function renderTracking(parcel, history) {
    $('trackingSummary').textContent = statusLabels[parcel.status];
    const current = parcel.status === 'CUSTOMS' ? 'IN_TRANSIT' : parcel.status;
    const visited = new Set(history?.map(event => event.toStatus));
    if (visited.has('CUSTOMS')) visited.add('IN_TRANSIT');
    $('trackingProgress').replaceChildren(...deliverySteps.map(step => {
      const item = document.createElement('li');
      item.textContent = statusLabels[step];
      if (visited.has(step)) item.classList.add('visited');
      if (step === current) item.setAttribute('aria-current', 'step');
      return item;
    }));
    note('trackingEmpty', history ? (history.length ? '' : 'Тарих әлі жоқ.') : 'Тарихты жүктеу мүмкін болмады.');
    $('trackingHistory').replaceChildren(...(history ?? []).map(event => {
      const item = document.createElement('li');
      const title = document.createElement('strong');
      title.textContent = statusLabels[event.toStatus];
      const time = document.createElement('time');
      time.dateTime = event.occurredAt;
      time.textContent = trackingDate.format(new Date(event.occurredAt));
      const location = document.createElement('span');
      location.textContent = event.facilityLocation ?? 'Нысан көрсетілмеген';
      item.append(title, time, location);
      return item;
    }));
  }

  function transitionFacilities() {
    const { status, facilityId } = transition.elements;
    const warehouse = status.value === 'AT_WAREHOUSE';
    const arrival = status.value === 'AT_DESTINATION';
    $('transitionFacilityLabel').hidden = !warehouse && !arrival;
    facilityId.disabled = !warehouse && !arrival;
    const active = availableFacilities.filter(facility => facility.active);
    const currentWarehouse = active.find(facility =>
      facility.id === selectedParcel?.currentFacilityId && facility.type === 'WAREHOUSE');
    facilityId.required = arrival || (warehouse && !currentWarehouse);
    facilityId.replaceChildren(new Option('Choose facility', ''));
    for (const facility of active) {
      if (facility.type === 'WAREHOUSE' || (arrival && facility.id === selectedParcel.destinationPickupPointId)) {
        facilityId.add(new Option(`${facility.code} · ${facility.name}`, facility.id));
      }
    }
    facilityId.value = warehouse ? currentWarehouse?.id ?? '' : '';
  }

  async function loadDetail(id) {
    const revision = ++detailRevision;
    if (detailId !== id) {
      pendingTransition = undefined;
      $('parcelDetail').hidden = true;
    }
    detailId = id;
    const path = `${parcelsPath}/${id}`;
    const operator = role === 'ROLE_OPERATOR';
    const [parcel, history, facilities, choices] = await Promise.all([
      request(path), request(`${path}/history`),
      operator ? request(facilitiesPath) : null,
      operator ? request(`${path}/transitions`, {}, 'transitionFeedback') : null,
    ]);
    if (!parcel || revision !== detailRevision) return;
    selectedParcel = parcel;
    if (facilities) availableFacilities = facilities;
    const fields = [
      ['PostTrack number', parcel.trackingNumber],
      ['Marketplace number', parcel.externalTrackingNumber],
      ['Marketplace', parcel.marketplace],
      ['Product', parcel.productName],
      ['Status', statusLabels[parcel.status]],
      ['Measured weight', parcel.weightKg == null ? 'Awaiting measurement' : `${parcel.weightKg} kg`],
      ['Origin', parcel.origin],
      ['Destination', parcel.destination],
      ['Last updated', new Date(parcel.updatedAt).toLocaleString()],
    ];
    if (role !== 'ROLE_CLIENT') {
      fields.push(
        ['Client', parcel.clientUsername],
        ['Current facility', facilityName(parcel.currentFacilityId)],
        ['Pickup point', facilityName(parcel.destinationPickupPointId)],
      );
    }
    $('parcelFields').replaceChildren(...fields.flatMap(([name, value]) => {
      const term = document.createElement('dt');
      const description = document.createElement('dd');
      term.textContent = name;
      description.textContent = value ?? 'Unassigned';
      return [term, description];
    }));
    $('parcelDetail').hidden = false;
    renderTracking(parcel, history);
    editor.hidden = transition.hidden = !operator;
    if (!editor.hidden) {
      for (const name of ['productName', 'weightKg', 'origin', 'destination']) {
        editor.elements.namedItem(name).value = parcel[name] ?? '';
      }
      facilityOptions(editor.elements.currentFacilityId, parcel.currentFacilityId);
      facilityOptions(editor.elements.destinationPickupPointId, parcel.destinationPickupPointId, 'PICKUP_POINT');
      $('transitionControls').hidden = !choices?.length;
      $('transitionEmpty').hidden = !choices || choices.length > 0;
      transition.elements.status.replaceChildren(new Option('Choose next status', ''),
        ...(choices ?? []).map(status => new Option(statusLabels[status], status)));
      transitionFacilities();
    }
  }

  function editFacility(facility) {
    editingFacility = facility?.id;
    facilityForm.reset();
    $('facilityFormTitle').textContent = facility ? 'Edit facility' : 'Add facility';
    $('facilityActiveLabel').hidden = $('cancelFacilityEdit').hidden = !facility;
    for (const name of ['code', 'type']) {
      facilityForm.elements.namedItem(name).disabled = Boolean(facility);
    }
    if (!facility) return;
    for (const name of ['code', 'type', 'name', 'city', 'address']) {
      facilityForm.elements.namedItem(name).value = facility[name];
    }
    facilityForm.elements.active.checked = facility.active;
  }

  async function loadFacilities() {
    const facilities = await request(facilitiesPath, {}, 'facilityFeedback');
    if (!facilities) return;
    availableFacilities = facilities;
    $('facilityList').replaceChildren(...facilities.map(facility => {
      const row = document.createElement('li');
      const button = document.createElement('button');
      button.type = 'button';
      button.className = 'secondary parcel-item';
      button.textContent = `${facility.code} · ${facility.name}`;
      const label = document.createElement('span');
      label.textContent = `${facility.type === 'WAREHOUSE' ? 'Warehouse' : 'Pickup point'} · ${facility.active ? 'Active' : 'Inactive'}`;
      button.append(label);
      button.addEventListener('click', () => editFacility(facility));
      row.append(button);
      return row;
    }));
    if (!facilities.length) {
      const empty = document.createElement('li');
      empty.textContent = 'No facilities yet.';
      $('facilityList').append(empty);
    }
  }

  $('parcelSearch').addEventListener('submit', event => {
    event.preventDefault();
    const tracking = event.currentTarget.elements.tracking.value.trim();
    $('clearParcelSearch').hidden = !tracking;
    $('parcelDetail').hidden = true;
    detailId = undefined;
    ++detailRevision;
    note('parcelFeedback', '');
    void loadParcels(tracking);
  });

  $('clearParcelSearch').addEventListener('click', () => {
    $('parcelSearch').reset();
    $('clearParcelSearch').hidden = true;
    void loadParcels();
  });

  registration.addEventListener('submit', async event => {
    event.preventDefault();
    const body = Object.fromEntries(new FormData(registration));
    const path = role === 'ROLE_OPERATOR' ? parcelsPath + '/on-behalf' : parcelsPath;
    const parcel = await request(path, payload('POST', body));
    if (!parcel) return;
    registration.reset();
    $('parcelSearch').reset();
    $('clearParcelSearch').hidden = true;
    note('parcelFeedback', 'Parcel registered.');
    await loadParcels();
    await loadDetail(parcel.id);
  });

  editor.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const details = Object.fromEntries(new FormData(editor));
    for (const key of Object.keys(details)) {
      if (details[key] === '') details[key] = null;
    }
    if (details.weightKg !== null) details.weightKg = Number(details.weightKg);
    const updated = await request(`${parcelsPath}/${id}/details`, payload('PUT', details));
    if (!updated || detailId !== id) return;
    note('parcelFeedback', 'Parcel details saved.');
    await loadParcels($('parcelSearch').elements.tracking.value.trim());
    await loadDetail(id);
  });

  transition.elements.status.addEventListener('change', transitionFacilities);
  transition.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const currentSession = session;
    const { status, facilityId } = transition.elements;
    const options = payload('PUT', { status: status.value, facilityId: facilityId.value || null });
    if (pendingTransition?.body !== options.body || pendingTransition.id !== id) {
      pendingTransition = { id, body: options.body, key: crypto.randomUUID() };
    }
    options.headers['Idempotency-Key'] = pendingTransition.key;
    transitionButton.disabled = true;
    note('transitionFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/status`, options, 'transitionFeedback');
      if (!updated || currentSession !== session || detailId !== id) return;
      pendingTransition = undefined;
      note('transitionFeedback', 'Status updated.');
      await Promise.all([loadParcels($('parcelSearch').elements.tracking.value.trim()), loadDetail(id)]);
    } finally {
      if (currentSession === session) transitionButton.disabled = false;
    }
  });

  facilityForm.addEventListener('submit', async event => {
    event.preventDefault();
    const body = Object.fromEntries(new FormData(facilityForm));
    const path = editingFacility ? `${facilitiesPath}/${editingFacility}` : facilitiesPath;
    if (editingFacility) body.active = facilityForm.elements.active.checked;
    const result = await request(path, payload(editingFacility ? 'PUT' : 'POST', body), 'facilityFeedback');
    if (!result) return;
    note('facilityFeedback', 'Facility saved.');
    editFacility();
    await loadFacilities();
  });

  $('cancelFacilityEdit').addEventListener('click', () => editFacility());

  function stop() {
    session?.abort();
    session = undefined;
    role = undefined;
    detailId = undefined;
    ++detailRevision;
    selectedParcel = pendingTransition = undefined;
    availableFacilities = [];
    $('parcelDetail').hidden = true;
    $('clearParcelSearch').hidden = true;
    $('parcelSearch').reset();
    registration.reset();
    editor.reset();
    transition.reset();
    transitionButton.disabled = false;
    editFacility();
    $('parcelList').replaceChildren();
    $('parcelFields').replaceChildren();
    $('trackingProgress').replaceChildren();
    $('trackingHistory').replaceChildren();
    note('transitionFeedback', '');
    $('facilityList').replaceChildren();
    note('parcelFeedback', '');
    note('parcelEmpty', '');
    note('facilityFeedback', '');
  }

  function start(authority) {
    stop();
    session = new AbortController();
    role = authority;
    const client = role === 'ROLE_CLIENT';
    const operator = role === 'ROLE_OPERATOR';
    const admin = role === 'ROLE_ADMIN';
    $('parcelHeading').textContent = client ? 'My Parcels' : 'Parcels';
    $('parcelStats').hidden = !client;
    $('statTotal').textContent = $('statActive').textContent = $('statDelivered').textContent = '—';
    registration.hidden = !client && !operator;
    $('parcelRegisterHeading').textContent = client ? 'Add tracking number' : 'Register for a client';
    $('parcelClientLabel').hidden = !operator;
    registration.elements.clientUsername.disabled = !operator;
    registration.elements.clientUsername.required = operator;
    $('facilities').hidden = $('facilitiesLink').hidden = !admin;
    void loadParcels();
    if (admin) void loadFacilities();
  }

  return { start, stop };
}
