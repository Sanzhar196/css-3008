import { apiMessage, formatKzt, note, setBusy } from './parcels.js';

const $ = id => document.getElementById(id);
const path = '/api/v1/delivery-tariffs';

function readRoute(form) {
  const { originCountry, destinationCountry } = form.elements;
  return { originCountry: originCountry.value.trim(), destinationCountry: destinationCountry.value.trim() };
}

function payload(method, data) {
  return { method, headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(data) };
}

export function setupTariffs(api) {
  const quoteForm = $('quoteForm');
  const tariffForm = $('tariffForm');
  let session = new AbortController();
  let editingId;

  async function request(url, options, feedback, relevant = () => true) {
    const current = session;
    try {
      const { response, body } = await api(url, { ...options, signal: current.signal });
      if (current !== session || !relevant()) return null;
      if (response.ok) return body;
      note(feedback, apiMessage(response, body), 'error');
    } catch {
      if (current === session && relevant()) note(feedback, 'PostTrack қызметіне қосылу мүмкін болмады.', 'error');
    }
    return null;
  }

  function resetQuote() {
    $('quoteResult').hidden = true;
    $('quoteFields').replaceChildren();
    note('quoteFeedback', '');
  }

  let quoteRevision = 0;
  quoteForm.addEventListener('input', () => {
    quoteRevision++;
    resetQuote();
  });

  quoteForm.addEventListener('submit', async event => {
    event.preventDefault();
    resetQuote();
    const revision = ++quoteRevision;
    const done = setBusy(event.submitter, 'Есептелуде…');
    try {
      const result = await request(path + '/quote', payload('POST', {
        route: readRoute(quoteForm), weightKg: quoteForm.elements.weightKg.value,
      }), 'quoteFeedback', () => quoteRevision === revision);
      if (!result || quoteRevision !== revision) return;
      const rows = [
        ['Жеткізу құны', formatKzt(result.amount)],
        ['Тариф', result.tariffName],
        ['Маршрут', `${result.originCountry} → ${result.destinationCountry}`],
        ['Салмақ', `${result.weightKg} кг`],
        ['Бір килограмм бағасы', formatKzt(result.pricePerKg)],
        ['Ең төменгі төлем', formatKzt(result.minimumCharge)],
      ];
      $('quoteFields').replaceChildren(...rows.flatMap(([label, value]) => {
        const term = document.createElement('dt');
        const definition = document.createElement('dd');
        term.textContent = label;
        definition.textContent = value;
        return [term, definition];
      }));
      $('quoteResult').hidden = false;
    } finally {
      done();
    }
  });

  function edit(tariff) {
    editingId = tariff?.id;
    tariffForm.reset();
    $('tariffFormHeading').textContent = tariff ? 'Тарифті өңдеу' : 'Тариф қосу';
    $('cancelTariffEdit').hidden = !tariff;
    if (!tariff) return;
    for (const [field, value] of Object.entries({
      name: tariff.name, ...tariff.route, pricePerKg: tariff.pricePerKg, minimumCharge: tariff.minimumCharge,
    })) tariffForm.elements.namedItem(field).value = value;
    tariffForm.elements.active.checked = tariff.active;
  }

  async function load() {
    const tariffs = await request(path, {}, 'tariffFeedback');
    if (!tariffs) return;
    $('tariffList').replaceChildren(...tariffs.map(tariff => {
      const item = document.createElement('li');
      const button = document.createElement('button');
      const details = document.createElement('span');
      button.type = 'button';
      button.className = 'secondary parcel-item';
      button.textContent = tariff.name;
      details.textContent = `${tariff.route.originCountry} → ${tariff.route.destinationCountry} · ${formatKzt(tariff.pricePerKg)}/кг · ${tariff.active ? 'Белсенді' : 'Өшірілген'}`;
      button.append(details);
      button.addEventListener('click', () => {
        note('tariffFeedback', '');
        edit(tariff);
        tariffForm.elements.namedItem('name').focus();
      });
      item.append(button);
      return item;
    }));
    if (!tariffs.length) {
      const item = document.createElement('li');
      item.textContent = 'Тарифтер әлі енгізілмеген.';
      item.className = 'empty-state';
      $('tariffList').append(item);
    }
  }

  tariffForm.addEventListener('submit', async event => {
    event.preventDefault();
    const id = editingId;
    const { pricePerKg, minimumCharge, active } = tariffForm.elements;
    const done = setBusy(event.submitter, 'Сақталуда…');
    note('tariffFeedback', '');
    try {
      const saved = await request(id ? `${path}/${id}` : path, payload(id ? 'PUT' : 'POST', {
        name: tariffForm.elements.namedItem('name').value, route: readRoute(tariffForm),
        pricePerKg: pricePerKg.value, minimumCharge: minimumCharge.value, currency: 'KZT', active: active.checked,
      }), 'tariffFeedback');
      if (!saved) return;
      note('tariffFeedback', 'Тариф сақталды.');
      if (id === editingId) edit();
      await load();
    } finally {
      done();
    }
  });

  $('cancelTariffEdit').addEventListener('click', () => edit());

  return {
    visit(page) {
      if (page === 'tariffs') void load();
    },
    clear() {
      session.abort();
      session = new AbortController();
      quoteRevision++;
      quoteForm.reset();
      resetQuote();
      edit();
      $('tariffList').replaceChildren();
      note('tariffFeedback', '');
    },
  };
}
