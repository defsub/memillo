# API

JSON under `/api`. Except for `health`, `code` and `token`, requests need `Authorization: Bearer <token>`,
or the web page's cookie with an `X-Memillo` header, which other sites can't send.
Times are milliseconds since 1970. Errors are `{"error": "..."}` with a fitting status; 401 means sign in again.
Unknown fields are ignored. A request may have 32 MB, an import 4 GB. 503 means the server is stopping: try again.

`tools/demo.sh` runs a server to try this on.

## Signing in

| Endpoint | Does |
|---|---|
| `POST /api/token` `{user, password, passcode, device}` | `{token}`; or `{passcode: true}` if a two-factor code is needed |
| the same with `cookie: true` | sets the token as a cookie that scripts can't read, instead of returning it |
| `POST /api/code` `{device}` | `{code, secret, expires_in, interval}`: show the code, keep the secret |
| `POST /api/token` `{secret}` | `{pending: true}` until the code is approved, then `{token}`, once |
| `GET /api/link/{code}` | `{device}`: what is about to be approved |
| `POST /api/link/{code}` | approves it |
| `DELETE /api/token` | signs this device out |
| `GET /api/me` | the user |
| `GET /api/devices`, `DELETE /api/devices/{id}` | signed-in devices and API tokens; sign one out |
| `POST /api/devices` `{name}` | `{token}`: a personal API token, shown once. It can't use the `link` and `devices` endpoints |

After 10 wrong passwords for a name or from an address, sign-in waits 15 minutes. Signed-in devices go on.

## Sync

For the apps; see [sync.md](sync.md).

| Endpoint | Does |
|---|---|
| `POST /api/sync` `{epoch, after, changes}` | applies changes; `{results, …}` with what changed after `after` |
| `GET /api/sync?epoch=&after=&wait=` | what changed; if nothing, waits up to `wait` seconds, 50 at most |

What changed: `epoch`, `rev`, `reset`, `notes`, `items`, `sections`, `members`, `labels`, `reminders`, `gone`.

## Notes

For scripts and the web. Each request is applied as a whole or not at all.

| Endpoint | Does |
|---|---|
| `GET /api/notes?archived=true&trashed=true&label=<id>` | notes with their items; by default neither archived nor in the trash |
| `POST /api/notes` `{title, body, kind, items, pinned, color, archived, labels}` | makes one; with `items` it's a list |
| `GET /api/notes/{id}` | one note |
| `PATCH /api/notes/{id}` | any of those fields, and `trashed`. Send `base` with a `body`, or it replaces what others wrote |
| `DELETE /api/notes/{id}` | to the trash; `?forever=true` deletes for good |
| `POST /api/notes/{id}/items` `{text, checked, section, due, …}` or `{items: ["Milk", {text: "Eggs"}]}` | adds at the end |
| `PATCH /api/items/{id}`, `DELETE /api/items/{id}` | one item |
| `GET /api/notes/{id}/versions` | earlier texts, the newest first |
| `PUT /api/notes/{id}/members/{user}`, `DELETE …` | share by user name, stop sharing, or leave |
| `GET /api/labels` | labels. In `labels` above: `{"<id>": true}` adds, `false` takes off |
| `GET /api/search?q=` | notes with all the words, or words starting with them |

## Moving in and out

| Endpoint | Does |
|---|---|
| `POST /api/import`, the file as the body | adds the notes in a Takeout zip or a JEX file; `{source, added, skipped, pictures, failed}` |
| `GET /api/export` | a zip with a Markdown file for each note, and `memillo.json` with every row |

Colors are names, such as `teal`; an app shows one it doesn't know as none.
