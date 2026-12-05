import { apiMessage, note } from './parcels.js';

export function setupWarehouseAddress(api) {
  const $ = id => document.getElementById(id);
  let request;
  let fullAddress = '';

  async function copy(value) {
    const current = request;
    try {
      await navigator.clipboard.writeText(value);
      if (current === request) note('warehouseCopyFeedback', 'Алмасу буферіне көшірілді.');
    } catch {
      if (current === request) note('warehouseCopyFeedback', 'Көшіру мүмкін болмады. Мәтінді қолмен таңдаңыз.', 'error');
    }
  }

  function row(label, value) {
    const term = document.createElement('dt');
    term.textContent = label;
    const definition = document.createElement('dd');
    const text = document.createElement('span');
    text.textContent = value;
    const button = document.createElement('button');
    button.type = 'button';
    button.className = 'secondary';
    button.textContent = 'Көшіру';
    button.setAttribute('aria-label', `${label}: көшіру`);
    button.addEventListener('click', () => copy(value));
    definition.append(text, button);
    return [term, definition];
  }

  function clear() {
    request?.abort();
    request = undefined;
    fullAddress = '';
    $('customerCodeFields').replaceChildren();
    $('warehouseAddressFields').replaceChildren();
    $('warehouseAddressDetails').hidden = $('warehouseInstructions').hidden = $('warehouseUnavailable').hidden = true;
    note('warehouseAddressFeedback', '');
    note('warehouseCopyFeedback', '');
  }

  async function load() {
    clear();
    const controller = new AbortController();
    request = controller;
    note('warehouseAddressFeedback', 'Мекенжай жүктелуде…');
    try {
      const { response, body } = await api('/api/v1/me/warehouse-address', { signal: controller.signal });
      if (request !== controller) return;
      if (!response.ok) {
        note('warehouseAddressFeedback', apiMessage(response, body), 'error');
        return;
      }
      note('warehouseAddressFeedback', '');
      $('customerCodeFields').replaceChildren(...row('Клиент коды', body.customerCode));
      const address = body.address;
      $('warehouseUnavailable').hidden = Boolean(address);
      if (!address) return;

      const fields = [
        ['Алушы', address.recipient],
        ['Ел коды', address.countryCode],
        ['Провинция', address.province],
        ['Қала', address.city],
        ['Толық көше мекенжайы', address.streetAddress],
        ['Пошта индексі', address.postalCode],
        ['Қойма телефоны', address.contactPhone],
      ];
      $('warehouseAddressFields').replaceChildren(...fields.flatMap(([label, value]) => row(label, value)));
      fullAddress = [address.recipient, address.streetAddress, `${address.city}, ${address.province}`,
        `${address.postalCode} ${address.countryCode}`, address.contactPhone].join('\n');
      $('warehouseAddressDetails').hidden = $('warehouseInstructions').hidden = false;
    } catch {
      if (request === controller) note('warehouseAddressFeedback', 'Мекенжайды жүктеу мүмкін болмады.', 'error');
    }
  }

  $('copyWarehouseAddress').addEventListener('click', () => copy(fullAddress));
  return { load, clear };
}
