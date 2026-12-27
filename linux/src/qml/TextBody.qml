// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** A note that is a text. */
FocusScope {
    id: root

    required property var window
    readonly property var note: AppModel.note
    readonly property var line: null
    readonly property bool editing: window.editing && !note.trashed

    function takeFocus() {
        if (editing)
            writing.item?.box.forceActiveFocus()
        else
            reading.forceActiveFocus()
    }
    Component.onCompleted: if (AppModel.isNew(note.key)) Qt.callLater(() => title.forceActiveFocus())
    onEditingChanged: Qt.callLater(takeFocus)

    ColumnLayout {
        anchors.fill: parent
        spacing: 0

        TitleBox {
            id: title
            Layout.fillWidth: true
            KeyNavigation.tab: root.editing ? writing.item?.box ?? null : reading
            onEntered: {
                root.window.editing = true
                Qt.callLater(root.takeFocus)
            }
        }

        Controls.ScrollView {
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: !root.editing
            Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

            Flickable {
                id: reading
                contentHeight: read.height
                activeFocusOnTab: true
                clip: true
                function by(way) { contentY = Math.max(0, Math.min(contentHeight - height, contentY + way)) }
                Keys.onDownPressed: by(60)
                Keys.onUpPressed: by(-60)
                Keys.onSpacePressed: by(height * 0.9)
                Keys.onPressed: event => {
                    if (event.key === Qt.Key_PageDown || event.key === Qt.Key_PageUp) {
                        by(height * (event.key === Qt.Key_PageDown ? 0.9 : -0.9))
                        event.accepted = true
                    }
                }
                Keys.onReturnPressed: if (!root.note.trashed) root.window.editing = true

                TapHandler {
                    onDoubleTapped: if (!root.note.trashed) root.window.editing = true
                }

                ColumnLayout {
                    id: read
                    width: reading.width
                    spacing: Kirigami.Units.largeSpacing

                    Blocks {
                        Layout.fillWidth: true
                        Layout.leftMargin: Kirigami.Units.gridUnit
                        Layout.rightMargin: Kirigami.Units.gridUnit
                        blocks: root.editing ? [] : AppModel.run("blocks", { text: root.note.body ?? "" }) ?? []
                        off: !!root.note.trashed
                        onTicked: (line, on) => AppModel.run("tick", { id: root.note.key, line: line, on: on })
                    }
                    Controls.Label {
                        Layout.leftMargin: Kirigami.Units.gridUnit
                        visible: !root.note.body && !root.note.trashed
                        text: i18n("Nothing is written yet. Press Enter to begin.")
                        color: Kirigami.Theme.disabledTextColor
                    }
                    Foot { Layout.fillWidth: true }
                }
            }
        }

        Loader {
            id: writing
            Layout.fillWidth: true
            Layout.fillHeight: true
            visible: root.editing
            active: root.editing

            sourceComponent: ColumnLayout {
                readonly property alias box: box
                spacing: 0

                Kirigami.ActionToolBar {
                    Layout.fillWidth: true
                    Layout.leftMargin: Kirigami.Units.largeSpacing
                    alignment: Qt.AlignLeft
                    display: Controls.Button.IconOnly
                    actions: [
                        Kirigami.Action { text: i18n("Bold"); icon.name: "format-text-bold"; shortcut: "Ctrl+B"; onTriggered: box.wrap("**") },
                        Kirigami.Action { text: i18n("Italic"); icon.name: "format-text-italic"; shortcut: "Ctrl+I"; onTriggered: box.wrap("*") },
                        Kirigami.Action { text: i18n("Heading"); icon.name: "format-font-size-more"; shortcut: "Ctrl+Alt+1"; onTriggered: box.prefix("## ") },
                        Kirigami.Action { text: i18n("List"); icon.name: "format-list-unordered"; shortcut: "Ctrl+Alt+L"; onTriggered: box.prefix("- ") },
                        Kirigami.Action { text: i18n("Checkbox"); icon.name: "checkbox"; shortcut: "Ctrl+Alt+C"; onTriggered: box.prefix("- [ ] ") },
                        Kirigami.Action { text: i18n("Quote"); icon.name: "format-text-blockquote"; shortcut: "Ctrl+Alt+Q"; onTriggered: box.prefix("> ") },
                        Kirigami.Action { text: i18n("Code"); icon.name: "format-text-code"; shortcut: "Ctrl+Alt+K"; onTriggered: box.wrap("`") },
                        Kirigami.Action { text: i18n("Link"); icon.name: "insert-link"; shortcut: "Ctrl+K"; onTriggered: box.wrap("[", "](https://)") }
                    ]
                }
                Kirigami.InlineMessage {
                    Layout.fillWidth: true
                    visible: box.tooLong
                    type: Kirigami.MessageType.Error
                    text: i18n("This text is too long to save. The end isn’t saved.")
                }
                Controls.ScrollView {
                    Layout.fillWidth: true
                    Layout.fillHeight: true
                    Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

                    TextBox {
                        id: box
                        field: "text"
                        leftPadding: Kirigami.Units.gridUnit
                        rightPadding: Kirigami.Units.gridUnit
                        placeholderText: i18n("Text")
                        onLeave: root.window.editing = false
                    }
                }
            }
        }
    }
}
