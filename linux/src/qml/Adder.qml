// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** Adds items to the open list, and offers those it had before. Lines that are pasted become an item each. */
ColumnLayout {
    id: root

    required property var window
    readonly property alias box: box
    readonly property var sections: AppModel.note.sections ?? []
    /** Where new items go. */
    property string section
    property int chosen: -1
    property var past: []
    signal leave()

    spacing: 0
    onSectionsChanged: if (!sections.some(s => s.key === section)) section = ""

    function takeFocus() { box.forceActiveFocus() }
    function addTo(to) {
        section = to
        box.forceActiveFocus()
    }
    function look() {
        chosen = -1
        past = box.activeFocus && box.text.trim() ? AppModel.run("suggestions", { note: AppModel.note.key, typed: box.text }) ?? [] : []
    }
    function enter(typed) {
        box.clear()
        const lines = typed.split("\n").filter(l => l.trim())
        // One that's too long for an item is split, not cut.
        if (lines.length > 1 || typed.length > 6000) {
            const count = AppModel.run("addLines", { note: AppModel.note.key, text: lines.join("\n"), section: section })
            window.say(i18np("%1 item added.", "%1 items added.", count))
        } else if (lines.length === 1) {
            add(lines[0])
        }
    }
    function add(text) {
        const to = section
        const note = AppModel.note.key
        const came = AppModel.run("add", { note: note, text: text, section: to })
        if (came?.added === "there")
            window.showPassiveNotification(i18n("“%1” is on the list already.", window.short(came.text)), 7000, i18n("Add Again"), () => AppModel.run("addAgain", { note: note, text: text, section: to }))
    }
    function take(row) {
        box.clear()
        add(row.text)
        box.forceActiveFocus()
    }

    RowLayout {
        spacing: Kirigami.Units.largeSpacing
        // With more than one line, so that what's pasted keeps its lines.
        Controls.TextArea {
            id: box
            Layout.fillWidth: true
            placeholderText: i18n("Add an item")
            textFormat: TextEdit.PlainText
            wrapMode: TextEdit.Wrap
            Accessible.name: placeholderText
            KeyNavigation.priority: KeyNavigation.BeforeItem
            KeyNavigation.tab: root.sections.length ? where : nextItemInFocusChain()
            onActiveFocusChanged: root.look()
            onTextChanged: {
                if (text.includes("\n")) {
                    const typed = text
                    Qt.callLater(() => { if (box.text === typed) root.enter(typed) })
                    return
                }
                root.look()
            }
            // With something in it, Escape is the box's, not the note's.
            Keys.onShortcutOverride: event => event.accepted = event.key === Qt.Key_Escape && text !== ""
            Keys.onPressed: event => {
                const count = root.past.length + 1 // one more, for none
                switch (event.key) {
                case Qt.Key_Return:
                case Qt.Key_Enter:
                    if (root.chosen >= 0)
                        root.take(root.past[root.chosen])
                    else
                        root.enter(text)
                    break
                case Qt.Key_Down:
                    if (!text)
                        root.leave()
                    else
                        root.chosen = (root.chosen + 2) % count - 1
                    break
                case Qt.Key_Up:
                    if (!text)
                        return
                    root.chosen = (root.chosen + count) % count - 1
                    break
                case Qt.Key_Escape:
                    if (text)
                        clear()
                    else
                        root.leave()
                    break
                default:
                    return
                }
                event.accepted = true
            }
        }
        Controls.ComboBox {
            id: where
            visible: root.sections.length > 0
            model: [i18n("No section"), ...root.sections.map(s => s.name)]
            currentIndex: root.sections.findIndex(s => s.key === root.section) + 1
            Accessible.name: i18n("Section for new items")
            onActivated: index => {
                root.section = index > 0 ? root.sections[index - 1].key : ""
                currentIndex = Qt.binding(() => root.sections.findIndex(s => s.key === root.section) + 1)
            }
        }
    }
    Repeater {
        model: root.past

        Controls.ItemDelegate {
            required property var modelData
            required property int index
            Layout.fillWidth: true
            focusPolicy: Qt.NoFocus
            highlighted: root.chosen === index
            text: modelData.text
            onClicked: root.take(modelData)
            contentItem: RowLayout {
                Controls.Label {
                    Layout.fillWidth: true
                    text: modelData.text
                    textFormat: Text.PlainText
                    elide: Text.ElideRight
                }
                Controls.Label {
                    text: modelData.checked ? i18n("checked") : modelData.section
                    textFormat: Text.PlainText
                    font: Kirigami.Theme.smallFont
                    opacity: 0.7
                }
            }
        }
    }
}
