// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** A Markdown text as it reads, as the core's `blocks` has it. */
ColumnLayout {
    id: root

    property var blocks: []
    /** Its checkboxes can't be used. */
    property bool off: false
    signal ticked(int line, bool on)

    spacing: Kirigami.Units.largeSpacing

    Repeater {
        model: root.blocks

        Loader {
            id: slot
            required property var modelData
            Layout.fillWidth: true
            sourceComponent: ({ text: text, heading: text, code: code, rule: rule, quote: quote, items: items, table: table })[modelData.type]

            Component {
                id: text
                Words {
                    html: slot.modelData.html
                    level: slot.modelData.level ?? 0
                }
            }
            Component {
                id: code
                Controls.ScrollView {
                    implicitHeight: words.implicitHeight + (Controls.ScrollBar.horizontal.visible ? Controls.ScrollBar.horizontal.height : 0)
                    background: Rectangle {
                        radius: Kirigami.Units.cornerRadius
                        color: Qt.alpha(Kirigami.Theme.textColor, 0.06)
                    }
                    Controls.TextArea {
                        id: words
                        readOnly: true
                        background: null
                        text: slot.modelData.text
                        textFormat: TextEdit.PlainText
                        wrapMode: TextEdit.NoWrap
                        font: Kirigami.Theme.fixedWidthFont
                    }
                }
            }
            Component {
                id: rule
                Kirigami.Separator {}
            }
            Component {
                id: quote
                RowLayout {
                    spacing: Kirigami.Units.largeSpacing
                    Rectangle {
                        Layout.fillHeight: true
                        implicitWidth: 3
                        color: Qt.alpha(Kirigami.Theme.textColor, 0.25)
                    }
                    Nested {
                        blocks: slot.modelData.blocks
                    }
                }
            }
            Component {
                id: items
                ColumnLayout {
                    spacing: Kirigami.Units.smallSpacing
                    Repeater {
                        model: slot.modelData.items

                        RowLayout {
                            id: entry
                            required property var modelData
                            required property int index
                            spacing: Kirigami.Units.smallSpacing

                            Controls.Label {
                                Layout.alignment: Qt.AlignTop
                                Layout.minimumWidth: Kirigami.Units.gridUnit * 1.2
                                visible: entry.modelData.line < 0
                                horizontalAlignment: Text.AlignRight
                                text: slot.modelData.start < 0 ? "•" : (slot.modelData.start + entry.index) + "."
                            }
                            Controls.CheckBox {
                                Layout.alignment: Qt.AlignTop
                                visible: entry.modelData.line >= 0
                                enabled: !root.off
                                checked: entry.modelData.checked
                                Accessible.name: (entry.modelData.blocks[0]?.html ?? "").replace(/<[^>]*>/g, "")
                                onToggled: root.ticked(entry.modelData.line, checked)
                            }
                            Nested {
                                blocks: entry.modelData.blocks
                            }
                        }
                    }
                }
            }
            Component {
                id: table
                Controls.ScrollView {
                    implicitHeight: grid.implicitHeight + (Controls.ScrollBar.horizontal.visible ? Controls.ScrollBar.horizontal.height : 0)
                    contentWidth: grid.implicitWidth
                    GridLayout {
                        id: grid
                        columns: slot.modelData.columns
                        columnSpacing: 0
                        rowSpacing: 0
                        Repeater {
                            model: {
                                // Loops: what comes from C++ isn't quite an array.
                                const { rows, columns, align } = slot.modelData
                                const cells = []
                                for (let r = 0; r < rows.length; ++r)
                                    for (let c = 0; c < columns; ++c)
                                        cells.push({ html: rows[r][c] ?? "", head: r === 0, align: align[c] ?? "Start" })
                                return cells
                            }

                            Rectangle {
                                required property var modelData
                                Layout.fillWidth: true
                                Layout.fillHeight: true
                                implicitWidth: cell.implicitWidth + Kirigami.Units.largeSpacing * 2
                                implicitHeight: cell.implicitHeight + Kirigami.Units.smallSpacing * 2
                                color: modelData.head ? Qt.alpha(Kirigami.Theme.textColor, 0.06) : "transparent"
                                border.color: Qt.alpha(Kirigami.Theme.textColor, 0.2)
                                Words {
                                    id: cell
                                    anchors { fill: parent; margins: Kirigami.Units.smallSpacing; leftMargin: Kirigami.Units.largeSpacing; rightMargin: Kirigami.Units.largeSpacing }
                                    html: modelData.head ? "<b>" + modelData.html + "</b>" : modelData.html
                                    wrapMode: TextEdit.NoWrap
                                    horizontalAlignment: ({ Start: TextEdit.AlignLeft, Center: TextEdit.AlignHCenter, End: TextEdit.AlignRight })[modelData.align]
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    // A type can't be in itself by name, only by its file.
    component Nested: Loader {
        required property var blocks
        Layout.fillWidth: true
        Component.onCompleted: setSource("Blocks.qml", { blocks: Qt.binding(() => blocks), off: Qt.binding(() => root.off) })
        Connections {
            target: item
            function onTicked(line, on) { root.ticked(line, on) }
        }
    }

    component Words: TextEdit {
        required property string html
        property int level: 0
        readOnly: true
        selectByMouse: true
        activeFocusOnPress: true
        textFormat: TextEdit.RichText
        wrapMode: TextEdit.Wrap
        font.family: Kirigami.Theme.defaultFont.family
        font.pointSize: Kirigami.Theme.defaultFont.pointSize * ([1, 1.8, 1.5, 1.25, 1.1, 1, 1][level] ?? 1)
        font.weight: level > 0 ? Font.Bold : Font.Normal
        color: Kirigami.Theme.textColor
        selectionColor: Kirigami.Theme.highlightColor
        selectedTextColor: Kirigami.Theme.highlightedTextColor
        text: `<style>a { color: ${Kirigami.Theme.linkColor}; }</style>${html}`
        onLinkActivated: link => AppModel.openLink(link)
        Accessible.role: level > 0 ? Accessible.Heading : Accessible.StaticText
        HoverHandler { cursorShape: parent.hoveredLink ? Qt.PointingHandCursor : Qt.IBeamCursor }
        TapHandler {
            acceptedButtons: Qt.RightButton
            onTapped: point => copy.createObject(parent, { link: parent.linkAt(point.position.x, point.position.y) }).popup()
        }
        Component {
            id: copy
            Controls.Menu {
                property string link
                onClosed: destroy(1000)
                Controls.MenuItem { text: i18n("Copy"); icon.name: "edit-copy"; enabled: parent?.selectedText !== ""; onTriggered: AppModel.copy(selectedText) }
                Controls.MenuItem { text: i18n("Copy Link"); icon.name: "edit-link"; enabled: link !== ""; onTriggered: AppModel.copy(link) }
            }
        }
    }
}
