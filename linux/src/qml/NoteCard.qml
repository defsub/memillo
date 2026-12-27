// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import QtQuick.Templates as T
import org.kde.kirigami as Kirigami
import app.memillo

/** A note on the shelf: its title, and how it begins. */
T.ItemDelegate {
    id: root

    required property var row
    required property int index
    property var window
    property bool focused: false

    implicitHeight: content.implicitHeight + topPadding + bottomPadding + topInset + bottomInset
    topInset: Kirigami.Units.smallSpacing
    bottomInset: topInset
    leftInset: topInset
    rightInset: topInset
    padding: Kirigami.Units.largeSpacing + topInset
    focusPolicy: Qt.NoFocus
    text: row.title || row.text || i18n("Untitled")
    Accessible.description: [row.items.map(i => i.text).join(", "), row.others.length ? i18n("shared with %1", row.others.join(", ")) : ""].filter(s => s).join("; ")

    background: Rectangle {
        radius: Kirigami.Units.cornerRadius * 1.5
        color: Tints.paper(root.row.color, Kirigami.Theme.backgroundColor)
        border.width: root.highlighted && (root.focused || root.window.noteOpen) ? 2 : 1
        border.color: root.highlighted && (root.focused || root.window.noteOpen) ? Kirigami.Theme.highlightColor
            : Tints.edge(root.row.color, Kirigami.Theme.backgroundColor, Kirigami.ColorUtils.linearInterpolation(Kirigami.Theme.backgroundColor, Kirigami.Theme.textColor, root.hovered ? 0.4 : 0.2))
    }

    contentItem: Item {
        clip: true

        ColumnLayout {
            id: content
            width: parent.width
            spacing: Kirigami.Units.smallSpacing

            RowLayout {
                visible: !!root.row.title || root.row.pinned
                Kirigami.Heading {
                    Layout.fillWidth: true
                    level: 4
                    text: root.row.title
                    textFormat: Text.PlainText
                    font.weight: Font.DemiBold
                    elide: Text.ElideRight
                    wrapMode: Text.Wrap
                    maximumLineCount: 2
                }
                Kirigami.Icon {
                    Layout.alignment: Qt.AlignTop
                    visible: root.row.pinned
                    source: "window-pin"
                    implicitWidth: Kirigami.Units.iconSizes.small
                    implicitHeight: implicitWidth
                }
            }
            // The foot first gets its room, so that a long note doesn't push it out of a card of a fixed height.
            Controls.Label {
                Layout.fillWidth: true
                visible: text !== ""
                text: root.row.text
                textFormat: Text.PlainText
                wrapMode: Text.Wrap
                elide: Text.ElideRight
                maximumLineCount: root.row.items.length ? 2 : 6
            }
            Repeater {
                model: root.row.items

                RowLayout {
                    required property var modelData
                    Layout.leftMargin: modelData.sub ? Kirigami.Units.gridUnit : 0
                    spacing: Kirigami.Units.smallSpacing
                    Rectangle {
                        implicitWidth: Kirigami.Units.gridUnit * 0.65
                        implicitHeight: implicitWidth
                        radius: 2
                        color: "transparent"
                        border.color: Kirigami.Theme.disabledTextColor
                    }
                    Controls.Label {
                        Layout.fillWidth: true
                        text: modelData.text
                        textFormat: Text.PlainText
                        elide: Text.ElideRight
                        maximumLineCount: 1
                    }
                }
            }
            Controls.Label {
                Layout.fillWidth: true
                readonly property var parts: [root.row.more ? i18n("%1 more", root.row.more) : "", root.row.checked ? i18n("%1 checked", root.row.checked) : ""].filter(s => s)
                visible: parts.length > 0
                text: parts.join(", ")
                color: Kirigami.Theme.disabledTextColor
                font: Kirigami.Theme.smallFont
                elide: Text.ElideRight
            }
            Flow {
                Layout.fillWidth: true
                spacing: Kirigami.Units.largeSpacing
                visible: root.row.reminder > 0 || root.row.labels.length > 0 || root.row.others.length > 0
                Chip { visible: root.row.reminder > 0; icon: "appointment-reminder"; text: AppModel.now ? AppModel.timeWords(root.row.reminder) : "" }
                Chip { visible: root.row.others.length > 0; icon: "system-users"; text: root.row.others.join(", ") }
                Repeater {
                    model: root.row.labels
                    Chip { required property string modelData; icon: "tag"; text: modelData }
                }
            }
        }
    }

    TapHandler {
        acceptedButtons: Qt.RightButton
        onTapped: menu.createObject(root).popup()
    }
    Component {
        id: menu

        Controls.Menu {
            onClosed: destroy(1000)
            Controls.MenuItem {
                visible: !root.row.trashed
                height: visible ? implicitHeight : 0
                text: root.row.pinned ? i18n("Unpin") : i18n("Pin")
                icon.name: "window-pin"
                onTriggered: AppModel.run("pin", { id: root.row.key, on: !root.row.pinned })
            }
            Controls.MenuItem {
                visible: !root.row.trashed
                height: visible ? implicitHeight : 0
                text: root.row.archived ? i18n("Take out of the Archive") : i18n("Archive")
                icon.name: "archive-insert"
                onTriggered: root.window.archive(root.row)
            }
            Controls.MenuItem {
                visible: !root.row.trashed
                height: visible ? implicitHeight : 0
                text: root.row.mine ? i18n("Move to the Trash") : i18n("Leave")
                icon.name: "user-trash"
                onTriggered: root.window.trash(root.row)
            }
            Controls.MenuItem {
                visible: root.row.trashed && root.row.mine
                height: visible ? implicitHeight : 0
                text: i18n("Restore")
                icon.name: "edit-undo"
                onTriggered: AppModel.run("restore", { id: root.row.key })
            }
        }
    }
}
