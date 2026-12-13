export function jsonRequest(method, data, headers) {
  return {
    method,
    headers: { 'Content-Type': 'application/json', ...headers },
    body: JSON.stringify(data),
  };
}

export function createApiSession(onExpired, send = fetch) {
  let current;

  async function request(url, { png = false, authenticated = true, ...options } = {}) {
    const session = authenticated ? current : undefined;
    const id = crypto.randomUUID();
    const headers = { 'X-Correlation-Id': id, ...options.headers };
    if (session) headers.Authorization = `Bearer ${session.token}`;
    const response = await send(url, { ...options, headers });
    const body = png && response.ok ? await response.blob() : await response.json().catch(() => null);

    if (response.status === 401 && session && session === current) {
      current = undefined;
      onExpired();
    }
    return { response, body, id };
  }

  return {
    start(token) { current = { token }; },
    clear() { current = undefined; },
    current: () => current,
    request,
  };
}
