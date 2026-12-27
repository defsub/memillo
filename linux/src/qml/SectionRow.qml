// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** The name over a section of a list. */
Rectangle {
    id: root

    property var row
    required property var window
    property bool off: false
    property bool highlighted: false
    signal add()

    implicitHeight: content.implicitHeight + Kirigami.Units.largeSpacing
    color: Qt.alpha(Kirigami.Theme.highlightColor, highlighted ? 0.3 : 0)

    RowLayout {
        id: content
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: Kirigami.Units.gridUnit; rightMargin: Kirigami.Units.largeSpacing }

        Kirigami.Heading {
            Layout.fillWidth: true
            level: 3
            text: root.row.text || i18n("Unnamed")
            textFormat: Text.PlainText
            color: Kirigami.Theme.linkColor
            elide: Text.ElideRight
        }
        Controls.ToolButton {
            visible: !root.off
            icon.name: "list-add"
            display: Controls.AbstractButton.IconOnly
            text: i18n("Add to %1", root.row.text)
            onClicked: root.add()
        }
        Controls.ToolButton {
            visible: !root.off
            icon.name: "overflow-menu"
            display: Controls.AbstractButton.IconOnly
            text: i18n("Change the section %1", root.row.text)
            onClicked: menu.popup(this, 0, height)

            Controls.Menu {
                id: menu
                readonly property int at: AppModel.note.sections?.findIndex(s => s.key === root.row.key) ?? -1
                Controls.MenuItem {
                    text: i18n("Rename…")
                    icon.name: "edit-rename"
                    onTriggered: root.window.panels.name(i18n("Rename section"), root.row.text, i18n("Name"), name => AppModel.run("renameSection", { id: root.row.key, name: name }))
                }
                Controls.MenuItem {
                    text: i18n("Move Up")
                    icon.name: "arrow-up"
                    enabled: menu.at > 0
                    onTriggered: AppModel.run("moveSection", { id: root.row.key, index: menu.at - 1 })
                }
                Controls.MenuItem {
                    text: i18n("Move Down")
                    icon.name: "arrow-down"
                    enabled: menu.at >= 0 && menu.at < (AppModel.note.sections?.length ?? 0) - 1
                    onTriggered: AppModel.run("moveSection", { id: root.row.key, index: menu.at + 1 })
                }
                Controls.MenuItem {
                    text: i18n("Delete, Keep Its Items")
                    icon.name: "edit-delete"
                    onTriggered: AppModel.run("deleteSection", { id: root.row.key })
                }
            }
        }
    }
}
