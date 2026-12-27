// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import org.kde.kirigami as Kirigami
import app.memillo

/** Everything the app can do, for the menus and the keyboard. */
Item {
    id: root

    required property var window

    /** Signed in, and no page over the notes. */
    readonly property bool inFront: window.signedIn && !window.signingIn && window.pageStack.layers.depth === 1
    readonly property var note: AppModel.note
    readonly property bool hasNote: inFront && !!note.key
    readonly property bool live: hasNote && !note.trashed
    readonly property bool isList: live && note.list
    readonly property var notePage: window.pageStack.depth > 1 ? window.pageStack.get(1) : null
    /** The line of the open list that the keyboard is at, if it's an item. */
    readonly property var item: isList && notePage?.line?.kind === "item" ? notePage.line : null

    component Command: Kirigami.Action {}

    readonly property Command newNote: Command {
        text: i18n("New Note")
        icon.name: "document-new"
        shortcut: "Ctrl+N"
        enabled: root.inFront
        onTriggered: AppModel.create("text")
    }
    readonly property Command newList: Command {
        text: i18n("New List")
        icon.name: "view-task-add"
        shortcut: "Ctrl+L"
        enabled: root.inFront
        onTriggered: AppModel.create("list")
    }
    readonly property Command refresh: Command {
        text: i18n("Refresh")
        icon.name: "view-refresh"
        shortcut: "F5"
        enabled: root.window.signedIn
        onTriggered: AppModel.ask("refresh", {}, (value, error) => { if (error) root.window.say(AppModel.words(error)) })
    }
    readonly property Command quit: Command {
        text: i18n("Quit")
        icon.name: "application-exit"
        shortcut: "Ctrl+Q"
        onTriggered: {
            AppModel.leaving()
            Qt.quit()
        }
    }
    readonly property Command undo: Command {
        text: i18n("Undo")
        icon.name: "edit-undo"
        // While typing, it's the box's own.
        shortcut: "Ctrl+Z"
        enabled: root.window.last !== null
        onTriggered: root.window.takeBack(root.window.last)
    }
    readonly property Command search: Command {
        text: i18n("Search")
        icon.name: "search"
        shortcut: "Ctrl+F"
        enabled: root.inFront
        onTriggered: {
            root.window.pageStack.currentIndex = 0
            root.window.pageStack.get(0).find()
        }
    }

    readonly property Command notes: Command {
        text: i18n("Notes")
        icon.name: "view-pim-notes"
        shortcut: "Ctrl+1"
        enabled: root.inFront
        onTriggered: AppModel.go("home")
    }
    readonly property Command reminders: Command {
        text: i18n("Reminders")
        icon.name: "appointment-reminder"
        shortcut: "Ctrl+2"
        enabled: root.inFront
        onTriggered: AppModel.go("reminders")
    }
    readonly property Command archived: Command {
        text: i18n("Archive")
        icon.name: "archive-insert"
        shortcut: "Ctrl+3"
        enabled: root.inFront
        onTriggered: AppModel.go("archive")
    }
    readonly property Command trashed: Command {
        text: i18n("Trash")
        icon.name: "user-trash"
        shortcut: "Ctrl+4"
        enabled: root.inFront
        onTriggered: AppModel.go("trash")
    }
    readonly property Command next: Command {
        text: i18n("Next Note")
        icon.name: "go-down"
        shortcut: "Alt+Down"
        enabled: root.inFront
        onTriggered: AppModel.step(1)
    }
    readonly property Command previous: Command {
        text: i18n("Previous Note")
        icon.name: "go-up"
        shortcut: "Alt+Up"
        enabled: root.inFront
        onTriggered: AppModel.step(-1)
    }
    readonly property Command back: Command {
        text: i18n("Back")
        icon.name: "go-previous"
        shortcut: "Alt+Left"
        onTriggered: root.window.goBack()
    }

    readonly property Command edit: Command {
        text: root.window.editing ? i18n("Done Editing") : i18n("Edit")
        icon.name: root.window.editing ? "dialog-ok" : "document-edit"
        shortcut: "Ctrl+E"
        enabled: root.live && !root.note.list
        onTriggered: root.window.editing = !root.window.editing
    }
    readonly property Command shopping: Command {
        text: root.window.shopping ? i18n("Done Shopping") : i18n("Shopping View")
        icon.name: "view-fullscreen"
        shortcut: "Ctrl+Shift+G"
        enabled: root.isList
        onTriggered: root.window.shopping = !root.window.shopping
    }
    readonly property Command pin: Command {
        text: root.note.pinned ? i18n("Unpin") : i18n("Pin")
        icon.name: root.note.pinned ? "window-unpin" : "window-pin"
        shortcut: "Ctrl+Shift+P"
        enabled: root.live
        onTriggered: AppModel.run("pin", { id: root.note.key, on: !root.note.pinned })
    }
    readonly property Command remind: Command {
        text: i18n("Remind Me…")
        icon.name: "appointment-reminder"
        shortcut: "Ctrl+Shift+R"
        enabled: root.live
        onTriggered: root.window.panels.remind(null)
    }
    readonly property Command labels: Command {
        text: i18n("Labels…")
        icon.name: "tag"
        shortcut: "Ctrl+Shift+L"
        enabled: root.live
        onTriggered: root.window.panels.labels()
    }
    readonly property Command color: Command {
        text: i18n("Color…")
        icon.name: "color-management"
        shortcut: "Ctrl+Shift+C"
        enabled: root.live
        onTriggered: root.window.panels.color()
    }
    readonly property Command share: Command {
        text: i18n("Share…")
        icon.name: "document-share"
        shortcut: "Ctrl+Shift+S"
        enabled: root.live
        onTriggered: root.window.panels.share()
    }
    readonly property Command versions: Command {
        text: i18n("Earlier Versions…")
        icon.name: "view-history"
        shortcut: "Ctrl+Shift+H"
        enabled: root.live
        onTriggered: root.window.panels.versions()
    }
    readonly property Command turn: Command {
        text: root.note.list ? i18n("Turn into a Note") : i18n("Turn into a List")
        icon.name: root.note.list ? "view-list-text" : "view-list-details"
        enabled: root.live
        onTriggered: {
            root.window.editing = false
            root.window.shopping = false
            AppModel.run(root.note.list ? "toText" : "toList", { id: root.note.key })
        }
    }
    readonly property Command archive: Command {
        text: root.note.archived ? i18n("Take out of the Archive") : i18n("Archive")
        icon.name: root.note.archived ? "archive-extract" : "archive-insert"
        shortcut: "Ctrl+Shift+A"
        enabled: root.live
        onTriggered: root.window.archive(root.note)
    }
    readonly property Command trash: Command {
        text: root.note.mine === false ? i18n("Leave") : i18n("Move to the Trash")
        icon.name: "user-trash"
        shortcut: "Ctrl+Shift+Del"
        enabled: root.live
        onTriggered: root.window.trash(root.note)
    }
    readonly property Command restore: Command {
        text: i18n("Restore")
        icon.name: "edit-undo"
        visible: enabled
        enabled: root.hasNote && !!root.note.trashed && root.note.mine
        onTriggered: AppModel.run("restore", { id: root.note.key })
    }
    readonly property Command deleteNote: Command {
        text: i18n("Delete for Good…")
        icon.name: "edit-delete"
        visible: enabled
        enabled: root.hasNote && !!root.note.trashed && root.note.mine
        onTriggered: root.window.panels.confirm(i18n("Delete this note for good?"), i18n("This can’t be undone."), i18n("Delete"), () => {
            const id = root.note.key
            AppModel.show("")
            AppModel.run("delete", { id: id })
        })
    }

    readonly property Command check: Command {
        text: root.item?.checked ? i18n("Uncheck") : i18n("Check")
        icon.name: "checkbox"
        shortcut: "Ctrl+D"
        enabled: root.item !== null
        onTriggered: root.window.check(root.item)
    }
    readonly property Command editItem: Command {
        text: i18n("Edit Item…")
        icon.name: "document-edit"
        shortcut: "Ctrl+Shift+I"
        enabled: root.item !== null
        onTriggered: root.window.panels.item(root.item.key)
    }
    readonly property Command itemUp: Command {
        text: i18n("Move Up")
        icon.name: "arrow-up"
        shortcut: "Ctrl+Shift+Up"
        enabled: root.item !== null && !root.item.checked
        onTriggered: AppModel.run("nudge", { item: root.item.key, down: false })
    }
    readonly property Command itemDown: Command {
        text: i18n("Move Down")
        icon.name: "arrow-down"
        shortcut: "Ctrl+Shift+Down"
        enabled: root.item !== null && !root.item.checked
        onTriggered: AppModel.run("nudge", { item: root.item.key, down: true })
    }
    readonly property Command indent: Command {
        text: i18n("Indent")
        icon.name: "format-indent-more"
        shortcut: "Ctrl+]"
        enabled: root.item !== null && !root.item.checked && !root.item.sub
        onTriggered: AppModel.run("indent", { item: root.item.key, on: true })
    }
    readonly property Command outdent: Command {
        text: i18n("Outdent")
        icon.name: "format-indent-less"
        shortcut: "Ctrl+["
        enabled: root.item !== null && !root.item.checked && root.item.sub
        onTriggered: AppModel.run("indent", { item: root.item.key, on: false })
    }
    readonly property Command remindItem: Command {
        text: i18n("Remind Me of It…")
        icon.name: "appointment-reminder"
        enabled: root.item !== null
        onTriggered: root.window.panels.remind(root.item)
    }
    readonly property Command deleteItem: Command {
        text: i18n("Delete Item")
        icon.name: "edit-delete"
        enabled: root.item !== null
        onTriggered: root.window.deleteItem(root.item)
    }
    readonly property Command newSection: Command {
        text: i18n("New Section…")
        icon.name: "list-add"
        enabled: root.isList
        onTriggered: root.window.panels.name(i18n("New section"), "", i18n("Such as Dairy"), name => AppModel.run("addSection", { note: root.note.key, name: name }))
    }

    readonly property Command grid: Command {
        text: i18n("Show as a Grid")
        icon.name: "view-grid"
        shortcut: "Ctrl+G"
        checkable: true
        checked: !!AppModel.settings.grid
        enabled: root.inFront
        onTriggered: {
            AppModel.run("set", { grid: !AppModel.settings.grid })
            checked = Qt.binding(() => !!AppModel.settings.grid)
        }
    }
    readonly property Command settings: Command {
        text: i18n("Settings")
        icon.name: "settings-configure"
        shortcut: "Ctrl+Shift+,"
        enabled: root.inFront
        onTriggered: root.window.openSettings()
    }
    readonly property Command menuBar: Command {
        text: i18n("Show Menu Bar")
        icon.name: "show-menu"
        shortcut: "Ctrl+M"
        checkable: true
        checked: AppModel.showMenuBar
        onTriggered: {
            AppModel.showMenuBar = !AppModel.showMenuBar
            checked = Qt.binding(() => AppModel.showMenuBar)
        }
    }
    readonly property Command sidebar: Command {
        text: i18n("Show Sidebar")
        icon.name: "sidebar-expand-left"
        shortcut: "F9"
        enabled: root.window.signedIn
        checkable: true
        checked: root.window.globalDrawer.drawerOpen
        onTriggered: {
            root.window.globalDrawer.drawerOpen = !root.window.globalDrawer.drawerOpen
            checked = Qt.binding(() => root.window.globalDrawer.drawerOpen)
        }
    }
    readonly property Command about: Command {
        text: i18n("About Memillo")
        icon.name: "help-about"
        onTriggered: root.window.panels.about()
    }

    // A menu or dialog has Escape for itself; so has a box that's typed in, see TextBox.
    Shortcut {
        sequences: ["Escape", "Back"]
        enabled: root.window.noteOpen || root.window.signingIn || root.window.pageStack.layers.depth > 1
        onActivated: root.window.goBack()
    }
    Shortcut { sequences: ["Ctrl+R", "Refresh"]; onActivated: root.refresh.trigger() }
    Shortcut { sequences: ["Ctrl+W"]; onActivated: root.window.close() }
    Shortcut { sequences: ["F10"]; onActivated: root.window.openMenu() }
}
