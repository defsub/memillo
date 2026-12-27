# Memillo

Shopping lists, notes and to-dos on your own server: a Go server, a SwiftUI app, and later Android and Linux, on a Kotlin
Multiplatform core. `PLAN.md` has the phases and where things stand; `docs/requirements/` what it must do;
`docs/design/` how sync and the API work; `docs/decisions/` why.

- `../cabrillo_native`, `../takeout_native` and `../takeout` are examples to follow. Read them, never change them.
- Ids start with `app.memillo`. License: AGPL-3.0; each source file starts with the two lines the others have.

`shared/` is the core, in `app.memillo.shared`. `Core.kt` puts it together.

| Package | What |
|---|---|
| `sync` | `State`: all rows and the queue, never changed in place. `Sync`: edits, and the conversation with the server |
| `notes`, `lists`, `remind` | What the apps call; every edit goes through `Sync.edit` or `Sync.type` |
| `content` | Markdown into blocks; must agree with the web's `markdown.js` |
| `db`, `api`, `settings` | SQLDelight, Ktor, this device's settings |

`apple/` is one SwiftUI app for iPhone, iPad and Mac ([decision 003](docs/decisions/003-the-apple-apps.md)).

| In `apple/` | What |
|---|---|
| `Memillo/AppModel.swift` | The core for the views: its state, what's open, the messages; `Menus.swift` has the Mac's menus and keys |
| `Memillo/TextBox.swift`, `ItemField.swift` | UIKit's and AppKit's text fields. `losesWords` stops an autocorrection made for older text from replacing what was typed since |
| `Memillo/Alarms.swift`, `Secrets.swift` | Notifications; the Keychain |
| `Shared/Handoff.swift` | Files between the app and its extensions. The app uses them only through `Handoff.Desk`: they can block |
| `Share/`, `Widget/` | The extensions; they don't have the core |

| Package in `server/internal/` | What |
|---|---|
| `store` | The database and its migrations |
| `syncer` | Every write to notes, and what changed since |
| `merge`, `position` | Merging text by line; the strings that order items |
| `auth` | Accounts, devices' tokens, sign-in by password, code and TOTP |
| `importer`, `backup` | Keep and Joplin in, zip out; the nightly copy |
| `web` | The web page: plain JavaScript modules in `static/`, no build. `store.js` is its side of sync |
| `systemd` | Tells systemd that the server is ready and alive; `server/memillo.service` is the unit |
| `api` | HTTP. `random_test.go` is the test that matters most |

## Commands

In `server/`; on the Mac, Go is in `/opt/homebrew/bin`.

```
go test ./...                                  # about 20 seconds
go test ./internal/web                         # the page's JavaScript too, but only on a Mac
go test -short ./...                           # fewer random runs
go test -race -run 'InParallel|LongPoll' ./internal/api   # after touching anything concurrent
GOOS=linux GOARCH=amd64 go build ./cmd/memillo # no cgo, so this works anywhere
../tools/demo.sh                               # a throwaway server with sample notes
```

The core, from the top; on the Mac with `JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`:

```
./gradlew :shared:jvmTest                      # quick; RealServerTest does nothing without a server
tools/test-core.sh                             # with a throwaway server; takes other test tasks:
tools/test-core.sh :shared:macosArm64Test :shared:iosSimulatorArm64Test
./gradlew :shared:compileTestKotlinLinuxX64    # all that a Mac can do for Linux
```

The Apple app, in `apple/`; run `xcodegen` again after adding a file or changing `project.yml`:

```
xcodegen
xcodebuild -project Memillo.xcodeproj -scheme Memillo-iOS -destination 'generic/platform=iOS Simulator' -derivedDataPath build/DerivedData build
xcodebuild -project Memillo.xcodeproj -scheme Memillo-Mac -derivedDataPath build/DerivedData build
```

## Rules

- A change to how sync behaves changes `docs/design/sync.md`, its test and the code together.
- A change to `markdown.js`, `cursor.js` or `position.js` changes the core's twin and the cases in `testdata/` too.
- Never lose text silently: what can't be merged becomes a copy.
- The page never makes HTML from text: use `h()` and text nodes. Its CSP allows nothing from elsewhere, and no inline styles or scripts.
- Don't log what notes say, passwords or tokens.
- The migrations may change freely until 1.0.0 is released: delete the database. From then on, only add files.
- Test on a throwaway server, never on the user's real one.
