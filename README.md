# Memillo

Shopping lists, notes and to-dos on your own server, shared with the people you live with.

Early: the server and its web page work, and there are apps for Android, iPhone, iPad, Mac and Linux to build yourself. See [PLAN.md](PLAN.md).

## Running the server

It needs Go to build, and nothing else.

```
cd server
go build ./cmd/memillo-server
./memillo-server user add yourname
./memillo-server serve
```

Then open <http://127.0.0.1:3070>. It keeps everything in `memillo.db`. To change that, write a `memillo.json`:

```json
{"listen": "127.0.0.1:3070", "database": "/var/lib/memillo/memillo.db", "trust_proxy": true}
```

It speaks plain HTTP, so put a web server with HTTPS in front of it. That one must allow requests of a minute
and 32 MB (more to import a large file), and set `X-Forwarded-For` and `X-Forwarded-Proto`; `trust_proxy` tells Memillo
to believe them. Leave that off without a proxy.
[`server/nginx.conf`](server/nginx.conf) is an example for nginx, also behind Cloudflare.

### As a Debian package

On Debian and Ubuntu, install it as a package. This makes one in `build/`, which fits any release of them; for another kind of
processor, set `ARCH`, such as `ARCH=arm64`:

```
tools/server-deb.sh
```

On the server, install it, and add yourself:

```
sudo apt install ./memillo-server_*.deb
cd /var/lib/memillo
sudo -u memillo memillo-server user add yourname
```

It runs as the service `memillo`, as its own user, starts again if it fails or hangs, and keeps everything in `/var/lib/memillo`,
which stays when the package is removed. Settings go in `/var/lib/memillo/memillo.json`; `sudo systemctl restart memillo` after a
change. Run other commands in that folder, as that user. `journalctl -u memillo` shows its log. To update, install the new package.

The service can't write to `/usr`, `/etc` or home folders, so a `backup_dir` has to be elsewhere, where the user `memillo` may
write. On other systems with systemd, [`server/memillo.service`](server/memillo.service) is the unit; it needs the program in
`/usr/bin` and a system user `memillo`.

## Moving in

In the web page's settings, choose the zip that [Google Takeout](https://takeout.google.com) makes of Keep, or a JEX file
exported from Joplin. Or on the server, also while it runs: `./memillo-server import yourname takeout.zip`. Pictures aren't
imported yet; it says which notes had some. Importing a file again adds only what wasn't there.

## Backups

Each night at three, and at the start if there's none for the day, the server copies its database to `backups` beside
it and keeps the last seven. `"backup_dir"` and `"backups"` (how many; 0 for none) in `memillo.json` change that.
They are on the same disk, so copy them elsewhere too. `./memillo-server backup FILE` makes one now.

To go back to one, stop the server, delete `memillo.db-wal` and `memillo.db-shm` if they are there, copy the backup over
`memillo.db`, and start the server. The apps notice, and send again what they haven't sent.

## The Apple apps

They need a Mac with Xcode, `brew install xcodegen openjdk@17`, iOS 18 or macOS 15, and a server they can reach. The project
is made from `apple/project.yml`:

```
cd apple
xcodegen
open Memillo.xcodeproj
```

The simulators, and a debug build for the same Mac, need nothing more. For your own devices, first write your team's id, from
[your Apple developer account](https://developer.apple.com/account), to `apple/Signing.xcconfig`, which git ignores:

```
DEVELOPMENT_TEAM = ABCDE12345
```

Then choose the scheme Memillo-iOS and your iPhone or iPad, and Run. The ids that start with `app.memillo` belong to this
project's team: with another one, change them in `project.yml`, the App Group's too.

For the Mac, choose Memillo-Mac, and Product > Archive for a signed build. Only a signed one appears in the Share menu of other
apps.

## The Android app

It needs JDK 17 and the Android SDK, whose folder is in `ANDROID_HOME` or, as `sdk.dir=`, in `local.properties`. It runs on Android 9
and later. From the top:

```
./gradlew :android:installDebug
```

For a release, describe your key in `key.properties`, which git ignores, and run `./gradlew :android:assembleRelease`:

```
storeFile=memillo.jks
storePassword=...
keyAlias=memillo
keyPassword=...
```

## The Linux app

It's made for KDE Plasma, and needs Qt 6.10 and KDE Frameworks 6.20 or later, CMake, Ninja, JDK 17 and libsecret, with their
development packages, and a wallet: KWallet or GNOME's keyring. From the top, this makes a Debian package for the system it's
built on:

```
cmake -S linux -B build/linux-release -G Ninja -DCMAKE_BUILD_TYPE=Release
cmake --build build/linux-release
(cd build/linux-release && cpack)
sudo apt install ./build/linux-release/memillo_*.deb
```

Reminders ring only while Memillo runs. Its settings can start it in the background when you sign in to the computer.

## Signing in

In any of the apps, enter the server's address, then your password, or choose a code and approve it on a device that is already
signed in.

## API

The [API](docs/design/api.md) is there for scripts:

```
curl https://notes.example.org/api/notes/$LIST/items -H "Authorization: Bearer $TOKEN" -d '{"text": "Milk"}'
```

## License

[AGPL-3.0](COPYING)
