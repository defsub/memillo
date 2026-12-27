-- Times are milliseconds since 1970. In "deleted", "removed" and "trashed", 0 means no.
-- "rev" is the value of meta.rev when the row last changed; see docs/design/sync.md.

CREATE TABLE meta (
    one     INTEGER PRIMARY KEY CHECK (one = 1),
    rev     INTEGER NOT NULL,
    horizon INTEGER NOT NULL, -- the newest rev among purged deletions
    epoch   TEXT    NOT NULL  -- identifies this copy of the database
);

CREATE TABLE user (
    id        TEXT PRIMARY KEY,
    name      TEXT NOT NULL UNIQUE COLLATE NOCASE,
    password  TEXT NOT NULL,
    totp      TEXT NOT NULL DEFAULT '',
    totp_step INTEGER NOT NULL DEFAULT 0, -- the last one used, so a code works once
    created   INTEGER NOT NULL
);

CREATE TABLE device (
    id      TEXT PRIMARY KEY,
    user    TEXT NOT NULL REFERENCES user (id),
    name    TEXT NOT NULL,
    kind    TEXT NOT NULL CHECK (kind IN ('device', 'token')),
    hash    BLOB NOT NULL UNIQUE,
    created INTEGER NOT NULL,
    seen    INTEGER NOT NULL
);
CREATE INDEX device_user ON device (user);

CREATE TABLE code (
    code    TEXT PRIMARY KEY,
    hash    BLOB NOT NULL UNIQUE,
    device  TEXT NOT NULL,
    user    TEXT REFERENCES user (id), -- set when approved
    expires INTEGER NOT NULL
);

CREATE TABLE note (
    n       INTEGER PRIMARY KEY, -- the search table's rowid
    id      TEXT NOT NULL UNIQUE,
    owner   TEXT NOT NULL REFERENCES user (id),
    kind    TEXT NOT NULL CHECK (kind IN ('text', 'list')),
    title   TEXT NOT NULL,
    body    TEXT NOT NULL,
    created INTEGER NOT NULL,
    changed INTEGER NOT NULL,
    trashed INTEGER NOT NULL DEFAULT 0,
    deleted INTEGER NOT NULL DEFAULT 0,
    copy_of TEXT NOT NULL DEFAULT '',
    rev     INTEGER NOT NULL
);

CREATE TABLE section (
    id       TEXT PRIMARY KEY,
    note     TEXT NOT NULL REFERENCES note (id),
    name     TEXT NOT NULL,
    position TEXT NOT NULL,
    deleted  INTEGER NOT NULL DEFAULT 0,
    rev      INTEGER NOT NULL
);
CREATE INDEX section_note ON section (note);

CREATE TABLE item (
    id       TEXT PRIMARY KEY,
    note     TEXT NOT NULL REFERENCES note (id),
    parent   TEXT NOT NULL,
    section  TEXT NOT NULL,
    text     TEXT NOT NULL,
    checked  INTEGER NOT NULL,
    position TEXT NOT NULL,
    due      TEXT NOT NULL, -- YYYY-MM-DD
    created  INTEGER NOT NULL,
    deleted  INTEGER NOT NULL DEFAULT 0,
    rev      INTEGER NOT NULL
);
CREATE INDEX item_note ON item (note);

-- One per person who has the note, the owner too; holds what is that person's own.
CREATE TABLE member (
    note     TEXT NOT NULL REFERENCES note (id),
    user     TEXT NOT NULL REFERENCES user (id),
    pinned   INTEGER NOT NULL DEFAULT 0,
    color    TEXT NOT NULL DEFAULT '',
    archived INTEGER NOT NULL DEFAULT 0,
    since    INTEGER NOT NULL, -- the rev at which they were given the note
    removed  INTEGER NOT NULL DEFAULT 0,
    rev      INTEGER NOT NULL,
    PRIMARY KEY (note, user)
) WITHOUT ROWID;
CREATE INDEX member_user ON member (user);

CREATE TABLE label (
    id      TEXT PRIMARY KEY,
    user    TEXT NOT NULL REFERENCES user (id),
    name    TEXT NOT NULL,
    into_id TEXT NOT NULL DEFAULT '', -- when deleted for having another's name: that one
    deleted INTEGER NOT NULL DEFAULT 0,
    rev     INTEGER NOT NULL
);
CREATE INDEX label_user ON label (user);

CREATE TABLE note_label (
    note  TEXT NOT NULL REFERENCES note (id),
    label TEXT NOT NULL REFERENCES label (id),
    PRIMARY KEY (note, label)
) WITHOUT ROWID;
CREATE INDEX note_label_label ON note_label (label);

CREATE TABLE reminder (
    id      TEXT PRIMARY KEY,
    user    TEXT NOT NULL REFERENCES user (id),
    note    TEXT NOT NULL REFERENCES note (id),
    item    TEXT NOT NULL,
    time    INTEGER NOT NULL,
    done    INTEGER NOT NULL,
    deleted INTEGER NOT NULL DEFAULT 0,
    rev     INTEGER NOT NULL
);
CREATE INDEX reminder_user ON reminder (user);
CREATE INDEX reminder_note ON reminder (note);

CREATE TABLE note_version (
    n     INTEGER PRIMARY KEY,
    note  TEXT NOT NULL REFERENCES note (id),
    title TEXT NOT NULL,
    body  TEXT NOT NULL,
    user  TEXT NOT NULL, -- whose edit replaced it
    time  INTEGER NOT NULL
);
CREATE INDEX note_version_note ON note_version (note);

-- Changes already applied, with what was answered.
CREATE TABLE change_seen (
    user   TEXT NOT NULL,
    id     TEXT NOT NULL,
    status TEXT NOT NULL,
    error  TEXT NOT NULL,
    copy   TEXT NOT NULL,
    time   INTEGER NOT NULL,
    PRIMARY KEY (user, id)
) WITHOUT ROWID;

CREATE VIRTUAL TABLE search USING fts5 (title, body, items, tokenize = 'unicode61 remove_diacritics 2');
