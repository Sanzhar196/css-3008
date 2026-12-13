import { apiMessage, note } from './parcels.js';

const $ = id => document.getElementById(id);

export function setupParcelLabels(api) {
  const qr = $('parcelQr');
  const barcode = $('parcelBarcode');
  const print = $('parcelPrint');
  let generation;
  let tracking;

  function clearPrint() {
    document.body.classList.remove('printing-parcel');
    print.hidden = true;
    print.removeAttribute('src');
  }

  function clear() {
    generation?.abort();
    generation = undefined;
    tracking = undefined;
    for (const image of [qr, barcode]) {
      const url = image.getAttribute('src');
      if (url) URL.revokeObjectURL(url);
      image.removeAttribute('src');
    }
    for (const id of ['downloadQr', 'downloadBarcode']) $(id).removeAttribute('href');
    $('parcelLabel').hidden = $('parcelLabelImages').hidden = $('parcelLabelActions').hidden = true;
    $('parcelLabelTracking').textContent = '';
    note('parcelLabelFeedback', '');
    clearPrint();
  }

  async function show(parcel, staff) {
    if (tracking === parcel.trackingNumber) return;
    clear();
    const current = new AbortController();
    generation = current;
    tracking = parcel.trackingNumber;
    $('parcelLabel').hidden = false;
    $('parcelLabelTracking').textContent = tracking;
    note('parcelLabelFeedback', 'Кодтар жүктелуде…');

    try {
      const results = await Promise.all(['qr', 'barcode'].map(format =>
        api(`/api/v1/parcels/${parcel.id}/label/${format}`, { png: true, signal: current.signal })));
      if (generation !== current) return;
      const failure = results.find(item => !item.response.ok);
      if (failure) {
        note('parcelLabelFeedback', apiMessage(failure.response, failure.body), 'error');
        return;
      }
      for (const [index, image, id, suffix] of [[0, qr, 'downloadQr', 'qr'], [1, barcode, 'downloadBarcode', 'barcode']]) {
        image.src = URL.createObjectURL(results[index].body);
        $(id).href = image.src;
        $(id).download = `${tracking}-${suffix}.png`;
      }
      await Promise.all([qr.decode(), barcode.decode()]);
      if (generation !== current) return;
      note('parcelLabelFeedback', '');
      $('parcelLabelImages').hidden = false;
      $('parcelLabelActions').hidden = !staff;
    } catch {
      if (generation === current) note('parcelLabelFeedback', 'Кодтарды жүктеу мүмкін болмады.', 'error');
    }
  }

  $('copyParcelTracking').addEventListener('click', async () => {
    const current = generation;
    try {
      await navigator.clipboard.writeText(tracking);
      if (generation === current) note('parcelLabelFeedback', 'Трек-нөмір көшірілді.');
    } catch {
      if (generation === current) note('parcelLabelFeedback', 'Көшіру мүмкін болмады. Трек-нөмірді қолмен көшіріңіз.', 'error');
    }
  });

  function labelCanvas() {
    const canvas = document.createElement('canvas');
    canvas.width = 1200;
    canvas.height = 740;
    const context = canvas.getContext('2d');
    context.fillStyle = 'white';
    context.fillRect(0, 0, canvas.width, canvas.height);
    context.fillStyle = 'black';
    context.textAlign = 'center';
    context.font = 'bold 54px sans-serif';
    context.fillText('PostTrack', 600, 70);
    context.imageSmoothingEnabled = false;
    context.drawImage(qr, 440, 90);
    context.drawImage(barcode, 40, 430);
    context.font = 'bold 33px monospace';
    context.fillText(tracking, 600, 705);
    return canvas;
  }

  $('downloadParcelLabel').addEventListener('click', () => {
    const name = tracking;
    labelCanvas().toBlob(blob => {
      if (!blob || tracking !== name) return;
      const url = URL.createObjectURL(blob);
      const link = document.createElement('a');
      link.href = url;
      link.download = `${name}-label.png`;
      link.click();
      setTimeout(() => URL.revokeObjectURL(url), 1000);
    }, 'image/png');
  });

  window.addEventListener('afterprint', clearPrint);
  $('printParcelLabel').addEventListener('click', async () => {
    const current = generation;
    try {
      print.src = labelCanvas().toDataURL('image/png');
      await print.decode();
      if (generation !== current) return;
      print.hidden = false;
      document.body.classList.add('printing-parcel');
      window.print();
    } catch {
      if (generation === current) {
        clearPrint();
        note('parcelLabelFeedback', 'Басып шығару мүмкін болмады. Жапсырманы PNG ретінде жүктеп алыңыз.', 'error');
      }
    }
  });

  return { show, clear };
}
