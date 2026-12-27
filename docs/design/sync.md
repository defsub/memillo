# Sync

Every app keeps a full copy and works offline. All writes, also a script's, go through
`server/internal/syncer`. `server/internal/api/rules_test.go` tests each rule here by itself, and
`random_test.go` all of them together: change a rule, its test and the code at once. The apps' side is in the core's
`sync/Sync.kt` and the web's `store.js`.

## Revs

- The database has one counter, `rev`. Each transaction that changes something takes the next, and gives it
  to every row it changes. There's one connection for writing, so revs become visible in order.
- An app remembers the `rev` and `epoch` of the last answer, and asks for what changed after that.
- The `epoch` identifies this copy of the database. A backup has none, and gets a new one when a server
  opens it, or an app that has seen revs from after the backup would miss changes.
- `reset: true` means the answer is everything: replace all rows, but keep unsent changes. It comes when the
  epoch differs, the rev is 0 or not yet reached, or deletions since then are already forgotten.
- A row is always sent whole, as it is now.

## Changes

```json
{"id": "<uuid>", "type": "note", "row": "<uuid>", "time": 1798345279324,
 "base": "milk\neggs", "set": {"body": "milk\neggs\nbread"}}
```

- `id` is new for each change. The server never applies the same one twice; it repeats its first answer. So
  after a lost answer, send again.
- `set` has only the fields that changed. A row is made by the first change to name it; that one needs
  `kind` for a note, `note` for an item, `note` and `name` for a section, `name` for a label, and `note` and
  `time` for a reminder.
- `base`, with a `body`, is the text the edit began from. See below.
- Changes are applied in order, in one transaction. One that's refused doesn't stop the others.

| Status | Means |
|---|---|
| `ok` | Applied |
| `gone` | The row was deleted, or isn't shared with this user any more |
| `denied` | Only the owner may |
| `invalid` | Never possible; `error` says why |

None is ever sent again. With `copy`, the text couldn't be merged and is in that new note.

## What an app does

1. Write an edit to its own database and to its queue, in one transaction. Show the server's rows with the
   queue's changes on top.
2. While typing, keep one change per note: replace its `body` and leave its `base`. **Once a change may have
   been sent, leave it alone**: the next edit is a new change, whose `base` is the `body` of the last.
3. `POST /api/sync` with up to 1000 changes, and less than 32 MB: ours stop at 500, or 5 million characters. Take an
   answer only if it has a result for each. When the answer is in, take those off the queue and store its
   rows, in one transaction.
4. For each id in `gone`, drop the note and everything in it.
5. While open, wait with `GET /api/sync?epoch=…&after=…&wait=50`.

## When edits meet

| Case | Result |
|---|---|
| Different fields, or different items | Both kept |
| The same small field | The last to reach the server wins |
| A note's text | Merged by line, against `base`. Neighboring lines don't conflict; if both added at the same place, both stay |
| The same lines of text | The server's stays; the other becomes a note, "… (conflict copy)", that only its author has |
| Text for a note that's gone | Becomes a note, "… (kept copy)", for its author |
| Text edited before the server was restored from a backup, and different there | Becomes a conflict copy: what's missing on the server wasn't taken out |
| A `body` without `base` | Replaces the text; the earlier one is always kept as a version |
| An item deleted here, edited there | Stays deleted, unless a change says `deleted: false` |
| A note in the trash, edited | The edit is kept, and it stays in the trash |
| An item under one that's already under another | Moved to the top level; so are the items under a deleted one |
| The same label made twice | The one that was there first stays; the other is deleted, with `into` naming it |

## Sharing

- Each person with a note has a `member` row with what is their own: pin, color, archived, labels.
- Someone given a note gets all of its rows, however old: `member.since` is newer than their rev.
- Only the owner may share, trash or delete. The others can leave.

## Forgetting

Each day: notes 30 days in the trash are deleted for good; deletions older than 90 days are forgotten, and
`meta.horizon` moves up to them. Deleted items are sent with their text until then, so that lists can suggest
from them. A note keeps 100 versions, one for each 10 minutes of one person's typing.

## Positions

Strings of `0`–`9` and `a`–`z`, not ending in `0`, compared as bytes; equal ones are ordered by id.
`testdata/sync/position.json` has cases for the tests of the server, the web and the core.
