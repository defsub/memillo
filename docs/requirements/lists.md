# Lists (LIST)

Shopping and to-do lists; the most used part, so the first to get right.

| Id | Feature | When |
|---|---|---|
| LIST-1 | Add items quickly: Enter adds the item and starts the next; pasting several lines adds one item each | 1.0 |
| LIST-2 | Check an item with one tap at its box, not elsewhere on its row, where a stray one would; the others stay in place on the screen; undo is offered | 1.0 |
| LIST-3 | Checked items move to a Checked section, which can be collapsed | 1.0 |
| LIST-4 | Uncheck all, and delete checked: one list is reused every week | 1.0 |
| LIST-5 | Reorder by dragging; indent one level for sub-items | 1.0 |
| LIST-6 | Suggest items from this list's past while typing; choosing a checked one unchecks it instead of adding it twice | 1.0 |
| LIST-7 | Shopping view: large rows, and the screen stays on | 1.0 |
| LIST-8 | Sections, such as Dairy or Produce, in the order you walk the store; an item's section is remembered the next time it's added | 1.0 |
| LIST-9 | An item can have a due date | 1.0 |
| LIST-10 | Move or copy items to another list | Later |
| LIST-11 | Templates: start a new list from a saved one, such as packing | Later |
| LIST-12 | Today: everything due or overdue, from all lists | Later |

In every app only the box, or right beside it, checks an item (LIST-2), in the shopping view too.

**On the server:** The server keeps items, sections, order, sub-items, due dates and deleted items to suggest from (LIST-4 to 6, 8, 9). The rest is up to the apps.

**On the web:** Done: LIST-1 to 9. Keeping the screen on (LIST-7) needs HTTPS.

**In the core:** LIST-1 to 6, 8 and 9. The apps draw it, and do LIST-7.

**On iPhone, iPad and Mac:** Done: LIST-1 to 9. On the Mac a click elsewhere in a row selects it.

**On Android:** Done: LIST-1 to 9.

**On Linux:** Done: LIST-1 to 9. The space bar checks an item too. The shopping view doesn’t keep the screen on.
