// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import { del, get, post, request } from './api.js';
import { button, confirm, dialog, h, isoDay, plural, toast, when } from './ui.js';

export function settings(app) {
  const devices = h('div', { class: 'stack' }, 'Loading…');
  const draw = async () => {
    try {
      const list = await get('devices');
      devices.replaceChildren(...list.map((d) => h('div', { class: 'line' },
        h('span', { class: 'fill' }, d.name || 'Unnamed', ' ', h('span', { class: 'quiet' }, [d.kind === 'token' && 'API token', d.current ? 'this browser' : `used ${when(d.seen || d.created)}`].filter(Boolean).join(', '))),
        !d.current && button(d.kind === 'token' ? 'Delete' : 'Sign out', async () => {
          if (!await confirm('Sign out', `“${d.name}” won't be able to use your notes anymore.`, 'Sign out')) return;
          try {
            await del('devices/' + d.id);
          } catch (e) {
            toast(e.message);
          }
          draw();
        }))));
    } catch (e) {
      devices.textContent = e.message;
    }
  };
  draw();

  const report = h('div', { class: 'stack', 'aria-live': 'polite' });
  const file = h('input', { type: 'file', accept: '.zip,.jex,.tar,.tgz,.gz', hidden: true, onchange: async () => {
    const f = file.files[0];
    file.value = '';
    if (!f) return;
    choose.disabled = true;
    report.replaceChildren(h('p', {}, `Importing ${f.name}…`));
    try {
      report.replaceChildren(...describe(await request('POST', 'import', f)));
    } catch (e) {
      report.replaceChildren(h('p', { class: 'error' }, e.message));
    }
    choose.disabled = false;
  } });
  const choose = button('Choose a file', () => file.click());

  return h('div', { class: 'settings' }, h('h1', {}, 'Settings'),
    h('section', {}, h('h2', {}, 'Account'), h('p', {}, 'Signed in as ', h('b', {}, app.user.name), app.user.totp ? ', with two-factor sign-in.' : '.'), button('Sign out', () => app.signOut())),
    h('section', {}, h('h2', {}, 'Devices'), h('p', {}, 'A new device shows a code. Enter it here to sign that device in without typing your password on it.'),
      h('div', { class: 'line' }, button('Link a device', () => app.link(), { class: 'primary' }), button('New API token', () => newToken(draw))), devices),
    h('section', {}, h('h2', {}, 'Import'),
      h('p', {}, 'From Google Keep: get Keep from Google Takeout as a zip. From Joplin: export as JEX. Importing the same file again adds nothing twice.'), choose, file, report),
    h('section', {}, h('h2', {}, 'Export'), h('p', {}, 'All your notes, as Markdown files and as JSON, in a zip.'),
      button('Download', async (e) => {
        const b = e.currentTarget;
        b.disabled = true;
        try {
          const url = URL.createObjectURL(await get('export'));
          h('a', { href: url, download: `memillo-${isoDay(new Date())}.zip` }).click();
          setTimeout(() => URL.revokeObjectURL(url), 60000);
        } catch (e) {
          toast(e.message);
        }
        b.disabled = false;
      })),
    h('section', {}, h('h2', {}, 'Keys'), h('p', {}, h('kbd', {}, '/'), ' search, ', h('kbd', {}, 'n'), ' new note, ', h('kbd', {}, 'l'), ' new list, ', h('kbd', {}, 'Esc'), ' back')));
}

function describe(r) {
  const from = r.source === 'keep' ? 'Google Keep' : 'Joplin';
  const list = (title, items) => items.length > 0 && h('details', {}, h('summary', {}, title), h('ul', {}, items.map((i) => h('li', {}, i))));
  return [
    h('p', {}, `${plural(r.added, 'note')} from ${from} added.`, r.skipped ? ` ${plural(r.skipped, 'was', 'were')} imported before.` : ''),
    list(`${plural(r.pictures.length, 'note has', 'notes have')} pictures or files, which weren't imported`, r.pictures),
    list(`${plural(r.failed.length, 'note')} couldn't be imported`, r.failed.map((f) => `${f.name || 'Untitled'}: ${f.error}`)),
  ].filter(Boolean);
}

function newToken(done) {
  dialog('New API token', (close) => {
    const box = h('form', { onsubmit: async (e) => {
      e.preventDefault();
      try {
        const { token } = await post('devices', { name: e.target.name.value.trim() });
        box.replaceChildren(h('p', {}, 'For scripts. It can read and change all your notes, and is shown only now:'), h('code', { class: 'token' }, token),
          h('footer', {}, button('Copy', () => navigator.clipboard?.writeText(token).then(() => toast('Copied.'))), button('Done', () => close(), { class: 'primary' })));
        done();
      } catch (e) {
        toast(e.message);
      }
    } }, h('label', {}, 'What is it for?', h('input', { name: 'name', required: true, maxlength: 100, autofocus: true, autocomplete: 'off' })),
    h('footer', {}, h('button', { class: 'primary' }, 'Make it')));
    return box;
  });
}
