export const $ = id => document.getElementById(id);

export function note(id, message, tone = 'info') {
  const element = $(id);
  element.textContent = message;
  element.dataset.tone = tone;
  element.hidden = !message;
}

const knownErrors = {
  'invalid PostTrack tracking number': 'PostTrack трек-нөмірін дұрыс енгізіңіз.',
  'parcel not found': 'Жөнелтілім табылмады.',
  'no active tariff for route': 'Бұл маршрут үшін белсенді тариф жоқ.',
  'an active tariff already exists for route': 'Бұл маршрут үшін белсенді тариф бар.',
  'delivery price already finalized for another route': 'Жеткізу құны басқа маршрут үшін бекітілген.',
  'delivery price requires a weighed parcel that has not been cancelled': 'Құнды бекіту үшін жөнелтілімнің салмағы сақталуы және жөнелтілім белсенді болуы керек.',
  'invalid customer code': 'Клиент кодын PT- және 10 сан пішімінде енгізіңіз.',
  'client not found': 'Осы кодпен белсенді клиент табылмады.',
  'warehouse address requires a warehouse': 'Мекенжай деректерін қоймаға ғана қосуға болады.',
  'default Chinese warehouse needs a complete address': 'Белсенді Қытай қоймасының барлық мекенжай дерегін толтырыңыз. Пошта индексі 6 саннан тұрады.',
  'email is not available': 'Бұл электрондық пошта тіркелген.',
  'invalid credentials': 'Электрондық пошта немесе құпиясөз қате.',
  'password confirmation does not match': 'Құпиясөздер сәйкес келмейді.',
  'password must not exceed 72 UTF-8 bytes': 'Құпиясөз UTF-8 бойынша 72 байттан аспауы керек.',
  'password must contain at least 12 characters': 'Құпиясөз кемінде 12 таңбадан тұруы керек.',
  'password needs uppercase, lowercase, a digit and a special character': 'Құпиясөзге бас әріп, кіші әріп, сан және арнайы таңба енгізіңіз.',
  'phone must be a Kazakhstan number': 'Қазақстан нөмірін +7 пішімінде енгізіңіз.',
  'marketplace tracking number is already registered': 'Бұл маркетплейс трек-нөмірі бұрын тіркелген.',
  'client must exist and be active': 'Белсенді клиент табылмады.',
  'facility code is already registered': 'Бұл нысан коды бұрын тіркелген.',
  'facility must exist and be active': 'Белсенді нысанды таңдаңыз.',
  'facility must be a warehouse': 'Қойма түріндегі нысанды таңдаңыз.',
  'destination facility must be a pickup point': 'Межелі нысан алу пункті болуы керек.',
  'an assigned destination pickup point is required': 'Алдымен межелі алу пунктін белгілеңіз.',
  'arrival at a pickup point must use the assigned destination pickup point': 'Жөнелтілімге белгіленген алу пунктін таңдаңыз.',
  'the parcel must be at its assigned pickup point before delivery': 'Тапсырар алдында жөнелтілім белгіленген алу пунктіне жетуі керек.',
  'closed parcel details cannot be changed': 'Жабылған жөнелтілімнің деректерін өзгерту мүмкін емес.',
};
const statusErrors = {
  400: 'Енгізілген деректерді тексеріңіз.',
  401: 'Кіру деректерін тексеріңіз немесе аккаунтқа қайта кіріңіз.',
  403: 'Бұл әрекетке рұқсатыңыз жоқ.',
  404: 'Сұралған жазба табылмады.',
  409: 'Сұрау жазбаның ағымдағы күйіне сәйкес келмейді.',
  429: 'Кіру әрекеттері тым көп. Біраз уақыттан кейін қайта көріңіз.',
  503: 'Қызмет уақытша қолжетімсіз.',
};

export function apiMessage(response, body) {
  const message = knownErrors[body?.message]
    ?? (body?.code === 'INVALID_TRANSITION' ? 'Бұл мәртебеге ауысуға рұқсат жоқ.' : statusErrors[response.status])
    ?? 'Сұрауды орындау мүмкін болмады.';
  return `${message} (HTTP ${response.status})${body?.correlationId ? ` · Сұрау ID: ${body.correlationId}` : ''}`;
}

export function setBusy(button, label) {
  if (!button) return () => {};
  const original = button.textContent;
  button.disabled = true;
  button.textContent = label;
  return () => {
    button.textContent = original;
    button.disabled = false;
  };
}

const kzt = new Intl.NumberFormat('kk-KZ', { style: 'currency', currency: 'KZT',
  minimumFractionDigits: 2, maximumFractionDigits: 2 });
export const formatKzt = amount => kzt.format(String(amount));

const dateTime = new Intl.DateTimeFormat('kk-KZ', {
  day: '2-digit', month: '2-digit', year: 'numeric', hour: '2-digit', minute: '2-digit',
});
export const formatDateTime = value => dateTime.format(new Date(value));
