import { apiMessage, formatKzt, note, statusLabels } from './parcels.js';

const $ = id => document.getElementById(id);
const path = '/api/v1/notifications';
const date = new Intl.DateTimeFormat('kk-KZ', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
});
const headings = {
  'parcel.registered': 'Жөнелтілім тіркелді',
  'parcel.status.changed': 'Жөнелтілім мәртебесі жаңарды',
  'parcel.readyForPickup': 'Жөнелтілім алып кетуге дайын',
  'parcel.delivered': 'Жөнелтілім тапсырылды',
  'parcel.cancelled': 'Жөнелтілімнің күші жойылды',
  'parcel.deliveryPrice.finalized': 'Жеткізу құны бекітілді',
};

export function notificationRequests(refresh, interval = 30_000) {
  let session;

  function enqueue(task) {
    if (!session) return Promise.resolve();
    const current = session;
    clearTimeout(current.timer);
    const next = current.pending.then(() => {
      if (!current.signal.aborted) return task(current.signal);
    });
    const completed = next.catch(() => {}).finally(() => {
      if (current === session && current.pending === completed) {
        current.timer = setTimeout(() => { void enqueue(refresh); }, interval);
      }
    });
    current.pending = completed;
    return completed;
  }

  function stop() {
    if (!session) return;
    clearTimeout(session.timer);
    session.controller.abort();
    session = undefined;
  }

  function start() {
    stop();
    const controller = new AbortController();
    session = { controller, signal: controller.signal, pending: Promise.resolve() };
    return enqueue(refresh);
  }

  return { start, stop, refresh: () => enqueue(refresh), change: enqueue };
}

