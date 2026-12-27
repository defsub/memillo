# Memillo

Shopping lists, notes and to-dos on your own server, shared with the people you live with.

Early: the server and its web page work, and there is an app for iPhone, iPad and Mac to build yourself. Android and Linux
are to come. See [PLAN.md](PLAN.md).

## Running the server

It needs Go to build, and nothing else.

```
cd server
go build ./cmd/memillo
./memillo user add yourname
./memillo serve
```

Then open <http://127.0.0.1:3070>. It keeps everything in `memillo.db`. To change that, write a `memillo.json`:

```json
{"listen": "127.0.0.1:3070", "database": "/var/lib/memillo/memillo.db", "trust_proxy": true}
```

It speaks plain HTTP, so put a web server with HTTPS in front of it. That one must allow requests of a minute
and 32 MB (more to import a large file), and set `X-Forwarded-For` and `X-Forwarded-Proto`; `trust_proxy` tells Memillo
to believe them. Leave that off without a proxy.

## Moving in

In the web page's settings, choose the zip that [Google Takeout](https://takeout.google.com) makes of Keep, or a JEX file
exported from Joplin. Or on the server, also while it runs: `./memillo import yourname takeout.zip`. Pictures aren't
imported yet; it says which notes had some. Importing a file again adds only what wasn't there.

## Backups

Each night at three, and at the start if there's none for the day, the server copies its database to `backups` beside
it and keeps the last seven. `"backup_dir"` and `"backups"` (how many; 0 for none) in `memillo.json` change that.
They are on the same disk, so copy them elsewhere too. `./memillo backup FILE` makes one now.

To go back to one, stop the server, delete `memillo.db-wal` and `memillo.db-shm` if they are there, copy the backup over
`memillo.db`, and start the server. The apps notice, and send again what they haven't sent.

### With systemd

On Linux, [`server/memillo.service`](server/memillo.service) runs it as its own user, starts it again if it fails or hangs, and
keeps everything in `/var/lib/memillo`. To build for Linux on another system, set `GOOS=linux` and `GOARCH`. In `server/`:

```
sudo useradd --system --home-dir /var/lib/memillo --shell /usr/sbin/nologin memillo
sudo install memillo /usr/bin/
sudo install -m 644 memillo.service /etc/systemd/system/
sudo systemctl daemon-reload
sudo systemctl enable --now memillo
```

Settings go in `/var/lib/memillo/memillo.json`; restart it after a change. Run other commands in that folder, as that user:

```
cd /var/lib/memillo
sudo -u memillo memillo user add yourname
```

`journalctl -u memillo` shows its log. To update, install the new `memillo` and `sudo systemctl restart memillo`. The service
can't write to `/usr`, `/etc` or home folders, so a `backup_dir` has to be elsewhere, where the user `memillo` may write.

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

To sign in, enter the server's address, then your password, or choose a code and approve it on a device that is already signed in.

## API

The [API](docs/design/api.md) is there for scripts:

```
curl https://notes.example.org/api/notes/$LIST/items -H "Authorization: Bearer $TOKEN" -d '{"text": "Milk"}'
```

## License

[AGPL-3.0](COPYING)
