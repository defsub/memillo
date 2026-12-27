# 002: What the core keeps, and how it's tested

**All of a user's notes are in memory**, as one value that never changes: an edit or an answer makes the next. The
database is only what's read at the start. So the screens need no queries, and a change shows at once. A few thousand
notes are a few megabytes. Search goes through that too, without FTS5, whose presence differs between platforms.

**Only one process may use the database.** A widget or share extension on iOS is another process: it has to
hand what it has to the app, or the core has to learn to share. [Decision 003](003-the-apple-apps.md) has them hand it over.

**The JVM target is only for tests.** Android has a target of its own, which needs the Android SDK.

**The Linux app's requests go through Qt**, as in Cabrillo, so the app has no Ktor engine. The tests on Linux use CIO to
reach a real server ([decision 005](005-the-linux-app.md)).

**The Markdown parser is written twice**, in the web's JavaScript and in the core. `testdata/markdown/cases.json` has texts,
also 400 random ones, with what they come to; both are tested with it.
