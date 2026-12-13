import { apiMessage, note } from './parcels.js';
import { cameraScanner, normalizeTracking } from './camera-scanner.js';

const $ = id => document.getElementById(id);
const cameraStates = {
  starting: 'Камера қосылуда…',
  scanning: 'QR-кодты немесе штрихкодты камераға көрсетіңіз.',
  unsupported: 'Камерамен сканерлеу бұл браузерде қолжетімсіз. USB сканерін қолданыңыз немесе трек-нөмірді қолмен енгізіңіз.',
  denied: 'Камераға рұқсат берілмеді. USB сканерін қолданыңыз немесе трек-нөмірді қолмен енгізіңіз.',
  failed: 'Камерамен оқу мүмкін болмады. USB сканерін қолданыңыз немесе трек-нөмірді қолмен енгізіңіз.',
};

export function setupParcelScanning(api, openParcel) {
  const form = $('parcelScanForm');
  const field = $('scanTracking');
  let current;
  let result;
  const camera = cameraScanner($('scanVideo'), state => {
    $('startCamera').disabled = state === 'starting' || state === 'scanning';
    $('stopCamera').hidden = !$('startCamera').disabled;
    note('cameraFeedback', cameraStates[state]);
  }, tracking => {
    field.value = tracking;
    stopCamera();
    void lookup();
  });

  function stopCamera() {
    camera.stop();
    $('startCamera').disabled = false;
    $('stopCamera').hidden = true;
    note('cameraFeedback', '');
  }

  async function lookup() {
    const tracking = normalizeTracking(field.value);
    if (!tracking) {
      note('scanFeedback', 'PostTrack трек-нөмірін енгізіңіз.', 'error');
      field.select();
      return;
    }
    if (document.activeElement === field) field.select();
    if (result?.trackingNumber === tracking || current?.tracking === tracking) return;

    stopCamera();
    current?.controller.abort();
    const attempt = { tracking, controller: new AbortController() };
    current = attempt;
    result = undefined;
    $('openScannedParcel').hidden = true;
    note('scanFeedback', 'Жөнелтілім ізделуде…');
    try {
      const query = new URLSearchParams({ trackingNumber: tracking });
      const { response, body } = await api(`/api/v1/parcels/lookup?${query}`, {
        signal: attempt.controller.signal,
      });
      if (current !== attempt) return;
      if (!response.ok) {
        note('scanFeedback', apiMessage(response, body), 'error');
        return;
      }
      result = body;
      note('scanFeedback', `Жөнелтілім табылды · ${body.trackingNumber}`);
      $('openScannedParcel').hidden = false;
    } catch {
      if (current === attempt) note('scanFeedback', 'Қызметке қосылу мүмкін болмады.', 'error');
    } finally {
      if (current === attempt) current = undefined;
    }
  }

  form.addEventListener('submit', event => {
    event.preventDefault();
    void lookup();
  });
  field.addEventListener('input', () => {
    const tracking = normalizeTracking(field.value);
    if (current && current.tracking !== tracking) {
      current.controller.abort();
      current = undefined;
    }
    if (result && result.trackingNumber !== tracking) result = undefined;
    if (!result && !current) {
      $('openScannedParcel').hidden = true;
      note('scanFeedback', '');
    }
  });
  $('startCamera').addEventListener('click', () => void camera.start());
  $('stopCamera').addEventListener('click', stopCamera);
  $('openScannedParcel').addEventListener('click', () => {
    if (result) void openParcel(result.id);
  });

  return {
    clear() {
      stopCamera();
      current?.controller.abort();
      current = result = undefined;
      form.reset();
      $('openScannedParcel').hidden = true;
      note('scanFeedback', '');
    },
  };
}
