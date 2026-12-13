import { apiMessage, note, setBusy } from './parcels.js';
import { accountPayload, setupAuthForm } from './auth-form.js';

const form = document.getElementById('register');
setupAuthForm(form);

form.addEventListener('submit', async event => {
  event.preventDefault();
  const data = accountPayload(form, 'registrationResult');
  if (!data) return;
  const done = setBusy(event.submitter, 'Тіркелуде…');
  note('registrationResult', '');

  try {
    const response = await fetch('/api/v1/auth/register', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Correlation-Id': crypto.randomUUID(),
      },
      body: JSON.stringify(data),
    });
    const body = await response.json().catch(() => null);
    if (response.ok) {
      form.reset();
      note('registrationResult', 'Аккаунт ашылды. Электрондық поштаңызбен кіріңіз.');
    } else {
      note('registrationResult', apiMessage(response, body), 'error');
    }
  } catch {
    note('registrationResult', 'Тіркелу аяқталмады. Байланысты тексеріп, қайта көріңіз.', 'error');
  } finally {
    done();
  }
});
