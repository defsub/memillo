// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** Over the checked items: shows or hides them, and unchecks or deletes them all. */
Rectangle {
    id: root

    property int count
    required property var window
    property bool off: false
    property bool highlighted: false

    implicitHeight: content.implicitHeight + Kirigami.Units.largeSpacing
    color: Qt.alpha(Kirigami.Theme.highlightColor, highlighted ? 0.3 : 0)

    RowLayout {
        id: content
        anchors { left: parent.left; right: parent.right; bottom: parent.bottom; leftMargin: Kirigami.Units.largeSpacing; rightMargin: Kirigami.Units.largeSpacing }

        Controls.ToolButton {
            icon.name: AppModel.settings.hideChecked ? "go-next-symbolic" : "go-down-symbolic"
            text: i18n("Checked (%1)", root.count)
            onClicked: AppModel.run("set", { hideChecked: !AppModel.settings.hideChecked })
        }
        Item { Layout.fillWidth: true }
        Controls.ToolButton {
            visible: !root.off
            icon.name: "overflow-menu"
            display: Controls.AbstractButton.IconOnly
            text: i18n("Uncheck or delete all")
            onClicked: menu.popup(this, 0, height)

            Controls.Menu {
                id: menu
                Controls.MenuItem {
                    text: i18n("Uncheck All")
                    icon.name: "edit-undo"
                    onTriggered: {
                        const count = root.count
                        root.window.say(i18np("%1 item unchecked.", "%1 items unchecked.", count), AppModel.run("uncheckAll", { note: AppModel.note.key }))
                    }
                }
                Controls.MenuItem {
                    text: i18n("Delete Checked")
                    icon.name: "edit-delete"
                    onTriggered: {
                        const count = root.count
                        root.window.say(i18np("%1 item deleted.", "%1 items deleted.", count), AppModel.run("deleteChecked", { note: AppModel.note.key }))
                    }
                }
            }
        }
    }
}
