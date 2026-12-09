import { apiMessage, note, setBusy, setupParcelWorkspace } from './parcels.js';
import { accountPayload, setupAuthForm } from './auth-form.js';
import { setupWarehouseAddress } from './warehouse.js';
import { setupTariffs } from './tariffs.js';
import { setupParcelLabels } from './parcel-labels.js';
import { setupParcelScanning } from './parcel-scanning.js';
import { setupNotificationCenter } from './notification-center.js';

const $ = id => document.getElementById(id);
const operatorsPath = '/api/v1/admin/operators';
const roles = {
  ROLE_CLIENT: ['Клиент', 'Өз жөнелтілімдеріңізді тіркеп, жеткізу барысын бақылаңыз.'],
  ROLE_OPERATOR: ['Оператор', 'Жөнелтілімдерді тіркеңіз, нысандарды белгілеңіз және мәртебені жаңартыңыз.'],
  ROLE_ADMIN: ['Әкімші', 'Жөнелтілімдер, операторлар және нысандар көрсеткіштерін қараңыз.'],
};

let accessToken;
let currentRole;
const parcelWorkspace = setupParcelWorkspace(api, setupParcelLabels(api));
const scanning = setupParcelScanning(api, id => {
  location.hash = 'parcels';
  return parcelWorkspace.open(id);
});
const notifications = setupNotificationCenter(api, id => {
  location.hash = 'parcels';
  return parcelWorkspace.open(id);
});
const warehouseAddress = setupWarehouseAddress(api);
const tariffs = setupTariffs(api);
setupAuthForm($('login'));
setupAuthForm($('createOperator'));

async function api(url, { png = false, ...options } = {}) {
  const id = crypto.randomUUID();
  const headers = { 'X-Correlation-Id': id, ...options.headers };
  if (accessToken) headers.Authorization = `Bearer ${accessToken}`;
  const response = await fetch(url, { ...options, headers });
  const body = png && response.ok ? await response.blob() : await response.json().catch(() => null);
  return { response, body, id };
}

function json(method, data) {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) };
}

function collapseMenu() {
  $('workspaceNav').classList.remove('is-open');
  $('navToggle').setAttribute('aria-expanded', 'false');
}

function displayPage(focus = false) {
  if (!currentRole) return;
  const links = [...$('workspaceNav').querySelectorAll('[data-page]')];
  const active = links.find(link => !link.hidden && link.hash === location.hash) ?? links[0];
  const view = $(active.dataset.page);
  for (const panel of document.querySelectorAll('[data-view]')) panel.hidden = panel !== view;
  for (const link of links) {
    if (link === active) link.setAttribute('aria-current', 'page');
    else link.removeAttribute('aria-current');
  }
  $('pageLabel').textContent = active.lastElementChild.textContent;
  tariffs.visit(view.id);
  notifications.visit(view.id);
  if (view.id !== 'parcel-scan') scanning.clear();
  if (view.id === 'warehouse-address') void warehouseAddress.load();
  else warehouseAddress.clear();
  collapseMenu();
  if (focus) view.focus({ preventScroll: true });
}

$('navToggle').addEventListener('click', () => {
  const expanded = $('workspaceNav').classList.toggle('is-open');
  $('navToggle').setAttribute('aria-expanded', String(expanded));
});

$('workspaceNav').addEventListener('click', event => {
  if (event.target.closest('[data-page]')) collapseMenu();
});

window.addEventListener('hashchange', () => {
  displayPage(true);
  window.scrollTo(0, 0);
});

