import { setupFacilityManagement } from './facility-management.js';
import { setupParcelDetail } from './parcel-detail.js';
import { setupParcelList } from './parcel-list.js';
import { apiMessage, note } from './ui.js';

export function setupParcelWorkspace(api, labels) {
  let session;
  const getSession = () => session;
  const facilities = setupFacilityManagement(request);
  const list = setupParcelList(request, getSession, () => detail.close());
  const detail = setupParcelDetail(request, getSession, labels, facilities, list);

  async function request(url, { isCurrent = () => true, ...options } = {}, feedback = 'parcelFeedback',
    read = (_, body) => body) {
    const current = session;
    if (!current) return null;
    try {
      const { response, body } = await api(url, { ...options, signal: current.controller.signal });
      if (current.controller.signal.aborted || !isCurrent()) return null;
      if (!response.ok) {
        note(feedback, apiMessage(response, body), 'error');
        return null;
      }
      return read(response, body);
    } catch {
      if (!current.controller.signal.aborted && isCurrent()) note(feedback, 'PostTrack қызметіне қосылу мүмкін болмады.', 'error');
      return null;
    }
  }
  function stop() {
    session?.controller.abort();
    session = undefined;
    list.reset();
    detail.reset();
    facilities.reset();
  }

  function start(role) {
    stop();
    session = { role, controller: new AbortController() };
    list.start(role);
    facilities.start(role);
  }

  function show(route) {
    list.show(route);
    detail.show(route.parcelId);
  }

  return { start, stop, show, close: detail.close };
}
