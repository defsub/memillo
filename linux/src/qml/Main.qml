// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import app.memillo

Kirigami.ApplicationWindow {
    id: root

    title: note.key ? i18nc("A note's title, and the app", "%1 — Memillo", note.title || i18n("Untitled")) : i18n("Memillo")
    width: Kirigami.Units.gridUnit * 64
    height: Kirigami.Units.gridUnit * 42
    minimumWidth: Kirigami.Units.gridUnit * 20
    minimumHeight: Kirigami.Units.gridUnit * 20

    readonly property bool ready: AppModel.state === AppModel.Ready
    readonly property bool signedIn: ready && AppModel.session.session !== "None"
    /** Signing in again, over the notes that are kept. */
    property bool signingIn: false
    readonly property bool wide: width > Kirigami.Units.gridUnit * 48
    readonly property var note: AppModel.note
    readonly property bool noteOpen: AppModel.noteId !== ""
    /** The text of the open note is being written, rather than read. */
    property bool editing: false
    /** Large rows and nothing else, for the shop. */
    property bool shopping: false
    readonly property alias commands: commands
    readonly property alias panels: panels

    pageStack.defaultColumnWidth: Kirigami.Units.gridUnit * 20
    pageStack.globalToolBar.style: Kirigami.ApplicationHeaderStyle.ToolBar
    pageStack.globalToolBar.showNavigationButtons: Kirigami.ApplicationHeaderStyle.NoNavigationButtons

    globalDrawer: Sidebar {
        window: root
        modal: !root.wide
        drawerOpen: root.signedIn && root.wide
        enabled: root.signedIn
        handleVisible: root.signedIn && modal
    }
    // Opened or closed by hand, it no longer follows by itself.
    onWideChanged: globalDrawer.drawerOpen = signedIn && wide
    onSignedInChanged: {
        globalDrawer.drawerOpen = signedIn && wide
        showPages()
    }
    onReadyChanged: showPages()
    onSigningInChanged: showPages()

    // Closed, it stays for the reminders if it's to start with the computer too.
    onClosing: {
        AppModel.leaving()
        if (!AppModel.background)
            Qt.quit()
    }
    function comeBack() {
        show()
        raise()
        requestActivate()
    }

    Component.onCompleted: {
        AppModel.keepSize(root)
        showPages()
    }

    property string shown
    function showPages() {
        const now = !ready ? "WaitPage" : !signedIn || signingIn ? "SignInPage" : "ShelfPage"
        if (now === shown)
            return
        shown = now
        while (pageStack.layers.depth > 1)
            pageStack.layers.pop()
        pageStack.clear()
        pageStack.push(Qt.createComponent("app.memillo", now), { window: root })
        if (now === "ShelfPage")
            showNote()
    }
    function showNote() {
        if (shown !== "ShelfPage")
            return
        editing = AppModel.isNew(AppModel.noteId) && !note.list
        shopping = false
        if (!noteOpen) {
            pageStack.pop(pageStack.get(0))
            pageStack.get(0).takeFocus()
        } else if (pageStack.depth === 1) {
            pageStack.push(Qt.createComponent("app.memillo", "NotePage"), { window: root })
        } else {
            pageStack.currentIndex = 1
        }
    }

    function openSettings() {
        if (pageStack.layers.depth === 1)
            pageStack.layers.push(Qt.createComponent("app.memillo", "SettingsPage"), { window: root })
    }
    /** To the shelf, where a note covers it. */
    function goHome() {
        while (pageStack.layers.depth > 1)
            pageStack.layers.pop()
        if (!pageStack.wideMode)
            AppModel.show("")
    }
    function openMenu() {
        if (AppModel.showMenuBar)
            menuBar.itemAt(0).click()
        else if (signedIn) {
            globalDrawer.drawerOpen = true
            globalDrawer.openMenu()
        }
    }
    function goBack() {
        if (pageStack.layers.depth > 1)
            pageStack.layers.pop()
        else if (shopping)
            shopping = false
        else if (editing)
            editing = false
        else if (signingIn)
            signingIn = false
        else if (noteOpen)
            AppModel.show("")
        else if (AppModel.query)
            AppModel.query = ""
    }

    /** What the last message's button takes back; also Undo does. */
    property var last: null
    /** Something to tell, with `undo`, a number the core gave, to take it back. */
    function say(text, undo) {
        if (!undo) {
            showPassiveNotification(text)
            return
        }
        last = undo
        showPassiveNotification(text, 7000, i18n("Undo"), () => takeBack(undo))
    }
    function takeBack(undo) {
        hidePassiveNotification()
        AppModel.run("undo", { undo: undo })
        if (last === undo)
            last = null
    }
    function check(item) {
        const undo = AppModel.run("check", { item: item.key, on: !item.checked })
        if (!item.checked)
            say(i18n("Checked: %1", short(item.text)), undo)
        else
            last = undo
    }
    function deleteItem(item) {
        say(i18n("Deleted: %1", short(item.text)), AppModel.run("deleteItem", { item: item.key }))
    }
    function archive(note) {
        const undo = AppModel.run("archive", { id: note.key, on: !note.archived })
        if (!note.archived && AppModel.noteId === note.key)
            AppModel.show("")
        say(note.archived ? i18n("Taken out of the archive.") : i18n("Archived."), undo)
    }
    /** Someone else's note is left instead. */
    function trash(note) {
        if (AppModel.noteId === note.key)
            AppModel.show("")
        if (note.mine) {
            say(i18n("Moved to the trash."), AppModel.run("trash", { id: note.key }))
        } else {
            AppModel.run("leave", { id: note.key })
            say(i18n("You left the note."))
        }
    }
    function short(text) {
        return text.length > 60 ? text.slice(0, 60) + "…" : text
    }

    Connections {
        target: AppModel
        function onNoteIdChanged() { root.showNote() }
        function onSessionChanged() { if (AppModel.session.session === "Open") root.signingIn = false }
        function onMessage(text) { root.say(text) }
    }

    Commands {
        id: commands
        window: root
    }
    Panels {
        id: panels
        window: root
    }
    // Shows the reminders. Apart, so that the app also runs where KDE's module for it is missing.
    Loader {
        source: "Notifier.qml"
        onLoaded: item.window = root
        onStatusChanged: if (status === Loader.Error) console.warn("Reminders can't be shown: is qml6-module-org-kde-notifications installed?")
    }

    menuBar: Controls.MenuBar {
        visible: AppModel.showMenuBar

        Controls.Menu {
            title: i18n("&File")
            Controls.MenuItem { action: commands.newNote }
            Controls.MenuItem { action: commands.newList }
            Controls.MenuSeparator {}
            Controls.MenuItem { action: commands.refresh }
            Controls.MenuSeparator {}
            Controls.MenuItem { action: commands.quit }
        }
        Controls.Menu {
            title: i18n("&Edit")
            Controls.MenuItem { action: commands.undo }
            Controls.MenuSeparator {}
            Controls.MenuItem { action: commands.search }
        }
        GoMenu { commands: root.commands }
        NoteMenu { commands: root.commands }
        ItemMenu { commands: root.commands }
        Controls.Menu {
            title: i18n("&Settings")
            Controls.MenuItem { action: commands.sidebar }
            Controls.MenuItem { action: commands.menuBar }
            Controls.MenuItem { action: commands.grid }
            Controls.MenuItem { action: commands.settings }
        }
        Controls.Menu {
            title: i18n("&Help")
            Controls.MenuItem { action: commands.about }
        }
    }

    // The mouse's own button.
    MouseArea {
        anchors.fill: parent
        z: 1000
        acceptedButtons: Qt.BackButton
        onClicked: root.goBack()
    }
}
