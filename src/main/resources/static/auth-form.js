import { note } from './parcels.js';

const checks = [
  value => [...value].length >= 12,
  value => /\p{Lu}/u.test(value),
  value => /\p{Ll}/u.test(value),
  value => /\p{Nd}/u.test(value),
  value => /[\p{P}\p{S}]/u.test(value),
];
const byteCount = value => new TextEncoder().encode(value).length;

export function setupAuthForm(form) {
  form.addEventListener('invalid', event => {
    const field = event.target;
    if (field.validity.valueMissing) field.setCustomValidity('Осы өрісті толтырыңыз.');
    else if (field.validity.typeMismatch) field.setCustomValidity('Электрондық пошта пішімін тексеріңіз.');
    else if (field.validity.patternMismatch) field.setCustomValidity('Қазақстан нөмірін +7 пішімінде енгізіңіз.');
  }, true);
  form.addEventListener('input', event => event.target.setCustomValidity(''));

  for (const button of form.querySelectorAll('[data-password-toggle]')) {
    const field = document.getElementById(button.getAttribute('aria-controls'));
    const label = button.dataset.passwordToggle;
    function show(revealed) {
      field.type = revealed ? 'text' : 'password';
      button.setAttribute('aria-pressed', String(revealed));
      button.textContent = revealed ? 'Жасыру' : 'Көрсету';
      button.setAttribute('aria-label', `${label} — ${revealed ? 'жасыру' : 'көрсету'}`);
    }
    button.addEventListener('click', () => show(field.type === 'password'));
    form.addEventListener('reset', () => show(false));
    show(false);
  }

  const password = form.querySelector('[data-account-field="password"]');
  const confirmation = form.querySelector('[data-account-field="confirmPassword"]');
  const meter = form.querySelector('meter');
  if (!password || !confirmation) return;
  function update() {
    confirmation.setCustomValidity('');
    const values = checks.map(check => check(password.value));
    const count = values.filter(Boolean).length;
    const withinLimit = byteCount(password.value) <= 72;
    if (meter) meter.value = withinLimit ? count : 0;
    const strength = form.querySelector('[data-strength]');
    if (strength) {
      strength.textContent = !withinLimit ? '72 байттан асты'
        : ['', 'Әлсіз', 'Әлсіз', 'Орташа', 'Орташа', 'Күшті'][count];
    }
    form.querySelectorAll('[data-password-check]').forEach((item, index) => {
      item.dataset.met = String(index === checks.length ? withinLimit && password.value !== '' : values[index]);
      item.querySelector('[aria-hidden]').textContent = item.dataset.met === 'true' ? '✓' : '○';
    });
    const match = form.querySelector('[data-confirmation]');
    if (match) match.textContent = confirmation.value && password.value !== confirmation.value
      ? 'Құпиясөздер сәйкес келмейді.' : '';
  }
  password.addEventListener('input', update);
  confirmation.addEventListener('input', update);
  form.addEventListener('reset', () => queueMicrotask(update));
  update();
}

export function accountPayload(form, feedback) {
  const data = Object.fromEntries([...form.querySelectorAll('[data-account-field]')]
    .map(field => [field.dataset.accountField, field.value]));
  if (!/^\+7[67][0-9]{9}$/.test(data.phone.trim().replace(/[ ()-]/g, '').replace(/^[78](?=[67][0-9]{9}$)/, '+7'))) {
    note(feedback, 'Қазақстан нөмірін +7 пішімінде енгізіңіз.', 'error');
    form.querySelector('[data-account-field="phone"]').focus();
    return null;
  }
  if (byteCount(data.password) > 72 || !checks.every(check => check(data.password))) {
    note(feedback, 'Құпиясөз талаптарын тексеріңіз. UTF-8 бойынша 72 байттан аспауы керек.', 'error');
    form.querySelector('[data-account-field="password"]').focus();
    return null;
  }
  if (data.password !== data.confirmPassword) {
    note(feedback, 'Құпиясөздер сәйкес келмейді.', 'error');
    form.querySelector('[data-account-field="confirmPassword"]').focus();
    return null;
  }
  return data;
}
