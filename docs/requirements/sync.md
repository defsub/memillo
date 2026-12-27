# Sync and offline (SYNC)

| Id | Feature | When |
|---|---|---|
| SYNC-1 | Every app works fully offline: read, search, add, edit, check, delete | 1.0 |
| SYNC-2 | Changes are sent as soon as there's a connection, with no Sync button; pulling down also checks | 1.0 |
| SYNC-3 | An open app shows a change made elsewhere within about two seconds | 1.0 |
| SYNC-4 | Two people changing different items, or different parts of one item, both keep their changes | 1.0 |
| SYNC-5 | Two edits to the same text are merged; if they overlap, both are kept, as a note and a marked copy. Text is never lost silently | 1.0 |
| SYNC-6 | Unsent changes survive a restart; their number shows in settings, and as a small mark when offline | 1.0 |
| SYNC-7 | Signing out with unsent changes asks first | 1.0 |

**On the server:** Done: SYNC-4 and 5, and what the server needs for the others.

**On the web:** Done: SYNC-2 to 7. The page works through a lost connection, and unsent changes survive closing it, but opening it needs the server.

**In the core:** SYNC-1 to 7; the apps show the number of unsent changes, and ask before signing out.

**On iPhone, iPad and Mac:** Done: SYNC-1 to 7.

**On Android:** Done: SYNC-1 to 7.

**On Linux:** Done: SYNC-1 to 7; F5 checks, instead of pulling down.
