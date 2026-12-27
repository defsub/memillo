// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Requests to the server.

export async function request(method, path, body, signal, more = {}) {
  const raw = body instanceof Blob;
  let r;
  try {
    r = await fetch('/api/' + path, {
      method, signal, ...more,
      headers: { 'X-Memillo': '1', ...(body !== undefined && !raw ? { 'Content-Type': 'application/json' } : {}) },
      body: body === undefined || raw ? body : JSON.stringify(body),
    });
    if (r.ok) return r.headers.get('Content-Type')?.startsWith('application/json') ? await r.json() : await r.blob();
  } catch (e) {
    if (e.name === 'AbortError') throw e;
    throw Object.assign(new Error("The server can't be reached."), { network: true });
  }
  let text = `The server answered ${r.status}.`;
  try {
    text = (await r.json()).error;
  } catch {}
  throw Object.assign(new Error(text), { status: r.status });
}

export const get = (path) => request('GET', path);
export const post = (path, body = {}) => request('POST', path, body);
export const del = (path) => request('DELETE', path);

// send is what the Store uses.
export const send = (path, body, signal) => request(body ? 'POST' : 'GET', path, body, signal);
