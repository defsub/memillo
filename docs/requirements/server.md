# Accounts and server (SERVER)

| Id | Feature | When |
|---|---|---|
| SERVER-1 | One binary with the API and web UI, one SQLite file, and a config file that can be empty | 1.0 |
| SERVER-2 | Several users, created with a command; no open sign-up | 1.0 |
| SERVER-3 | Apps sign in with a device code, approved at `<server>/link`, as in TakeoutFM; password too | 1.0 |
| SERVER-4 | Optional two-factor codes (TOTP) | 1.0 |
| SERVER-5 | See signed-in devices and sign one out | 1.0 |
| SERVER-6 | Personal API tokens, for scripts and home automation | 1.0 |
| SERVER-7 | Nightly backup of the database while running, keeping the last seven | 1.0 |
| SERVER-8 | Debian package with a systemd service, and a Docker image | 1.0 |
| SERVER-9 | Webhooks | Later |
| SERVER-10 | End-to-end encryption | Not planned (see [the plan](../../PLAN.md)) |

**On the server:** Done: SERVER-1 to 7. Of SERVER-8, the Debian package (`tools/server-deb.sh`) with its systemd service; the Docker image comes in phase 7.

**In the core:** Signs in with a password and two-factor code or by approving on another device, and lists and ends devices.

**On iPhone, iPad and Mac:** Done: SERVER-3 and 5, signing in with a two-factor code too. Setting that up, and tokens, are on the web page.

**On Android:** Done: SERVER-3 and 5, signing in with a two-factor code too.

**On Linux:** Done: SERVER-3 and 5, signing in with a two-factor code too.
