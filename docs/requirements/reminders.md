# Reminders (REMIND)

| Id | Feature | When |
|---|---|---|
| REMIND-1 | A reminder on a note or item, at a date and time | 1.0 |
| REMIND-2 | Each device schedules its own notifications from synced data: they work offline, with no Google or Apple push service | 1.0 |
| REMIND-3 | Done and Snooze in the notification | 1.0 |
| REMIND-4 | Repeating: daily, weekly, monthly | Later |
| REMIND-5 | Reminders at a place | Not planned |

A reminder set on one device reaches another when that one next syncs. A phone that hasn't synced since
won't ring.

**On the server:** Stores and syncs them; the apps do the rest.

**On the web:** REMIND-1, and REMIND-3 as a bar on the page; it shows only while the page is open.

**In the core:** Says which reminders are next and due, and does Done and Snooze; the apps schedule and show them.

**On iPhone, iPad and Mac:** Done: REMIND-1 to 3. iOS decides how often the app may refresh in the background, so one set elsewhere can come late.

**On Android:** Done: REMIND-1 to 3. Without the permission for exact alarms, or in a sleeping phone's background syncs, one can come late.

**On Linux:** Done: REMIND-1 to 3, while Memillo runs. The settings can have it start in the background at sign-in; otherwise those that were missed show when it's opened.
