// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** An item of a list. Only the box checks it; in the shopping view, a click close to it does too. */
Item {
    id: root

    property var row
    property int index
    required property ListView view
    required property var window
    property bool off: false
    readonly property bool large: window.shopping
    signal dropped(int at)

    implicitHeight: cell.implicitHeight

    Controls.ItemDelegate {
        id: cell
        width: root.width
        focusPolicy: Qt.NoFocus
        highlighted: false
        leftPadding: Kirigami.Units.gridUnit * (root.row.sub ? 2.5 : 1)
        rightPadding: Kirigami.Units.largeSpacing
        topPadding: root.large ? Kirigami.Units.largeSpacing : Kirigami.Units.smallSpacing
        bottomPadding: topPadding
        text: root.row.text
        Accessible.checkable: true
        Accessible.checked: !!root.row.checked
        onClicked: {
            root.view.currentIndex = root.index
            if (root.large && !root.off && cell.pressX < cell.leftPadding + words.x)
                root.window.check(root.row)
            else
                root.view.forceActiveFocus()
        }
        onDoubleClicked: if (!root.large && !root.off) root.window.panels.item(root.row.key)

        background: Rectangle {
            readonly property bool current: root.view.currentIndex === root.index
            color: Qt.alpha(Kirigami.Theme.highlightColor, current && root.view.activeFocus ? 0.3 : current || cell.hovered ? 0.1 : 0)
        }

        contentItem: RowLayout {
            spacing: root.large ? Kirigami.Units.gridUnit : Kirigami.Units.largeSpacing

            Controls.CheckBox {
                focusPolicy: Qt.NoFocus
                enabled: !root.off
                scale: root.large ? 1.4 : 1
                checked: !!root.row.checked
                Accessible.name: root.row.text
                onToggled: {
                    root.window.check(root.row)
                    checked = Qt.binding(() => !!root.row.checked)
                }
            }
            ColumnLayout {
                id: words
                Layout.fillWidth: true
                spacing: 0

                Controls.Label {
                    Layout.fillWidth: true
                    text: root.row.text
                    textFormat: Text.PlainText
                    wrapMode: Text.Wrap
                    font.pointSize: Kirigami.Theme.defaultFont.pointSize * (root.large ? 1.5 : 1)
                    font.strikeout: !!root.row.checked
                    opacity: root.row.checked ? 0.6 : 1
                }
                Flow {
                    Layout.fillWidth: true
                    spacing: Kirigami.Units.largeSpacing
                    visible: !!root.row.due || root.row.reminder > 0
                    Chip {
                        visible: !!root.row.due
                        icon: "view-calendar-day"
                        text: AppModel.now && root.row.due ? i18n("due %1", AppModel.dayWords(root.row.due)) : ""
                        color: root.row.due && !root.row.checked && AppModel.isPast(root.row.due) ? Kirigami.Theme.negativeTextColor : Kirigami.Theme.textColor
                    }
                    Chip {
                        visible: root.row.reminder > 0
                        icon: "appointment-reminder"
                        text: AppModel.now ? AppModel.timeWords(root.row.reminder ?? 0) : ""
                        color: Kirigami.Theme.textColor
                    }
                }
            }
            Controls.ToolButton {
                focusPolicy: Qt.NoFocus
                visible: !root.off && !root.large && (cell.hovered || root.view.currentIndex === root.index)
                icon.name: "document-edit"
                display: Controls.AbstractButton.IconOnly
                text: i18n("Edit %1", root.row.text)
                onClicked: root.window.panels.item(root.row.key)
            }
            Kirigami.ListItemDragHandle {
                visible: !root.off && !root.large && !root.row.checked
                listItem: cell
                listView: root.view
                onDragActiveChanged: if (dragActive) AppModel.lines.held = true
                onMoveRequested: (from, to) => AppModel.lines.move(from, to)
                onDropped: (from, to) => {
                    root.dropped(to < 0 ? root.index : to)
                    AppModel.lines.held = false
                }
            }
        }

        TapHandler {
            acceptedButtons: Qt.RightButton
            enabled: !root.off
            onTapped: {
                root.view.currentIndex = root.index
                menu.createObject(cell, { commands: root.window.commands }).popup()
            }
        }
        Component {
            id: menu
            ItemMenu { onClosed: destroy(1000) }
        }
    }
}
