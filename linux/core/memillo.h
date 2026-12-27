// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#pragma once

#include <stdint.h>

/*
 * The core that every Memillo app shares, for C and C++. The other side of this is CApi.kt and AppData.kt in
 * shared/src/linuxMain/kotlin/app/memillo/shared/; they have to change together.
 *
 * Text is UTF-8, and data is JSON. Text given to either side is only good during the call. Notes, items,
 * sections, labels and reminders go by their ids. Times are in milliseconds since 1970, days like 2027-01-31,
 * and places in a text count UTF-16 units, as Qt does.
 */

#ifdef __cplusplus
extern "C" {
#endif

/** Changed in the core: the token as a JSON string to keep safe, or null to forget. */
#define MEMILLO_TOKEN_CHANGED INT64_C(0)

/**
 * What the core has to say about `id`: a `value`, or an `error` with a "kind" (notAllowed, refused, unreachable,
 * unreadable, or bug), a "message", and for refused a "status". The other one is NULL.
 *
 * Called on the core's own threads, perhaps several at once, so hand it over and return. Don't call
 * memillo_close from it.
 */
typedef void (*memillo_say)(void *context, int64_t id, const char *value, const char *error);

/**
 * The core wants something from its server, under a number of its own: `request` is {"method", "url", "headers",
 * "body", "connectTimeout", "socketTimeout"}, with the times in milliseconds, or NULL to cancel it. Answer
 * with memillo_fetched, from any thread; one that's canceled needs none. A redirect is an answer like any
 * other: don't follow it.
 *
 * Called on the core's own threads, like memillo_say.
 */
typedef void (*memillo_fetch)(void *context, int64_t id, const char *request);

/**
 * Opens the core, with its database in `folder`, which has to exist. `token` is the one kept, or
 * NULL. `context` is for both functions. Returns NULL if the database can't be opened.
 */
void *memillo_open(const char *folder, const char *token, memillo_say say, memillo_fetch fetch, void *context);

/**
 * Does something at once, and returns {"value"} or {"error"}, which memillo_free takes back. It never waits for
 * the server or the disk. Only for one thread. `arguments` may be NULL. The value is null where none is described.
 *
 *   start, stop      stays in touch with the server, once signed in, or no longer
 *   reconnected      there's a network again: no need to wait for the next try
 *   set              the settings to change, as in Settings.kt
 *   dismiss          {"id"}: a notice was read
 *   undo             {"undo"}: takes back what gave that number, once. The last 50 are kept
 *   keepAccount      gives up a sign-in that said wouldLose
 *   cancelCode       ends waitForCode
 *   colors           the names of the colors a note can have; "" is none
 *
 *   create           {"kind": text or list, "label"?}: a note's id
 *   dropIfEmpty      {"id"}: deletes it if nothing was put in it, and says whether
 *   pin              {"id", "on"}
 *   color            {"id", "color"}
 *   archive          {"id", "on"}: an undo number
 *   trash            {"id"}: an undo number. Only for the owner, as are restore, delete and share
 *   restore, delete  {"id"}
 *   emptyTrash
 *   label            {"id", "label", "on"}
 *   newLabel         {"name"}: its id, or that of the one with this name
 *   renameLabel      {"id", "name"}
 *   deleteLabel      {"id"}
 *   share, unshare   {"id", "user"}
 *   leave            {"id"}
 *   setText          {"id", "text"}: false if it's too long
 *   tick             {"id", "line", "on"}: a checkbox in a text
 *   bringBack        {"id", "version"}: one of those that versions gave
 *   toList, toText   {"id"}
 *
 *   add              {"note", "text", "section"?}: {"added": new, unchecked, there, or nothing}; for there, nothing
 *                    was done, and "text" is the item that's on the list
 *   addAgain         the same, whether it's there or not
 *   addLines         {"note", "text", "section"?}: how many
 *   suggestions      {"note", "typed"}: [{"key", "text", "checked", "section": its name}]
 *   check            {"item", "on"}: an undo number, as from the next three
 *   deleteItem       {"item"}
 *   uncheckAll, deleteChecked  {"note"}
 *   setItemText      {"item", "text"}: false if it's empty or too long
 *   setDue           {"item", "day"}
 *   setSection       {"item", "section"}
 *   move             {"item", "index", "sub"}: see Lists.move
 *   nudge            {"item", "down"}
 *   indent           {"item", "on"}
 *   addSection       {"note", "name"}: its id
 *   renameSection    {"id", "name"}
 *   deleteSection    {"id"}
 *   moveSection      {"id", "index"}
 *
 *   remind           {"note", "item"?, "time"}
 *   reminded, snooze, removeReminder  {"id"}: done with it; again in an hour; gone
 *
 *   edit             {"note", "field": title or text}: {"editor", "text"}, for typing in a box; see Editor.kt
 *   typed            {"editor", "text"}: false if it's too long to be saved
 *   incoming         {"editor", "text", "start", "end"}: what the box should show now, the same three, or null to leave it
 *   endEdit          {"editor"}
 *   wrap             {"text", "start", "end", "before", "after"?}: {"start", "end", "text", "from", "to"}: put "text" in
 *                    place of what's from start to end, then select what's between from and to
 *   prefix           {"text", "start", "end", "mark"}: the same
 *   enter            {"text", "at"}: the same, or null if Enter is only Enter
 *   blocks           {"text"}: Markdown, as below
 *
 * A block has a "type":
 *
 *   text       "html", with the tags b, i, s, code, a and br, and nothing else
 *   heading    the same, and "level", 1 to 6
 *   code       "text"
 *   rule
 *   quote      "blocks"
 *   items      "start", the first number, or -1 for bullets; "items": [{"blocks", "line", "checked"}], where "line" is
 *              the checkbox's for tick, or -1 if there's none
 *   table      "columns", how many; "align": [Start, Center or End]; "rows": [[html]], the first of them the head
 */
char *memillo_do(void *core, const char *name, const char *arguments);
void memillo_free(char *text);

/**
 * Asks for something that takes time, answered once under `id`: any number but 0, new for each request.
 *
 *   signIn           {"server", "user", "password", "passcode"?, "device"}: {"signedIn"}: done; or needsPasscode; or
 *                    wouldLose, with the "user" before and how much is "unsent"
 *   newCode          {"server", "device"}: {"server", "code", "url"}: to sign in with another device
 *   waitForCode      the same as signIn, once the code is approved there
 *   replaceAccount   finishes a sign-in that said wouldLose
 *   signOut          also deletes the notes from here
 *   refresh          sends what's unsent and gets what's new
 *   saved            once everything is in the database
 *   versions         {"id"}: [{"title", "body", "time", "user"}]
 *   devices          [{"id", "name", "kind", "created", "seen", "current"}]
 *   signOutDevice    {"id"}
 *
 * `arguments` may be NULL.
 */
void memillo_ask(void *core, int64_t id, const char *name, const char *arguments);

/**
 * Follows a value: says what it is now, then again when it changes, until it's canceled. A change that another
 * follows at once may be left out.
 *
 *   session    {"session": None, Open, or Ended; "server", "user"}
 *   settings   as in Settings.kt
 *   status     {"offline", "problem": an error or null, "unsaved", "unsent", "loaded"}
 *   notices    [{"key", "what", "note", "title", "message"}]: changes that didn't go as meant
 *   labels     [{"key", "name"}]
 *   shelf      {"place": home, reminders, archive, trash, or label with "label"; "query"?}: [{"key", "list", "title",
 *              "color", "pinned", "pinnedPart", "archived", "trashed", "mine", "text", "items": [{"text", "sub"}], "more",
 *              "checked", "labels": [name], "others": [user], "reminder"}]
 *   note       {"id"}: {"key", "list", "title", "body", "color", "pinned", "archived", "trashed", "owner", "mine",
 *              "members", "others", "changed", "labels": [id], "reminder", "reminderId", "sections": [{"key", "name"}],
 *              "open": [line], "checked": [line]}, or null if there's none any more. A line is {"key", "head", "text"},
 *              and if it's not a section's, "checked", "sub", "parent", "due", "section", "reminder", "reminderId"
 *   alarms     [{"key", "note", "time", "title", "text"}]: the reminders whose time has come, then the next 64
 */
void memillo_follow(void *core, int64_t id, const char *name, const char *arguments);

/** Stops a request, or following. Something already on its way may still be said. */
void memillo_cancel(void *core, int64_t id);

/**
 * Answers a memillo_fetch: `about` is {"status", "headers"}, with the `length` bytes of `body` decompressed;
 * or {"error"}, a text, if there was no whole answer. It does nothing for one that's canceled, or whose core is closed.
 */
void memillo_fetched(int64_t id, const char *about, const char *body, int64_t length);

/** Stops everything and saves what's left to save. Once this returns, nothing more is said or fetched. */
void memillo_close(void *core);

#ifdef __cplusplus
}
#endif
