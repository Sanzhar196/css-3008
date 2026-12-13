import { parcelHash } from './router.js';

const parcelsPath = '/api/v1/parcels';
const facilitiesPath = '/api/v1/facilities';
const $ = id => document.getElementById(id);

export const statusLabels = {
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
const trackingDate = new Intl.DateTimeFormat('kk-KZ', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
});

export function note(id, message, tone = 'info') {
  const element = $(id);
  element.textContent = message;
  element.dataset.tone = tone;
  element.hidden = !message;
}

const knownErrors = {
  'invalid PostTrack tracking number': 'PostTrack трек-нөмірін дұрыс енгізіңіз.',
  'parcel not found': 'Жөнелтілім табылмады.',
  'no active tariff for route': 'Бұл маршрут үшін белсенді тариф жоқ.',
  'an active tariff already exists for route': 'Бұл маршрут үшін белсенді тариф бар.',
  'delivery price already finalized for another route': 'Жеткізу құны басқа маршрут үшін бекітілген.',
  'delivery price requires a weighed parcel that has not been cancelled': 'Құнды бекіту үшін жөнелтілімнің салмағы сақталуы және жөнелтілім белсенді болуы керек.',
  'invalid customer code': 'Клиент кодын PT- және 10 сан пішімінде енгізіңіз.',
  'client not found': 'Осы кодпен белсенді клиент табылмады.',
  'warehouse address requires a warehouse': 'Мекенжай деректерін қоймаға ғана қосуға болады.',
  'default Chinese warehouse needs a complete address': 'Белсенді Қытай қоймасының барлық мекенжай дерегін толтырыңыз. Пошта индексі 6 саннан тұрады.',
  'email is not available': 'Бұл электрондық пошта тіркелген.',
  'invalid credentials': 'Электрондық пошта немесе құпиясөз қате.',
  'password confirmation does not match': 'Құпиясөздер сәйкес келмейді.',
  'password must not exceed 72 UTF-8 bytes': 'Құпиясөз UTF-8 бойынша 72 байттан аспауы керек.',
  'password must contain at least 12 characters': 'Құпиясөз кемінде 12 таңбадан тұруы керек.',
  'password needs uppercase, lowercase, a digit and a special character': 'Құпиясөзге бас әріп, кіші әріп, сан және арнайы таңба енгізіңіз.',
  'phone must be a Kazakhstan number': 'Қазақстан нөмірін +7 пішімінде енгізіңіз.',
  'marketplace tracking number is already registered': 'Бұл маркетплейс трек-нөмірі бұрын тіркелген.',
  'client must exist and be active': 'Белсенді клиент табылмады.',
  'facility code is already registered': 'Бұл нысан коды бұрын тіркелген.',
  'facility must exist and be active': 'Белсенді нысанды таңдаңыз.',
  'facility must be a warehouse': 'Қойма түріндегі нысанды таңдаңыз.',
  'destination facility must be a pickup point': 'Межелі нысан алу пункті болуы керек.',
  'an assigned destination pickup point is required': 'Алдымен межелі алу пунктін белгілеңіз.',
  'arrival at a pickup point must use the assigned destination pickup point': 'Жөнелтілімге белгіленген алу пунктін таңдаңыз.',
  'the parcel must be at its assigned pickup point before delivery': 'Тапсырар алдында жөнелтілім белгіленген алу пунктіне жетуі керек.',
  'closed parcel details cannot be changed': 'Жабылған жөнелтілімнің деректерін өзгерту мүмкін емес.',
};
const statusErrors = {
  400: 'Енгізілген деректерді тексеріңіз.',
  401: 'Кіру деректерін тексеріңіз немесе аккаунтқа қайта кіріңіз.',
  403: 'Бұл әрекетке рұқсатыңыз жоқ.',
  404: 'Сұралған жазба табылмады.',
  409: 'Сұрау жазбаның ағымдағы күйіне сәйкес келмейді.',
  429: 'Кіру әрекеттері тым көп. Біраз уақыттан кейін қайта көріңіз.',
  503: 'Қызмет уақытша қолжетімсіз.',
};

export function apiMessage(response, body) {
  const message = knownErrors[body?.message]
    ?? (body?.code === 'INVALID_TRANSITION' ? 'Бұл мәртебеге ауысуға рұқсат жоқ.' : statusErrors[response.status])
    ?? 'Сұрауды орындау мүмкін болмады.';
  return `${message} (HTTP ${response.status})${body?.correlationId ? ` · Сұрау ID: ${body.correlationId}` : ''}`;
}

