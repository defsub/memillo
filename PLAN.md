# Memillo: plan

Shopping lists, notes and to-dos on your own server: a Go server with SQLite and a built-in web UI, and
native apps for Android, iPhone, iPad, Mac and Linux on a Kotlin Multiplatform core. What it must do is in
[docs/requirements](docs/requirements/README.md).

Status, 27 December 2026: phases 1 to 6, the server, its web UI, the core and all the apps, are built. Still to do in those: try
the import with your real Keep and Joplin exports, put signed builds on your devices, use the Android app for a week's
shopping, and install the Debian package on a clean system. Then comes phase 7, the release.

## Name

**Memillo**: memo, with the ending of Cabrillo; "little memo" beside Cabrillo's "little goat". Chosen on
26 December 2026. The domains `memillo.app`, `.com`, `.org` and `.net` are registered. No app with the name was found in
the US App Store, on Google Play or on GitHub. No trademark search has been done; do one before the first release.

The icon should show what the app does, not the story of the name. Ideas: a small memo with a folded corner and a check
mark, or an M made of list lines.

## Already out there

[Kept](https://github.com/ericerkz/kept) is close to this plan: Google Keep-style notes, self-hosted and offline-first, with iOS
and Android apps, SQLite and AGPL-3.0. Begun in April 2026, 688 stars, active. It is JavaScript (Angular, Node), not Go
and KMP. Try it before phase 1: for what to do better, or to find that it's enough.

## Decisions

The first four are the ones worth a second look.

| Topic | Proposal | Why |
|---|---|---|
| Repository | One, with the server and every app | Unlike Miniflux or Takeout, the server is new too: an API change, the core and its test land in one commit |
| Encryption | No end-to-end encryption; HTTPS, and disk encryption on your server | With it, the server couldn't search, merge edits, or show the web UI without the key. Adding it later would mean redoing sync |
| Sharing | In the data model from the first commit | A shared shopping list is the best reason to have one, and it changes how sync decides who sees what |
| Text | Markdown, edited as text | Works the same on five platforms, and moves in from Joplin and out again |
| Order of apps | Web, Apple, Android, Linux | The web UI proves the API; the phone is where lists are used |
| Core | `:shared`, KMP: Ktor, kotlinx.serialization, SQLDelight, StateFlow | As in Cabrillo and TakeoutFM |
| UI | Native: Compose Material 3; SwiftUI; Kirigami with C++ | As in both projects |
| Core in Swift | Static framework by the standard Objective-C export, no SKIE | Cabrillo decision 002 |
| Core on Linux | `libmemillo.so` with a small handwritten C API and JSON; requests go through Qt | Cabrillo decision 003 |
| Server database | One SQLite file in WAL mode; `database/sql` with `modernc.org/sqlite`, and SQL migrations in the binary | Sync needs exact control of transactions, which GORM hides. No cgo, so building for another machine is one command. Differs from Takeout |
| Search | SQLite FTS5 on the server; in memory in the apps | No Bleve index to keep in step ([decision 002](docs/decisions/002-the-core.md)) |
| Web UI | HTML, CSS and plain JavaScript modules on the JSON API, embedded in the binary | No npm build. Lists need more interaction than Takeout's templates give |
| Live updates | Long polling, not WebSocket or server-sent events | See Sync and API |
| Ids | `app.memillo.android`, `.ios`, `.mac`, `.linux`, core `app.memillo.shared` | Cabrillo's pattern |
| License | AGPL-3.0 | As Cabrillo and Takeout |
| Existing code | Follow both projects' designs; small pieces of plumbing may be copied from Cabrillo | Same author and license. Candidates: `Watched`, the secret stores, `HostEngine.kt` and `Network.cpp`. TakeoutFM's apps are GPL-3.0 with some Google code, so read them only |

## Layout

```
server/            Go module: cmd/memillo-server, internal/{store,syncer,merge,position,auth,api,importer,backup,web}
shared/            :shared, the core
android/           :android
apple/             SwiftUI, project from XcodeGen; a share extension and a widget
linux/             Kirigami and C++, CMake
docs/              requirements/, decisions/, design/api.md, design/sync.md
testdata/          cases as JSON, shared by the tests of the server, the web and the core
tools/             a throwaway server with sample notes, release scripts
```

| Core package | Holds |
|---|---|
| `api/` | requests and errors; sign-in by device code |
| `sync/` | the queue of unsent changes, applying the server's, the long poll |
| `notes/` | notes, lists and labels as StateFlows; every edit goes through here |
| `lists/` | item order, sections, suggestions, checked items |
| `content/` | Markdown parsed into blocks that each app draws natively, as Cabrillo does with articles |
| `remind/` | which reminders are due and when; each app schedules them |
| `settings/`, `db/` | settings, the token through each platform's secure store; SQLDelight |

## Sync and API

Built, and described in [docs/design/sync.md](docs/design/sync.md) and [docs/design/api.md](docs/design/api.md).
The tables are in `server/internal/store/migrations/001_init.sql`.

What changed from the first plan: each edit of a note's text carries the text it began from, so only the server
merges ([decision 001](docs/decisions/001-merge-on-the-server.md)); and text for a note that's gone is kept as a new
note by the server, not by the app.

Long polling, because it's an ordinary request with an ordinary answer. It works through Ktor on Android and Apple,
through Cabrillo's Qt bridge (which takes each answer in one piece), in a browser, and through any proxy that allows
a 50-second request. In the background there's no poll, only the platform's own refresh.

## Phases

Each ends with something that runs.

1. **Server. Done.** Repository, `CLAUDE.md`, `docs/`; store, accounts, sync, API, `testdata/sync`. *Done when:* a
   test with several simulated devices, editing at random and going offline, always ends with every device
   the same and no text lost.
2. **Web UI and import. Built**, not yet tried with real notes. Lists, notes, labels, search, trash, sharing, `/link`; Keep and Joplin import,
   export, backups (each with a new `epoch`, see docs/design/sync.md). *Done when:* your real notes are in it and you can use it from a browser each day.
3. **Core. Done.** Its tests, with the random one against the real server, pass on the JVM, macOS, the iOS
   simulator and Linux. Database, queue, sync, lists, Markdown blocks,
   sign-in. *Done when:* its tests pass on the JVM, Apple and Linux, and it passes the random test against the real server.
4. **Android. Built**, and tried in the emulator; in use on a phone since 27 December 2026. Everything in 1.0, with share, widget, tile and
   reminders ([decision 004](docs/decisions/004-the-android-app.md)). *Done when:* a week's shopping is done
   with it, including airplane mode in the store.
5. **iPhone, iPad and Mac. Built**, and tried in the simulators and, unsigned, on the Mac; not yet on real devices, which needs your
   team (see the README). One SwiftUI app; share extension, widget, reminders, the Mac's menus and
   keyboard ([decision 003](docs/decisions/003-the-apple-apps.md)). *Done when:* signed builds run on your devices.
6. **Linux. Built**, and tested without a screen; not yet used on a desktop, nor installed on a clean system. The KDE app and its
   Debian package ([decision 005](docs/decisions/005-the-linux-app.md)). *Done when:* it runs from a clean install.
7. **Release 1.0.** Icon, website, the server's Docker image, the F-Droid and apt repositories, Apple's
   stores or notarized downloads. From here every database change needs a migration.
8. **Later.** The Later rows in the requirements, pictures first.

## Risks

| Risk | Plan |
|---|---|
| Sync bugs lose text | The random test in phase 1, before any app; versions and trash as a second net; export from phase 2 |
| Editing Markdown while a merge arrives moves the cursor | On the web, solved: incoming text goes in at once if nothing unsent is in the box, and the cursor follows its line (`cursor.js`). The core's `Editor` does the same for the apps |
| The share extension and widget can't see the app's database on iOS | Solved: they and the app leave each other small files in an App Group ([decision 003](docs/decisions/003-the-apple-apps.md)) |
| Android limits exact alarms, and iOS keeps only 64 scheduled notifications | Ask for the permission when the first reminder is set; schedule the nearest 64 and top up when the app runs |
| On Linux, nothing rings if the app is closed | Offer starting in the background at sign-in; otherwise show missed reminders on opening |
| Google changes Keep's export format | Test against a real export of yours; list what couldn't be read rather than stop |

## Testing

- **Server:** `go test`, with a real SQLite file.
- **Web:** `go test` runs `internal/web/test/test.js` in macOS's own JavaScript engine, against a real server; it's skipped
  elsewhere. The pages themselves are tried by hand.
- **Core:** `commonTest` on the JVM, macOS, the iOS simulator and Linux, with Ktor's `MockEngine`; `tools/test-core.sh` also runs it
  against a throwaway server, four phones at random on a bad connection.
- **Apple apps:** no tests of their own; tried by hand in the simulators and on the Mac, with the throwaway server.
- **Android app:** no tests of its own; tried in the emulator with the throwaway server, and Android's lint.
- **Linux app:** `ctest` tests its side of the core, and its pages from the keyboard, against a throwaway server.
- **Together:** `tools/` starts a throwaway server with made-up notes. Never test against your real one.
- **Machines:** the Mac builds the server, core and Apple apps. Android and KDE are built and tested on Linux,
  as with the other projects.

## Decided

On 26 December 2026: sharing is in 1.0; no end-to-end encryption; the Apple apps before Android.
