# 005: The Linux app

**Kirigami and C++ over `libmemillo.so`**, as in Cabrillo. The library is the core with eight C functions, described in
`linux/core/memillo.h`: a name and arguments go in as JSON, and answers come out as JSON. `shared/src/linuxMain` is its other side.

**Requests go through Qt** (`Network`), which knows the system's proxies and certificates. The core's own tests on Linux use
Ktor's CIO engine instead, which isn't in the app.

**The token is in the Secret Service**, KWallet or GNOME's keyring, through libsecret. Without one the app says so and doesn't
start: it doesn't write the token to a file. `MEMILLO_PROFILE=name` gives a second app with its own database and token, to try
things with.

**Reminders ring only while the app runs.** Nothing else on the desktop could ring for it. So the settings can start it in the
background at sign-in, and it then stays when its window is closed.

**The lists move their rows** (`RowsModel`) instead of being filled anew, so that the cursor, the keyboard and the mouse stay
where they are when something changes elsewhere.

**The pages are tested** as they're used, from the keyboard, without a screen, against a throwaway server
(`linux/tests/pagestest.cpp`). It has a session bus of its own where nothing starts, so it can't reach anyone's wallet.

**The Debian package comes from CPack**, and fits only the release of Ubuntu or Debian it was built on: Kirigami's
pages need the very Qt they were built with.