$('login').addEventListener('submit', async event => {
  event.preventDefault();
  const button = event.submitter ?? event.currentTarget.querySelector('button');
  const done = setBusy(button, 'Кіру орындалуда…');
  note('loginFeedback', '');
  try {
    const loggedIn = await api('/api/v1/auth/login', json('POST', {
      email: $('email').value,
      password: $('password').value,
    }));
    if (!loggedIn.response.ok || !loggedIn.body?.accessToken) {
      note('loginFeedback', apiMessage(loggedIn.response, loggedIn.body), 'error');
      return;
    }
    accessToken = loggedIn.body.accessToken;
    const me = await api('/api/me');
    const role = me.body?.authorities?.find(authority => Object.hasOwn(roles, authority));
    if (!me.response.ok || !role) {
      accessToken = undefined;
      note('loginFeedback', apiMessage(me.response, me.body), 'error');
      return;
    }

    const [label, description] = roles[role];
    const admin = role === 'ROLE_ADMIN';
    currentRole = role;
    $('login').reset();
    $('auth').hidden = true;
    $('session').hidden = false;
    const profile = me.body.profile;
    const fullName = [profile.firstName, profile.lastName].filter(Boolean).join(' ');
    const display = fullName || profile.email || me.body.username;
    $('welcome').textContent = `Сәлем, ${display}!`;
    $('roleLabel').textContent = label;
    $('welcomeNote').textContent = description;
    $('headerUsername').textContent = display;
    $('identity').textContent = fullName || 'Көрсетілмеген';
    $('identityEmail').textContent = profile.email || 'Бекітілмеген';
    $('identityPhone').textContent = profile.phone || 'Көрсетілмеген';
    $('avatar').textContent = display.slice(0, 1).toUpperCase();
    $('identityRole').textContent = label;
    $('operatorsLink').hidden = $('facilitiesLink').hidden = $('adminStats').hidden = !admin;
    $('warehouseAddressLink').hidden = $('calculatorLink').hidden = role !== 'ROLE_CLIENT';
    $('tariffsLink').hidden = !admin;
    $('notificationsLink').hidden = role !== 'ROLE_CLIENT';
    if (role === 'ROLE_CLIENT') notifications.start();
    $('scanLink').hidden = role !== 'ROLE_OPERATOR';
    parcelWorkspace.start(role);
    if (admin) void loadOperators();
    displayPage(true);
  } catch {
    accessToken = undefined;
    note('loginFeedback', 'PostTrack қызметіне қосылу мүмкін болмады. Қайта көріңіз.', 'error');
  } finally {
    done();
  }
});

async function adminRequest(path, options) {
  const token = accessToken;
  try {
    const { response, body } = await api(path, options);
    if (accessToken !== token) return null;
    if (!response.ok) {
      note('operatorFeedback', apiMessage(response, body), 'error');
      return null;
    }
    return body;
  } catch {
    if (accessToken === token) note('operatorFeedback', 'Операторлар қызметіне қосылу мүмкін болмады.', 'error');
    return null;
  }
}

async function loadOperators() {
  if (currentRole !== 'ROLE_ADMIN') return;
  const operators = await adminRequest(operatorsPath);
  if (!operators) return;
  $('statOperators').textContent = operators.filter(operator => operator.active).length;
  $('operatorList').replaceChildren(...operators.map(operator => {
    const row = document.createElement('li');
    row.className = 'management-row';
    const name = document.createElement('strong');
    name.textContent = operator.email || operator.username;
    const badge = document.createElement('span');
    badge.className = 'badge';
    badge.dataset.status = operator.active ? 'active' : 'inactive';
    badge.textContent = operator.active ? 'Белсенді' : 'Өшірілген';
    const toggle = document.createElement('button');
    toggle.type = 'button';
    toggle.className = 'secondary';
    toggle.textContent = operator.active ? 'Өшіру' : 'Қосу';
    toggle.setAttribute('aria-label', `${operator.email || operator.username}: ${toggle.textContent}`);
    toggle.addEventListener('click', async () => {
      const done = setBusy(toggle, 'Сақталуда…');
      try {
        const updated = await adminRequest(`${operatorsPath}/${encodeURIComponent(operator.username)}`,
          json('PATCH', { active: !operator.active }));
        if (updated) {
          note('operatorFeedback', 'Оператор күйі жаңартылды.');
          await loadOperators();
        }
      } finally {
        done();
      }
    });
    row.append(name, badge, toggle);
    return row;
  }));
  if (operators.length === 0) {
    const empty = document.createElement('li');
    empty.className = 'empty-state';
    empty.textContent = 'Операторлар әлі қосылмаған.';
    $('operatorList').append(empty);
  }
}

$('loadOperators').addEventListener('click', () => {
  note('operatorFeedback', '');
  void loadOperators();
});

$('createOperator').addEventListener('submit', async event => {
  event.preventDefault();
  const form = event.currentTarget;
  const data = accountPayload(form, 'operatorFeedback');
  if (!data) return;
  const done = setBusy(event.submitter, 'Қосылуда…');
  note('operatorFeedback', '');
  try {
    const created = await adminRequest(operatorsPath, json('POST', data));
    if (created) {
      form.reset();
      note('operatorFeedback', 'Оператор қосылды.');
      await loadOperators();
    }
  } finally {
    done();
  }
});

$('logout').addEventListener('click', () => {
  accessToken = undefined;
  currentRole = undefined;
  parcelWorkspace.stop();
  warehouseAddress.clear();
  tariffs.clear();
  scanning.clear();
  notifications.stop();
  $('session').hidden = true;
  $('auth').hidden = false;
  $('operatorList').replaceChildren();
  $('createOperator').reset();
  $('statOperators').textContent = '—';
  note('operatorFeedback', '');
  history.replaceState(null, '', location.pathname);
  note('loginFeedback', 'Аккаунттан шықтыңыз.');
  $('email').focus();
});