export function setBusy(button, label) {
  if (!button) return () => {};
  const original = button.textContent;
  button.disabled = true;
  button.textContent = label;
  return () => {
    button.textContent = original;
    button.disabled = false;
  };
}

const kzt = new Intl.NumberFormat('kk-KZ', { style: 'currency', currency: 'KZT',
  minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const formatKzt = amount => kzt.format(String(amount));

export function setupParcelWorkspace(api, labels) {
  const registration = $('parcelRegister');
  const lookup = $('parcelClientLookup');
  const clientCodeInput = $('operatorClientCode');
  const findClient = $('findClient');
  const warehouseFields = $('warehouseFields');
  const warehouseKeys = ['countryCode', 'province', 'postalCode', 'recipient', 'contactPhone'];
  const editor = $('parcelEdit');
  const finalizePrice = $('finalizePrice');
  const transition = $('parcelTransition');
  const transitionButton = transition.querySelector('button');
  const facilityForm = $('facilityForm');
  const statusFilter = $('statusFilter');
  const pager = $('parcelPager');
  const previousPage = $('parcelPrevious');
  const nextPage = $('parcelNext');
  for (const [value, label] of Object.entries(statusLabels)) statusFilter.add(new Option(label, value));
  let role;
  let session;
  let detailId;
  let editingFacility;
  let availableFacilities = [];
  let listRevision = 0;
  let detailRevision = 0;
  let selectedParcel;
  let pendingTransition;
  let page = 0;
  let appliedTracking = '';
  let summaryRevision = 0;
  let selectedClientCode;

  async function request(url, { isCurrent = () => true, ...options } = {}, feedback = 'parcelFeedback',
    read = (_, body) => body) {
    const current = session;
    if (!current) return null;
    try {
      const { response, body } = await api(url, { ...options, signal: current.signal });
      if (current.signal.aborted || !isCurrent()) return null;
      if (!response.ok) {
        note(feedback, apiMessage(response, body), 'error');
        return null;
      }
      return read(response, body);
    } catch {
      if (!current.signal.aborted && isCurrent()) note(feedback, 'PostTrack қызметіне қосылу мүмкін болмады.', 'error');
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

  async function loadStats() {
    const revision = ++summaryRevision;
    const stats = await request(parcelsPath + '/summary', {}, 'overviewFeedback');
    if (!stats || revision !== summaryRevision) return;
    $('statTotal').textContent = stats.total;
    $('statActive').textContent = stats.active;
    $('statDelivered').textContent = stats.delivered;
    note('overviewFeedback', '');
  }

  function renderParcelList(parcels) {
    const filtered = appliedTracking || statusFilter.value;
    note('parcelEmpty', parcels.length ? '' : filtered ? 'Іздеу мен сүзгіге сай жөнелтілім табылмады.'
      : role === 'ROLE_CLIENT' ? 'Жөнелтілімдер әлі жоқ. Маркетплейстегі трек-нөміріңізді қосыңыз.'
      : 'Жөнелтілімдер әлі тіркелмеген.');
    $('parcelList').replaceChildren(...parcels.map(parcel => {
      const item = document.createElement('li');
      const link = document.createElement('a');
      const title = document.createElement('span');
      const trackingNumber = document.createElement('small');
      const status = document.createElement('span');
      link.href = parcelHash(parcel.id);
      link.className = 'parcel-item secondary';
      title.className = 'row-title';
      title.textContent = parcel.productName || parcel.externalTrackingNumber;
      if (parcel.productName) trackingNumber.textContent = `${parcel.trackingNumber} · ${parcel.externalTrackingNumber}`;
      else trackingNumber.textContent = parcel.trackingNumber;
      title.append(trackingNumber);
      link.setAttribute('aria-label', `Жөнелтілімді ашу ${parcel.externalTrackingNumber}`);
      status.className = 'badge';
      status.dataset.status = parcel.status;
      status.textContent = statusLabels[parcel.status];
      link.append(title, status);
      item.append(link);
      return item;
    }));
  }

  async function loadParcels() {
    const revision = ++listRevision;
    const query = new URLSearchParams({ page, size: 20 });
    if (appliedTracking) query.set('trackingNumber', appliedTracking);
    if (statusFilter.value) query.set('status', statusFilter.value);
    previousPage.disabled = nextPage.disabled = true;
    const result = await request(parcelsPath + '?' + query, {}, 'parcelFeedback',
      (response, items) => ({ items, hasNext: response.headers.get('X-Has-Next-Page') === 'true' }));
    if (revision !== listRevision) return;
    if (!result) {
      pager.hidden = true;
      $('parcelList').replaceChildren();
      note('parcelEmpty', 'Жөнелтілімдер тізімін жүктеу мүмкін болмады.');
      return;
    }
    if (!result.items.length && page > 0) {
      page = 0;
      return loadParcels();
    }
    renderParcelList(result.items);
    pager.hidden = page === 0 && !result.hasNext;
    $('parcelPage').textContent = `${page + 1}-бет`;
    previousPage.disabled = page === 0;
    nextPage.disabled = !result.hasNext;
  }

  function facilityName(id) {
    if (!id) return null;
    const facility = availableFacilities.find(item => item.id === id);
    return facility ? `${facility.code} · ${facility.name}` : id;
  }

  function facilityOptions(select, selected, type) {
    select.replaceChildren(new Option('Белгіленбеген', ''));
    for (const facility of availableFacilities) {
      if (facility.active && (!type || facility.type === type)) {
        select.add(new Option(`${facility.code} · ${facility.name}`, facility.id));
      }
    }
    if (selected && !Array.from(select.options).some(option => option.value === selected)) {
      select.add(new Option('Нысан белсенді емес. Басқа нысанды таңдаңыз.', selected));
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
    facilityId.replaceChildren(new Option('Нысанды таңдаңыз', ''));
    for (const facility of active) {
      if (facility.type === 'WAREHOUSE' || (arrival && facility.id === selectedParcel.destinationPickupPointId)) {
        facilityId.add(new Option(`${facility.code} · ${facility.name}`, facility.id));
      }
    }
    facilityId.value = warehouse ? currentWarehouse?.id ?? '' : '';
  }

  async function loadDetail(id, focus = false) {
    const revision = ++detailRevision;
    const isCurrent = () => revision === detailRevision;
    if (detailId !== id) {
      pendingTransition = undefined;
      $('parcelDetail').hidden = true;
      labels.clear();
      finalizePrice.reset();
      note('transitionFeedback', '');
      note('detailFeedback', '');
      note('priceFeedback', '');
      note('parcelRouteFeedback', 'Жөнелтілім жүктелуде…');
    }
    detailId = id;
    const path = `${parcelsPath}/${id}`;
    const operator = role === 'ROLE_OPERATOR';
    const [parcel, history, facilities, choices] = await Promise.all([
      request(path, { isCurrent }, 'parcelRouteFeedback'), request(`${path}/history`, { isCurrent }),
      role !== 'ROLE_CLIENT' ? request(facilitiesPath, { isCurrent }) : null,
      operator ? request(`${path}/transitions`, { isCurrent }, 'transitionFeedback') : null,
    ]);
    if (!parcel || !isCurrent()) return;
    note('parcelRouteFeedback', '');
    selectedParcel = parcel;
    if (facilities) availableFacilities = facilities;
    const fields = [
      ['PostTrack трек-нөмірі', parcel.trackingNumber],
      ['Сыртқы трек-нөмір', parcel.externalTrackingNumber],
      ['Маркетплейс', parcel.marketplace],
      ['Тауар', parcel.productName],
      ['Мәртебе', statusLabels[parcel.status]],
      ['Өлшенген салмақ', parcel.weightKg == null ? 'Өлшеу күтілуде' : `${parcel.weightKg} кг`],
      ['Жөнелтілген жер', parcel.origin],
      ['Межелі жер', parcel.destination],
      ['Соңғы жаңарту', trackingDate.format(new Date(parcel.updatedAt))],
    ];
    const charge = parcel.deliveryCharge;
    fields.push(['Жеткізу құны', charge ? formatKzt(charge.amount) : 'Әлі бекітілмеген']);
    if (charge) {
      fields.push(['Бекітілген тариф', charge.tariffName],
        ['Бағаланған маршрут', `${charge.originCountry} → ${charge.destinationCountry}`],
        ['Бағаға алынған салмақ', `${charge.weightKg} кг`]);
    }
    finalizePrice.hidden = !['ROLE_OPERATOR', 'ROLE_ADMIN'].includes(role)
      || parcel.weightKg == null || parcel.status === 'CANCELLED' || Boolean(charge);
    if (role !== 'ROLE_CLIENT') {
      fields.push(
        ['Клиент', parcel.clientUsername],
        ['Ағымдағы нысан', facilityName(parcel.currentFacilityId)],
        ['Алу пункті', facilityName(parcel.destinationPickupPointId)],
      );
    }
    $('parcelFields').replaceChildren(...fields.flatMap(([name, value]) => {
      const term = document.createElement('dt');
      const description = document.createElement('dd');
      term.textContent = name;
      description.textContent = value ?? 'Белгіленбеген';
      return [term, description];
    }));
    $('parcelDetail').hidden = false;
    renderTracking(parcel, history);
    void labels.show(parcel, role !== 'ROLE_CLIENT');
    if (focus) $('parcelDetail').focus();
    const closed = parcel.status === 'DELIVERED' || parcel.status === 'CANCELLED';
    editor.hidden = !operator || closed;
    transition.hidden = !operator;
    if (!editor.hidden) {
      for (const name of ['productName', 'weightKg', 'origin', 'destination']) {
        editor.elements.namedItem(name).value = parcel[name] ?? '';
      }
      facilityOptions(editor.elements.currentFacilityId, parcel.currentFacilityId);
      facilityOptions(editor.elements.destinationPickupPointId, parcel.destinationPickupPointId, 'PICKUP_POINT');
    }
    if (operator) {
      $('transitionControls').hidden = !choices?.length;
      $('transitionEmpty').hidden = !choices || choices.length > 0;
      transition.elements.status.replaceChildren(new Option('Мәртебені таңдаңыз', ''),
        ...(choices ?? []).map(status => new Option(statusLabels[status], status)));
      transitionFacilities();
    }
  }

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

  function closeDetail() {
    $('parcelDetail').hidden = true;
    labels.clear();
    detailId = undefined;
    ++detailRevision;
    note('parcelRouteFeedback', '');
  }

  function returnToList() {
    closeDetail();
    location.hash = '#/parcels';
  }

  function updateSearch(tracking) {
    appliedTracking = tracking;
    page = 0;
    $('clearParcelSearch').hidden = !tracking && !statusFilter.value;
    returnToList();
    note('parcelFeedback', '');
    void loadParcels();
  }

  $('parcelSearch').addEventListener('submit', event => {
    event.preventDefault();
    updateSearch(event.currentTarget.elements.tracking.value.trim());
  });

  statusFilter.addEventListener('change', () => updateSearch(appliedTracking));

  for (const [button, offset] of [[previousPage, -1], [nextPage, 1]]) {
    button.addEventListener('click', () => {
      page += offset;
      returnToList();
      void loadParcels();
    });
  }

  $('clearParcelSearch').addEventListener('click', () => {
    $('parcelSearch').reset();
    updateSearch('');
  });

  function clearClientLookup() {
    selectedClientCode = undefined;
    note('clientLookupFeedback', '');
  }

  clientCodeInput.addEventListener('input', clearClientLookup);
  clientCodeInput.addEventListener('keydown', event => {
    if (event.key === 'Enter') {
      event.preventDefault();
      findClient.click();
    }
  });
  findClient.addEventListener('click', async () => {
    const code = clientCodeInput.value.trim().toUpperCase();
    const currentSession = session;
    clearClientLookup();
    if (!/^PT-[0-9]{10}$/.test(code)) {
      note('clientLookupFeedback', 'Клиент кодын PT- және 10 сан пішімінде енгізіңіз.', 'error');
      return;
    }
    const done = setBusy(findClient, 'Ізделуде…');
    try {
      const client = await request(`/api/v1/clients/by-code/${encodeURIComponent(code)}`, {}, 'clientLookupFeedback');
      if (!client || session !== currentSession || code !== clientCodeInput.value.trim().toUpperCase()) return;
      selectedClientCode = client.customerCode;
      const name = [client.firstName, client.lastName].filter(Boolean).join(' ');
      note('clientLookupFeedback', [name || 'Клиент табылды', client.customerCode].join(' · '));
    } finally {
      done();
    }
  });

  registration.addEventListener('submit', async event => {
    event.preventDefault();
    const operator = role === 'ROLE_OPERATOR';
    const current = session;
    if (operator && !selectedClientCode) {
      note('clientLookupFeedback', 'Алдымен клиентті коды бойынша тауып, таңдаңыз.', 'error');
      clientCodeInput.focus();
      return;
    }
    const done = setBusy(event.submitter, 'Тіркелуде…');
    const body = Object.fromEntries(new FormData(registration));
    if (operator) body.clientCode = selectedClientCode;
    const path = operator ? parcelsPath + '/on-behalf' : parcelsPath;
    note('parcelFeedback', '');
    try {
      const parcel = await request(path, payload('POST', body));
      if (!parcel) return;
      registration.reset();
      clearClientLookup();
      $('parcelSearch').reset();
      appliedTracking = '';
      page = 0;
      $('clearParcelSearch').hidden = true;
      note('parcelFeedback', 'Жөнелтілім тіркелді.');
      await Promise.all([loadParcels(), loadStats()]);
      if (current === session) location.hash = parcelHash(parcel.id);
    } finally {
      done();
    }
  });

  editor.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const done = setBusy(event.submitter, 'Сақталуда…');
    const details = Object.fromEntries(new FormData(editor));
    for (const key of Object.keys(details)) {
      if (details[key] === '') details[key] = null;
    }
    if (details.weightKg !== null) details.weightKg = Number(details.weightKg);
    note('detailFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/details`, payload('PUT', details), 'detailFeedback');
      if (!updated || detailId !== id) return;
      note('detailFeedback', 'Жөнелтілім деректері сақталды.');
      await Promise.all([loadParcels(), loadDetail(id)]);
    } finally {
      done();
    }
  });

  transition.elements.status.addEventListener('change', transitionFacilities);
  transition.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const currentSession = session;
    const { status, facilityId } = transition.elements;
    const options = payload('PUT', { status: status.value, facilityId: facilityId.disabled ? null : facilityId.value || null });
    if (pendingTransition?.id !== id || pendingTransition?.body !== options.body) {
      pendingTransition = { id, body: options.body, key: crypto.randomUUID() };
    }
    options.headers['Idempotency-Key'] = pendingTransition.key;
    const done = setBusy(transitionButton, 'Сақталуда…');
    note('transitionFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/status`, options, 'transitionFeedback');
      if (!updated || currentSession !== session || detailId !== id) return;
      pendingTransition = undefined;
      note('transitionFeedback', 'Мәртебе жаңартылды.');
      await Promise.all([loadParcels(), loadStats(), loadDetail(id)]);
    } finally {
      done();
    }
  });

  finalizePrice.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const current = session;
    const route = Object.fromEntries(new FormData(finalizePrice));
    const done = setBusy(event.submitter, 'Бекітілуде…');
    note('priceFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/delivery-price`, payload('PUT', route), 'priceFeedback');
      if (!updated || session !== current || detailId !== id) return;
      note('parcelFeedback', 'Жеткізу құны бекітілді.');
      await loadDetail(id);
    } finally {
      done();
    }
  });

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
      const result = await request(path, payload(editingFacility ? 'PUT' : 'POST', body), 'facilityFeedback');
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

  function stop() {
    labels.clear();
    session?.abort();
    session = undefined;
    role = undefined;
    ++listRevision;
    ++summaryRevision;
    page = 0;
    pager.hidden = true;
    appliedTracking = '';
    detailId = undefined;
    ++detailRevision;
    selectedParcel = pendingTransition = undefined;
    availableFacilities = [];
    $('parcelDetail').hidden = true;
    $('clearParcelSearch').hidden = true;
    $('parcelSearch').reset();
    registration.reset();
    clearClientLookup();
    editor.reset();
    finalizePrice.reset();
    note('priceFeedback', '');
    transition.reset();
    transitionButton.disabled = false;
    editFacility();
    $('parcelList').replaceChildren();
    $('parcelFields').replaceChildren();
    $('trackingProgress').replaceChildren();
    $('trackingHistory').replaceChildren();
    note('transitionFeedback', '');
    note('detailFeedback', '');
    note('overviewFeedback', '');
    $('facilityList').replaceChildren();
    note('parcelFeedback', '');
    note('parcelRouteFeedback', '');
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
    $('parcelHeading').textContent = client ? 'Менің жөнелтілімдерім' : 'Жөнелтілімдер';
    $('parcelsNavLabel').textContent = $('parcelHeading').textContent;
    $('statTotal').textContent = $('statActive').textContent = $('statDelivered').textContent = '—';
    registration.hidden = !client && !operator;
    $('parcelRegisterHeading').textContent = client ? 'Трек-нөмір қосу' : 'Клиентке жөнелтілім тіркеу';
    lookup.hidden = lookup.disabled = !operator;
    $('statWarehouses').textContent = $('statPickupPoints').textContent = '—';
    note('parcelEmpty', 'Жөнелтілімдер жүктелуде…');
    void loadParcels();
    void loadStats();
    if (admin) void loadFacilities();
  }

  return { start, stop, open: id => loadDetail(id, true), close: closeDetail };
}
