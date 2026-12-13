export function normalizeTracking(value) {
  const tracking = value.trim();
  return /^[Pp][Tt]-[0-9A-Fa-f]{32}$/.test(tracking) ? tracking.toUpperCase() : null;
}

export function cameraScanner(video, report, scanned, {
  Detector = globalThis.BarcodeDetector,
  media = globalThis.navigator?.mediaDevices,
  schedule = setTimeout,
  cancel = clearTimeout,
} = {}) {
  let stream;
  let timer;
  let run = 0;

  function stop() {
    run++;
    if (timer !== undefined) cancel(timer);
    timer = undefined;
    stream?.getTracks().forEach(track => track.stop());
    stream = undefined;
    video.srcObject = null;
    video.hidden = true;
  }

  async function start() {
    stop();
    const current = run;
    report('starting');
    try {
      const formats = Detector && media?.getUserMedia
        ? (await Detector.getSupportedFormats()).filter(format => ['qr_code', 'code_128'].includes(format))
        : [];
      if (current !== run) return;
      if (!formats.length) {
        report('unsupported');
        return;
      }

      const detector = new Detector({ formats });
      const opened = await media.getUserMedia({ video: { facingMode: { ideal: 'environment' } }, audio: false });
      if (current !== run) {
        opened.getTracks().forEach(track => track.stop());
        return;
      }
      stream = opened;
      video.srcObject = stream;
      video.hidden = false;
      await video.play();
      if (current !== run) return;
      report('scanning');

      async function detect() {
        if (current !== run) return;
        try {
          const codes = video.readyState >= 2 ? await detector.detect(video) : [];
          if (current !== run) return;
          for (const code of codes) {
            const tracking = normalizeTracking(code.rawValue);
            if (tracking) {
              stop();
              scanned(tracking);
              return;
            }
          }
          timer = schedule(detect, 150);
        } catch {
          if (current !== run) return;
          stop();
          report('failed');
        }
      }
      timer = schedule(detect, 0);
    } catch (error) {
      if (current !== run) return;
      stop();
      report(['NotAllowedError', 'PermissionDeniedError'].includes(error.name) ? 'denied' : 'failed');
    }
  }

  return { start, stop };
}
