// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** The cards of a place, or what was searched for: in columns, or below each other where a note is beside them. */
Kirigami.Page {
    id: root

    required property var window
    readonly property var commands: window.commands
    readonly property bool grid: !!AppModel.settings.grid && !window.noteOpen
    readonly property var view: grid ? cells : rows

    title: AppModel.query ? i18n("Search") : ({ home: i18n("Notes"), reminders: i18n("Reminders"), archive: i18n("Archive"), trash: i18n("Trash") })[AppModel.place]
        ?? AppModel.labels.find(l => l.key === AppModel.place)?.name ?? i18n("Deleted label")
    padding: 0
    Kirigami.Theme.colorSet: Kirigami.Theme.View
    Kirigami.Theme.inherit: false
    Kirigami.ColumnView.fillWidth: !window.noteOpen

    actions: [commands.newList, commands.newNote, emptyTrash]
    Kirigami.Action {
        id: emptyTrash
        text: i18n("Empty")
        icon.name: "trash-empty"
        visible: AppModel.place === "trash" && !AppModel.query && AppModel.shelf.count > 0
        onTriggered: root.window.panels.confirm(i18n("Empty the trash?"), i18n("Your notes in it are deleted for good. This can’t be undone."), i18n("Delete"), () => {
            if (AppModel.note.trashed)
                AppModel.show("")
            AppModel.run("emptyTrash")
        })
    }

    function find() {
        search.forceActiveFocus(Qt.ShortcutFocusReason)
        search.selectAll()
    }
    function takeFocus() {
        if (!search.activeFocus)
            view.forceActiveFocus()
    }
    Component.onCompleted: Qt.callLater(takeFocus)

    // Where the open note is, however it was opened.
    function follow() {
        const at = AppModel.shelf.find(AppModel.noteId)
        if (at < 0)
            return
        rows.currentIndex = at
        cells.currentIndex = at
        view.positionViewAtIndex(at, ListView.Contain)
    }
    onGridChanged: Qt.callLater(follow)
    Connections {
        target: AppModel.shelf
        // One that was just made comes a moment later.
        function onCountChanged() { if (AppModel.isNew(AppModel.noteId)) root.follow() }
    }
    Connections {
        target: AppModel
        function onNoteIdChanged() { root.follow() }
        function onPlaceChanged() { rows.currentIndex = cells.currentIndex = 0 }
    }

    header: ColumnLayout {
        spacing: 0

        Kirigami.InlineMessage {
            Layout.fillWidth: true
            position: Kirigami.InlineMessage.Header
            visible: AppModel.session.session === "Ended"
            type: Kirigami.MessageType.Warning
            text: i18n("This device was signed out. Your notes and unsent changes are still here.")
            actions: Kirigami.Action { text: i18n("Sign In"); onTriggered: root.window.signingIn = true }
        }
        Kirigami.InlineMessage {
            Layout.fillWidth: true
            position: Kirigami.InlineMessage.Header
            visible: !!AppModel.status.unsaved
            type: Kirigami.MessageType.Error
            text: i18n("Changes can’t be saved: the disk may be full. Don’t close the app until they are.")
        }
        Repeater {
            model: AppModel.notices

            Kirigami.InlineMessage {
                id: notice
                required property var modelData
                readonly property string about: modelData.title ? "“" + modelData.title + "”" : i18n("a note")
                Layout.fillWidth: true
                position: Kirigami.InlineMessage.Header
                visible: true
                type: modelData.what === "Copied" ? Kirigami.MessageType.Information : Kirigami.MessageType.Warning
                text: ({
                    Copied: i18n("Someone else changed the same text. Yours is in a note of its own: %1.", about),
                    Gone: i18n("A change couldn’t be made: the note was deleted, or is no longer shared with you."),
                    Denied: i18n("A change to %1 wasn’t made: only its owner may do that.", about)
                })[modelData.what] ?? i18n("A change to %1 wasn’t made. The server said: %2.", about, modelData.message)
                actions: [
                    Kirigami.Action {
                        text: i18n("Show")
                        visible: notice.modelData.what === "Copied"
                        onTriggered: AppModel.show(notice.modelData.note)
                    },
                    Kirigami.Action {
                        text: i18n("OK")
                        onTriggered: AppModel.run("dismiss", { id: notice.modelData.key })
                    }
                ]
            }
        }
        Kirigami.SearchField {
            id: search
            Layout.fillWidth: true
            Layout.margins: Kirigami.Units.smallSpacing
            placeholderText: i18n("Search all notes")
            onTextChanged: AppModel.query = text.trim()
            Keys.onDownPressed: root.view.forceActiveFocus()
            Keys.onReturnPressed: root.view.forceActiveFocus()
            Keys.onShortcutOverride: event => event.accepted = event.key === Qt.Key_Escape
            Keys.onEscapePressed: {
                text = ""
                root.view.forceActiveFocus()
            }
            Connections {
                target: AppModel
                function onQueryChanged() { if (!AppModel.query) search.text = "" }
            }
        }
    }

    component Cell: NoteCard {
        window: root.window
        width: GridView.view?.cellWidth ?? ListView.view?.width ?? 0
        highlighted: GridView.isCurrentItem || ListView.isCurrentItem
        focused: highlighted && root.view.activeFocus
        onClicked: {
            root.view.currentIndex = index
            AppModel.show(row.key)
        }
    }

    // One of the two at a time has the cards.
    Controls.ScrollView {
        anchors.fill: parent
        visible: root.grid
        Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

        GridView {
            id: cells
            model: root.grid ? AppModel.shelf : null
            clip: true
            activeFocusOnTab: true
            keyNavigationEnabled: true
            leftMargin: Kirigami.Units.smallSpacing
            rightMargin: leftMargin
            readonly property real space: width - leftMargin * 2
            cellWidth: space / Math.max(1, Math.floor(space / (Kirigami.Units.gridUnit * 13)))
            cellHeight: Kirigami.Units.gridUnit * 10
            delegate: Cell { height: cells.cellHeight }
            Keys.onReturnPressed: root.openCurrent()
            Keys.onEnterPressed: root.openCurrent()
            Keys.onDeletePressed: root.trashCurrent()
        }
    }
    Controls.ScrollView {
        anchors.fill: parent
        visible: !root.grid
        Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

        ListView {
            id: rows
            model: root.grid ? null : AppModel.shelf
            clip: true
            activeFocusOnTab: true
            keyNavigationEnabled: true
            leftMargin: 0
            delegate: Cell { height: Math.min(implicitHeight, Kirigami.Units.gridUnit * 12) }
            Keys.onReturnPressed: root.openCurrent()
            Keys.onEnterPressed: root.openCurrent()
            Keys.onDeletePressed: root.trashCurrent()
        }
    }

    function openCurrent() {
        const card = AppModel.shelf.at(view.currentIndex)
        if (!card.key)
            return
        AppModel.show(card.key)
    }
    function trashCurrent() {
        const card = AppModel.shelf.at(view.currentIndex)
        if (card.key && !card.trashed)
            window.trash(card)
    }

    Controls.BusyIndicator {
        anchors.centerIn: parent
        visible: !AppModel.shelved
    }
    Kirigami.PlaceholderMessage {
        anchors.centerIn: parent
        width: parent.width - Kirigami.Units.gridUnit * 2
        visible: AppModel.shelved && AppModel.shelf.count === 0
        readonly property bool getting: !AppModel.status.loaded && !AppModel.status.offline
        text: AppModel.query ? i18n("Nothing found.") : getting ? i18n("Getting your notes…") : ({
            home: i18n("No notes yet."), reminders: i18n("No reminders are set."), archive: i18n("Nothing is archived."), trash: i18n("The trash is empty.")
        })[AppModel.place] ?? i18n("No notes have this label.")
        explanation: AppModel.query ? "" : AppModel.place === "home" && !getting ? i18n("Make a list or a note with the buttons above.") : AppModel.place === "trash" ? i18n("Notes are deleted after 30 days in it.") : ""
    }
}
