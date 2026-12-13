import { jsonRequest } from './api-session.js';
import { statusLabels } from './parcel-status.js';
import { parcelHash, parcelPageSize, resolveRoute } from './router.js';
import { $, note, setBusy } from './ui.js';

const parcelsPath = '/api/v1/parcels';

export function setupParcelList(request, getSession, closeDetail) {
  const registration = $('parcelRegister');
  const lookup = $('parcelClientLookup');
  const clientCodeInput = $('operatorClientCode');
  const findClient = $('findClient');
  const statusFilter = $('statusFilter');
  const pager = $('parcelPager');
  const previousPage = $('parcelPrevious');
  const nextPage = $('parcelNext');
  for (const [value, label] of Object.entries(statusLabels)) statusFilter.add(new Option(label, value));
  let listRevision = 0;
  let listRoute = { page: 0, status: '' };
  let listRequestKey;
  let appliedTracking = '';
  let summaryRevision = 0;
  let selectedClientCode;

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
      : getSession()?.role === 'ROLE_CLIENT' ? 'Жөнелтілімдер әлі жоқ. Маркетплейстегі трек-нөміріңізді қосыңыз.'
      : 'Жөнелтілімдер әлі тіркелмеген.');
    $('parcelList').replaceChildren(...parcels.map(parcel => {
      const item = document.createElement('li');
      const link = document.createElement('a');
      const title = document.createElement('span');
      const trackingNumber = document.createElement('small');
      const status = document.createElement('span');
      link.href = parcelHash(parcel.id, listRoute);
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
    const { page, status } = listRoute;
    const revision = ++listRevision;
    const isCurrent = () => revision === listRevision;
    const query = new URLSearchParams({ page, size: parcelPageSize });
    if (appliedTracking) query.set('trackingNumber', appliedTracking);
    if (status) query.set('status', status);
    listRequestKey = parcelHash(undefined, listRoute);
    previousPage.disabled = nextPage.disabled = true;
    const result = await request(parcelsPath + '?' + query, { isCurrent }, 'parcelFeedback',
      (response, items) => ({ items, hasNext: response.headers.get('X-Has-Next-Page') === 'true' }));
    if (!isCurrent()) return;
    if (!result?.items) {
      listRequestKey = undefined;
      pager.hidden = true;
      $('parcelList').replaceChildren();
      note('parcelEmpty', 'Жөнелтілімдер тізімін жүктеу мүмкін болмады.');
      return;
    }
    if (!result.items.length && page > 0) {
      const route = resolveRoute(location.hash, getSession()?.role);
      listRequestKey = undefined;
      if (route.section !== 'parcels' || route.page !== page || route.status !== status) return;
      listRoute = { page: 0, status };
      history.replaceState(null, '', parcelHash(route.parcelId, listRoute));
      $('parcelBackToList').href = parcelHash(undefined, listRoute);
      return loadParcels();
    }
    renderParcelList(result.items);
    pager.hidden = page === 0 && !result.hasNext;
    $('parcelPage').textContent = `${page + 1}-бет`;
    previousPage.disabled = page === 0;
    nextPage.disabled = !result.hasNext;
  }

  function show(route) {
    listRoute = { page: route.page, status: route.status };
    statusFilter.value = route.status;
    $('clearParcelSearch').hidden = !appliedTracking && !route.status;
    const listHash = parcelHash(undefined, listRoute);
    $('parcelBackToList').href = listHash;
    if (listRequestKey !== listHash) void loadParcels();
  }

  function goToList(page) {
    const hash = parcelHash(undefined, { page, status: statusFilter.value });
    if (location.hash !== hash) location.hash = hash;
    else {
      closeDetail();
      $('clearParcelSearch').hidden = !appliedTracking && !statusFilter.value;
      void loadParcels();
    }
  }

  function updateSearch(tracking) {
    appliedTracking = tracking;
    listRequestKey = undefined;
    note('parcelFeedback', '');
    goToList(0);
  }

  $('parcelSearch').addEventListener('submit', event => {
    event.preventDefault();
    updateSearch(event.currentTarget.elements.tracking.value.trim());
  });

  statusFilter.addEventListener('change', () => updateSearch(appliedTracking));

  for (const [button, offset] of [[previousPage, -1], [nextPage, 1]]) {
    button.addEventListener('click', () => {
      goToList(listRoute.page + offset);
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
    const currentSession = getSession();
    clearClientLookup();
    if (!/^PT-[0-9]{10}$/.test(code)) {
      note('clientLookupFeedback', 'Клиент кодын PT- және 10 сан пішімінде енгізіңіз.', 'error');
      return;
    }
    const done = setBusy(findClient, 'Ізделуде…');
    try {
      const client = await request(`/api/v1/clients/by-code/${encodeURIComponent(code)}`, {}, 'clientLookupFeedback');
      if (!client || getSession() !== currentSession || code !== clientCodeInput.value.trim().toUpperCase()) return;
      selectedClientCode = client.customerCode;
      const name = [client.firstName, client.lastName].filter(Boolean).join(' ');
      note('clientLookupFeedback', [name || 'Клиент табылды', client.customerCode].join(' · '));
    } finally {
      done();
    }
  });

  registration.addEventListener('submit', async event => {
    event.preventDefault();
    const current = getSession();
    const operator = current?.role === 'ROLE_OPERATOR';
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
      const parcel = await request(path, jsonRequest('POST', body));
      if (!parcel) return;
      registration.reset();
      clearClientLookup();
      $('parcelSearch').reset();
      appliedTracking = '';
      listRequestKey = undefined;
      note('parcelFeedback', 'Жөнелтілім тіркелді.');
      if (current === getSession()) {
        location.hash = parcelHash(parcel.id);
        await loadStats();
      }
    } finally {
      done();
    }
  });

  function reset() {
    ++listRevision;
    ++summaryRevision;
    listRoute = { page: 0, status: '' };
    listRequestKey = undefined;
    pager.hidden = true;
    appliedTracking = '';
    $('clearParcelSearch').hidden = true;
    $('parcelSearch').reset();
    registration.reset();
    clearClientLookup();
    $('parcelList').replaceChildren();
    note('overviewFeedback', '');
    note('parcelFeedback', '');
    note('parcelEmpty', '');
  }

  function start(role) {
    const client = role === 'ROLE_CLIENT';
    const operator = role === 'ROLE_OPERATOR';
    $('parcelHeading').textContent = client ? 'Менің жөнелтілімдерім' : 'Жөнелтілімдер';
    $('parcelsNavLabel').textContent = $('parcelHeading').textContent;
    $('statTotal').textContent = $('statActive').textContent = $('statDelivered').textContent = '—';
    registration.hidden = !client && !operator;
    $('parcelRegisterHeading').textContent = client ? 'Трек-нөмір қосу' : 'Клиентке жөнелтілім тіркеу';
    lookup.hidden = lookup.disabled = !operator;
    note('parcelEmpty', 'Жөнелтілімдер жүктелуде…');
    void loadStats();
  }

  return { start, reset, show, loadParcels, loadStats };
}
