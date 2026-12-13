import { jsonRequest } from './api-session.js';
import { statusLabels } from './parcel-status.js';
import { $, formatDateTime, formatKzt, note, setBusy } from './ui.js';

const parcelsPath = '/api/v1/parcels';
const deliverySteps = ['REGISTERED', 'AT_WAREHOUSE', 'IN_TRANSIT', 'AT_DESTINATION', 'READY_FOR_PICKUP', 'DELIVERED'];

export function setupParcelDetail(request, getSession, labels, facilities, list) {
  const editor = $('parcelEdit');
  const finalizePrice = $('finalizePrice');
  const transition = $('parcelTransition');
  const transitionButton = transition.querySelector('button');
  let detailId;
  let detailRevision = 0;
  let selectedParcel;
  let pendingTransition;

  function facilityName(id) {
    if (!id) return null;
    const facility = facilities.available.find(item => item.id === id);
    return facility ? `${facility.code} · ${facility.name}` : id;
  }

  function facilityOptions(select, selected, type) {
    select.replaceChildren(new Option('Белгіленбеген', ''));
    for (const facility of facilities.available) {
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
      time.textContent = formatDateTime(event.occurredAt);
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
    const active = facilities.available.filter(facility => facility.active);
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
    const role = getSession()?.role;
    const operator = role === 'ROLE_OPERATOR';
    const [parcel, history, catalog, choices] = await Promise.all([
      request(path, { isCurrent }, 'parcelRouteFeedback'), request(`${path}/history`, { isCurrent }),
      role !== 'ROLE_CLIENT' ? facilities.read({ isCurrent }) : null,
      operator ? request(`${path}/transitions`, { isCurrent }, 'transitionFeedback') : null,
    ]);
    if (!parcel || !isCurrent()) return;
    note('parcelRouteFeedback', '');
    selectedParcel = parcel;
    if (catalog) facilities.remember(catalog);
    const fields = [
      ['PostTrack трек-нөмірі', parcel.trackingNumber],
      ['Сыртқы трек-нөмір', parcel.externalTrackingNumber],
      ['Маркетплейс', parcel.marketplace],
      ['Тауар', parcel.productName],
      ['Мәртебе', statusLabels[parcel.status]],
      ['Өлшенген салмақ', parcel.weightKg == null ? 'Өлшеу күтілуде' : `${parcel.weightKg} кг`],
      ['Жөнелтілген жер', parcel.origin],
      ['Межелі жер', parcel.destination],
      ['Соңғы жаңарту', formatDateTime(parcel.updatedAt)],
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

  function closeDetail() {
    $('parcelDetail').hidden = true;
    labels.clear();
    detailId = undefined;
    ++detailRevision;
    note('parcelRouteFeedback', '');
  }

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
      const updated = await request(`${parcelsPath}/${id}/details`, jsonRequest('PUT', details), 'detailFeedback');
      if (!updated || detailId !== id) return;
      note('detailFeedback', 'Жөнелтілім деректері сақталды.');
      await Promise.all([list.loadParcels(), loadDetail(id)]);
    } finally {
      done();
    }
  });

  transition.elements.status.addEventListener('change', transitionFacilities);
  transition.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const currentSession = getSession();
    const { status, facilityId } = transition.elements;
    const options = jsonRequest('PUT', { status: status.value, facilityId: facilityId.disabled ? null : facilityId.value || null });
    if (pendingTransition?.id !== id || pendingTransition?.body !== options.body) {
      pendingTransition = { id, body: options.body, key: crypto.randomUUID() };
    }
    options.headers['Idempotency-Key'] = pendingTransition.key;
    const done = setBusy(transitionButton, 'Сақталуда…');
    note('transitionFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/status`, options, 'transitionFeedback');
      if (!updated || currentSession !== getSession() || detailId !== id) return;
      pendingTransition = undefined;
      note('transitionFeedback', 'Мәртебе жаңартылды.');
      await Promise.all([list.loadParcels(), list.loadStats(), loadDetail(id)]);
    } finally {
      done();
    }
  });

  finalizePrice.addEventListener('submit', async event => {
    event.preventDefault();
    const id = detailId;
    const current = getSession();
    const route = Object.fromEntries(new FormData(finalizePrice));
    const done = setBusy(event.submitter, 'Бекітілуде…');
    note('priceFeedback', '');
    try {
      const updated = await request(`${parcelsPath}/${id}/delivery-price`, jsonRequest('PUT', route), 'priceFeedback');
      if (!updated || getSession() !== current || detailId !== id) return;
      note('parcelFeedback', 'Жеткізу құны бекітілді.');
      await loadDetail(id);
    } finally {
      done();
    }
  });

  function show(id) {
    if (!id) closeDetail();
    else if (detailId !== id) void loadDetail(id, true);
  }

  function reset() {
    closeDetail();
    selectedParcel = pendingTransition = undefined;
    editor.reset();
    finalizePrice.reset();
    note('priceFeedback', '');
    transition.reset();
    transitionButton.disabled = false;
    $('parcelFields').replaceChildren();
    $('trackingProgress').replaceChildren();
    $('trackingHistory').replaceChildren();
    note('transitionFeedback', '');
    note('detailFeedback', '');
  }

  return { close: closeDetail, reset, show };
}
