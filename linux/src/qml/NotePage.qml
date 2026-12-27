// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** The open note: a text to read or write, or a list. */
Kirigami.Page {
    id: root

    required property var window
    readonly property var commands: window.commands
    readonly property var note: AppModel.note
    readonly property var line: body.item?.line ?? null

    function takeFocus() { body.item?.takeFocus() }

    title: window.shopping ? note.title || i18n("Untitled") : ""
    padding: 0
    Kirigami.Theme.colorSet: Kirigami.Theme.View
    Kirigami.Theme.inherit: false
    background: Rectangle { color: Tints.paper(root.note.color ?? "", Kirigami.Theme.backgroundColor) }

    actions: [
        Kirigami.Action {
            visible: !root.window.pageStack.wideMode
            displayHint: Kirigami.DisplayHint.IconOnly
            text: i18n("Back")
            icon.name: "go-previous"
            onTriggered: root.window.goBack()
        },
        Kirigami.Action { visible: !!root.note.key && !root.note.list && !root.note.trashed; text: root.commands.edit.text; icon.name: root.commands.edit.icon.name; onTriggered: root.commands.edit.trigger() },
        Kirigami.Action { visible: root.commands.isList; text: root.commands.shopping.text; icon.name: root.commands.shopping.icon.name; onTriggered: root.commands.shopping.trigger() },
        Extra { of: root.commands.restore; visible: of.enabled; displayHint: Kirigami.DisplayHint.KeepVisible },
        Extra { of: root.commands.deleteNote; visible: of.enabled; displayHint: Kirigami.DisplayHint.KeepVisible },
        Extra { of: root.commands.remind; displayHint: Kirigami.DisplayHint.IconOnly },
        Extra { of: root.commands.share; displayHint: Kirigami.DisplayHint.IconOnly },
        Extra { of: root.commands.pin; displayHint: Kirigami.DisplayHint.IconOnly },
        Extra { of: root.commands.color },
        Extra { of: root.commands.labels },
        Extra { of: root.commands.newSection; visible: root.commands.isList },
        Extra { of: root.commands.turn },
        Extra { of: root.commands.versions },
        Extra { of: root.commands.archive },
        Extra { of: root.commands.trash }
    ]
    // Behind the menu button, unless told otherwise; the command itself keeps its shortcut to itself.
    component Extra: Kirigami.Action {
        required property var of
        visible: root.commands.live && !root.window.shopping
        displayHint: Kirigami.DisplayHint.AlwaysHide
        text: of.text
        icon.name: of.icon.name
        onTriggered: of.trigger()
    }

    // Made anew for each note, so that nothing of the last one stays in its boxes.
    Loader {
        id: body
        anchors.fill: parent
        focus: true
        property string key
        property bool list: false
        function follow() {
            const note = AppModel.note
            if ((note.key ?? "") === key && !!note.list === list)
                return
            sourceComponent = null
            key = note.key ?? ""
            list = !!note.list
            sourceComponent = !key ? gone : list ? asList : asText
            // A new one begins with its title.
            if (!AppModel.isNew(key))
                Qt.callLater(root.takeFocus)
        }
        Component.onCompleted: follow()
        Connections {
            target: AppModel
            function onNoteChanged() { body.follow() }
        }
    }
    Component { id: asList; ListBody { window: root.window } }
    Component { id: asText; TextBody { window: root.window } }
    Component {
        id: gone
        Item {
            readonly property var line: null
            function takeFocus() {}
            Kirigami.PlaceholderMessage {
                anchors.centerIn: parent
                width: parent.width - Kirigami.Units.gridUnit * 4
                visible: root.window.noteOpen
                text: i18n("This note was deleted, or is no longer shared with you.")
            }
        }
    }
}
