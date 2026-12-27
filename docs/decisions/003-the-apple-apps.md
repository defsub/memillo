# 003: The Apple apps

**One SwiftUI app** for iPhone, iPad and Mac, from `apple/Memillo`. `apple/project.yml` makes the Xcode project, which isn't
in git.

**The database is the app's own, not in an App Group.** iOS ends an app that is suspended while it has a file locked in
a shared folder, and SQLite locks its file at each write. So the share extension and the widget have neither the core nor
the database ([decision 002](002-the-core.md) left this open). They and the app leave each other small files in the App
Group instead (`Shared/Handoff.swift`):

- `lists.json`, from the app: the lists' names and first open items, for the widget to show and the share extension to offer.
- `inbox/`, to the app: what was shared, or checked in the widget. The app takes it in when it next runs, also in the
  background. Until then it isn't on the server.

A check in the widget asks iOS to run it in the app's own process, where it goes into the core at once; the inbox is for
when that can't be.

**The app touches those files only through `Handoff.Desk`, off the main thread.** macOS can stop the caller there while it asks
the user about the group. For the same reason a Mac build without a team doesn't use the group at all: macOS would ask
again after each build. So sharing to the Mac app needs a signed build.

**The token is in the Keychain**, for this device only, readable after the first unlock so that a refresh in the
background works. A Mac debug build keeps it in its own settings: macOS ties a Keychain entry to the
signature, which changes with each build.

**Signing out rewrites the database and empties SQLite's log.** Deleting rows alone leaves their text in both.

**Text fields are UIKit's and AppKit's own** where notes and items are typed (`TextBox.swift`, `ItemField.swift`). SwiftUI's give no
say over the cursor, which has to stay on its line when a merge arrives, nor over pasting several lines as items.

**Import and export stay on the web page**, with a link in the settings. **The Mac has no widget** yet (APP-3).
