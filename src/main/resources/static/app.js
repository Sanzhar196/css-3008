import { setupParcelWorkspace } from './parcels.js';

let accessToken;
let correlationId = () => crypto.randomUUID();
const $ = id => document.getElementById(id);

const show = value => {
  $('result').hidden = false;
  $('result').textContent = typeof value === 'string'
    ? value
    : JSON.stringify(value, null, 2);
};
const parcelWorkspace = setupParcelWorkspace(api);

$('businessKey').value = `PR-DEMO-${Date.now()}`;

async function api(url, options = {}) {
  const id = correlationId();
  const headers = {
    'X-Correlation-Id': id,
    ...(options.headers || {}),
  };

  if (accessToken) {
    headers.Authorization = `Bearer ${accessToken}`;
  }

  const response = await fetch(url, { ...options, headers });
  let body;

  try {
    body = await response.json();
  } catch {
    body = null;
  }

  return { response, body, id };
}

$('login').addEventListener('submit', async event => {
  event.preventDefault();
  accessToken = undefined;

  const { response, body } = await api('/api/v1/auth/login', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username: $('username').value,
      password: $('password').value,
    }),
  });

  if (!response.ok) {
    show({ ...body, httpStatus: response.status });
    return;
  }

  accessToken = body.accessToken;
  const me = await api('/api/me');
  if (!me.response.ok) {
    accessToken = undefined;
    show({ ...me.body, httpStatus: me.response.status });
    return;
  }

  $('password').value = '';
  $('login').hidden = true;
  $('session').hidden = false;
  document.querySelector('main').classList.add('workspace');
  $('welcome').textContent = `Welcome, ${me.body.username}`;
  const admin = me.body.authorities.includes('ROLE_ADMIN');
  const staff = admin || me.body.authorities.includes('ROLE_OPERATOR');
  $('operatorsLink').hidden = $('operators').hidden = !admin;
  $('requestsLink').hidden = $('requests').hidden = !staff;
  $('approval').hidden = !admin;
  $('identity').textContent =
    `${me.body.username} · ${me.body.authorities.join(', ')} · token expires in ${body.expiresIn} seconds`;
  parcelWorkspace.start(me.body.authorities[0]);

  show({
    status: response.status,
    message: 'Signed in. Token is kept only in memory.',
  });
});

const operatorsPath = '/api/v1/admin/operators';

async function loadOperators() {
  const token = accessToken;
  const { response, body } = await api(operatorsPath);
  if (accessToken !== token) return;
  if (!response.ok) {
    show({ ...body, httpStatus: response.status });
    return;
  }
  const entries = body.map(operator => {
    const row = document.createElement('li');
    const toggle = document.createElement('button');
    row.textContent = `${operator.username} · ${operator.active ? 'Active' : 'Disabled'}`;
    toggle.type = 'button';
    toggle.className = 'secondary';
    toggle.textContent = operator.active ? 'Disable' : 'Enable';
    toggle.setAttribute('aria-label', `${toggle.textContent} ${operator.username}`);
    toggle.addEventListener('click', async () => {
      toggle.disabled = true;
      try {
        const updated = await api(`${operatorsPath}/${encodeURIComponent(operator.username)}`, {
          method: 'PATCH',
          headers: { 'Content-Type': 'application/json' },
          body: JSON.stringify({ active: !operator.active }),
        });
        if (accessToken !== token) return;
        show({ ...updated.body, httpStatus: updated.response.status });
        if (updated.response.ok) await loadOperators();
      } finally {
        toggle.disabled = false;
      }
    });
    row.append(toggle);
    return row;
  });
  $('operatorList').replaceChildren(...entries);
}

$('operatorsLink').addEventListener('click', loadOperators);
$('loadOperators').addEventListener('click', loadOperators);

$('createOperator').addEventListener('submit', async event => {
  event.preventDefault();
  const form = event.currentTarget;
  const token = accessToken;
  const { response, body } = await api(operatorsPath, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      username: $('operatorUsername').value,
      password: $('operatorPassword').value,
    }),
  });
  if (accessToken !== token) return;
  show({ ...body, httpStatus: response.status });
  if (response.ok) {
    form.reset();
    await loadOperators();
  }
});

$('create').addEventListener('click', async () => {
  const result = await api('/api/v1/purchase-requests', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      businessKey: $('businessKey').value,
      title: $('title').value,
    }),
  });

  if (result.body?.id) {
    $('requestId').value = result.body.id;
  }

  show({ ...result.body, httpStatus: result.response.status });
});

$('approve').addEventListener('click', async () => {
  const result = await api(
    `/api/v1/purchase-requests/${encodeURIComponent($('requestId').value)}/approve`,
    { method: 'POST' },
  );

  show({
    ...result.body,
    httpStatus: result.response.status,
    note: result.response.status === 403 ? 'Request status was not changed.' : '',
  });
});

$('logout').addEventListener('click', () => {
  accessToken = undefined;
  parcelWorkspace.stop();
  document.querySelector('main').classList.remove('workspace');
  $('session').hidden = true;
  $('login').hidden = false;
  $('operatorList').replaceChildren();
  $('createOperator').reset();
  $('requestId').value = '';
  show('Signed out.');
});