export function setupNotificationCenter(api, openParcel) {
  const bell = $('notificationBell');
  const preview = $('notificationPreview');
  const previewList = $('notificationPreviewList');
  const list = $('notificationList');
  const readAll = $('notificationReadAll');
  let center = false;
  let page = 0;
  let unread = 0;
  let updating = false;
  let sessionVersion = 0;
  const requests = notificationRequests(refresh);

  function togglePreview(open) {
    preview.hidden = !open;
    bell.setAttribute('aria-expanded', String(open));
  }

  function showCount(count) {
    unread = count;
    $('notificationCount').textContent = count > 99 ? '99+' : String(count);
    $('notificationCount').hidden = count === 0;
    bell.setAttribute('aria-label', count ? `Хабарландырулар, оқылмағаны ${count}` : 'Хабарландырулар');
    readAll.disabled = updating || count === 0;
  }

  async function send(url, signal, options = {}) {
    const { response, body } = await api(url, { ...options, signal });
    if (!response.ok) throw new Error(apiMessage(response, body));
    return body;
  }

  function render(target, items) {
    const signature = JSON.stringify(items);
    if (target.dataset.items === signature) return;
    target.dataset.items = signature;
    target.replaceChildren(...items.map(item => {
      const row = document.createElement('li');
      row.className = 'notification-item';
      row.dataset.unread = String(!item.read);
      const heading = document.createElement('strong');
      heading.textContent = headings[item.messageKey] ?? 'Жөнелтілім туралы хабарлама';
      const { trackingNumber, status, amount, currency } = item.messageParams;
      const detail = document.createElement('p');
      const value = currency === 'KZT' && amount != null ? formatKzt(amount) : statusLabels[status];
      detail.textContent = [trackingNumber, value].filter(Boolean).join(' · ');
      const state = document.createElement('span');
      state.className = 'badge';
      state.textContent = item.read ? 'Оқылған' : 'Оқылмаған';
      const time = document.createElement('time');
      time.dateTime = item.createdAt;
      time.textContent = date.format(new Date(item.createdAt));
      const link = document.createElement('a');
      link.href = '#parcels';
      link.textContent = 'Жөнелтілімді ашу';
      link.addEventListener('click', event => {
        if (event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return;
        event.preventDefault();
        togglePreview(false);
        void openParcel(item.parcelId);
      });
      const actions = document.createElement('div');
      actions.className = 'inline-actions';
      actions.append(state, time, link);
      if (!item.read) {
        const mark = document.createElement('button');
        mark.type = 'button';
        mark.className = 'secondary';
        mark.textContent = 'Оқылған деп белгілеу';
        mark.addEventListener('click', () => void markRead(`/${item.id}/read`, mark));
        actions.append(mark);
      }
      row.append(heading, detail, actions);
      return row;
    }));
  }

  async function refresh(signal) {
    const showPreview = !preview.hidden;
    const showCenter = center;
    const visible = showPreview || showCenter;
    const target = showPreview ? previewList : list;
    const state = showPreview ? 'notificationPreviewState' : 'notificationState';
    const requestedPage = showPreview ? 0 : page;
    const stillVisible = () => showPreview ? !preview.hidden : center && page === requestedPage;
    if (visible && !target.childElementCount) note(state, 'Хабарландырулар жүктелуде…');
    try {
      const count = await send(`${path}/unread-count`, signal);
      if (signal.aborted) return;
      showCount(count.unreadCount);
      if (!visible || !stillVisible()) return;
      const result = await send(`${path}?page=${requestedPage}&size=${showPreview ? 5 : 20}`, signal);
      if (signal.aborted || !stillVisible()) return;
      render(target, result.items);
      note(state, result.items.length ? '' : 'Әзірге хабарландыру жоқ.');
      if (!showPreview) {
        $('notificationPager').hidden = page === 0 && !result.hasNext;
        $('notificationPage').textContent = `${page + 1}-бет`;
        $('notificationPrevious').disabled = page === 0;
        $('notificationNext').disabled = !result.hasNext;
      }
    } catch (error) {
      if (!signal.aborted && visible && stillVisible()) {
        note(state, error instanceof TypeError ? 'Хабарландырулар қызметіне қосылу мүмкін болмады.' : error.message, 'error');
      }
    }
  }

  async function markRead(suffix, button) {
    if (updating) return;
    const version = sessionVersion;
    const state = preview.hidden ? 'notificationAction' : 'notificationPreviewState';
    updating = true;
    button.disabled = readAll.disabled = true;
    note(state, '');
    let changed = false;
    try {
      await requests.change(async signal => {
        try {
          await send(path + suffix, signal, { method: 'PATCH' });
          changed = !signal.aborted;
        } catch (error) {
          if (!signal.aborted) {
            note(state, error instanceof TypeError ? 'Хабарландыруды жаңарту мүмкін болмады.' : error.message, 'error');
          }
        }
      });
      if (changed && version === sessionVersion) await requests.refresh();
    } finally {
      if (version === sessionVersion) {
        updating = false;
        button.disabled = false;
        readAll.disabled = unread === 0;
      }
    }
  }

  function closePreview() {
    if (preview.hidden) return;
    togglePreview(false);
    if (center) void requests.refresh();
  }

  bell.addEventListener('click', () => {
    const open = preview.hidden;
    if (open) {
      togglePreview(true);
      void requests.refresh();
    } else {
      closePreview();
    }
  });
  document.addEventListener('click', event => {
    if (!$('notificationControl').contains(event.target)) closePreview();
  });
  document.addEventListener('keydown', event => {
    if (event.key === 'Escape' && !preview.hidden) {
      closePreview();
      bell.focus();
    }
  });
  $('notificationPreviewAll').addEventListener('click', () => {
    togglePreview(false);
    if (center) void requests.refresh();
  });
  $('notificationRefresh').addEventListener('click', () => void requests.refresh());
  readAll.addEventListener('click', () => void markRead('/read-all', readAll));
  $('notificationPrevious').addEventListener('click', () => changePage(page - 1));
  $('notificationNext').addEventListener('click', () => changePage(page + 1));

  function changePage(next) {
    page = next;
    $('notificationPager').hidden = true;
    list.replaceChildren();
    delete list.dataset.items;
    void requests.refresh();
  }

  return {
    start() {
      $('notificationControl').hidden = false;
      void requests.start();
    },
    visit(view) {
      togglePreview(false);
      center = view === 'notifications';
      if (center) void requests.refresh();
    },
    stop() {
      ++sessionVersion;
      requests.stop();
      center = updating = false;
      page = 0;
      togglePreview(false);
      $('notificationControl').hidden = true;
      $('notificationPager').hidden = true;
      for (const target of [previewList, list]) {
        target.replaceChildren();
        delete target.dataset.items;
      }
      for (const state of ['notificationPreviewState', 'notificationState', 'notificationAction']) note(state, '');
      showCount(0);
    },
  };
}
