import { apiMessage, localizeAuthValidation, note, setBusy, validatePassword } from './parcels.js';

const form = document.getElementById('register');
const username = document.getElementById('newUsername');
const password = document.getElementById('newPassword');
localizeAuthValidation(form);

form.addEventListener('submit', async event => {
  event.preventDefault();
  if (!validatePassword(password, 'registrationResult')) return;
  const done = setBusy(event.submitter, 'Тіркелуде…');
  note('registrationResult', '');

  try {
    const response = await fetch('/api/v1/auth/register', {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        'X-Correlation-Id': crypto.randomUUID(),
      },
      body: JSON.stringify({ username: username.value, password: password.value }),
    });
    const body = await response.json().catch(() => null);
    if (response.ok) {
      form.reset();
      note('registrationResult', 'Аккаунт ашылды. Жаңа пайдаланушы атыңызбен кіріңіз.');
    } else {
      note('registrationResult', apiMessage(response, body), 'error');
    }
  } catch {
    note('registrationResult', 'Тіркелу аяқталмады. Байланысты тексеріп, қайта көріңіз.', 'error');
  } finally {
    done();
  }
});
