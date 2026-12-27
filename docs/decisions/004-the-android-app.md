# 004: The Android app

**One module, `:android`**, in Compose with Material 3, for Android 9 and later. The widget is made with Glance.

**Everything runs in one process**, so unlike on iOS the widget, the tile, the share form and the reminders use the core
itself. `MemilloApp` has the one there is; any of them may start the app without a screen.

**No Google services.** Android wakes the app for the next reminder by an alarm, and it then arranges the one after. The
app asks to show notifications, and to be exactly on time, only once there's a reminder. WorkManager syncs in the background
about every half hour; Android may make that much later.

**Sharing and adding are a small form over what's on the screen** (`AddActivity`), not the app itself. Each share gets a form of
its own, also while another is open.

**The token is encrypted with a key in the phone's keystore**, and the app isn't in Android's backups: a copy of the database on
another phone would be taken for this one. If the token can't be read, the user signs in again and keeps the notes.

**The JVM target stays only for the core's quick tests.** Android has its own.
