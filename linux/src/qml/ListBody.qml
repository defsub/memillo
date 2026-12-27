// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** A note that is a list: items to check off, in sections. */
FocusScope {
    id: root

    required property var window
    readonly property var note: AppModel.note
    readonly property bool off: !!note.trashed
    readonly property bool shopping: window.shopping
    readonly property var line: list.currentItem?.row ?? null

    function takeFocus() {
        if (list.currentIndex < 0 && list.count > 0)
            list.currentIndex = 0
        list.forceActiveFocus()
    }
    Component.onCompleted: if (AppModel.isNew(note.key)) Qt.callLater(() => title.forceActiveFocus())

    /** After a row was dragged to `at`: where that is among the open lines. */
    function drop(at) {
        const lines = Array.from({ length: AppModel.lines.count }, (none, i) => AppModel.lines.at(i))
        const item = lines[at]
        const stays = l => l.key !== item.key && !(l.sub && l.parent === item.key) && l.kind !== "checkedHead" && !l.checked
        const above = lines.slice(0, at).filter(stays)
        const next = lines.slice(at + 1).find(stays)
        // Between two that are under another, it's under that too; and one that was, stays so if it can.
        const sub = !!next?.sub || item.sub && above.at(-1)?.kind === "item"
        AppModel.run("move", { item: item.key, index: above.length, sub: sub })
    }

    Controls.ScrollView {
        anchors.fill: parent
        Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

        ListView {
            id: list
            model: AppModel.lines
            clip: true
            currentIndex: -1
            activeFocusOnTab: true
            keyNavigationEnabled: true
            // The boxes above stay, however far it's scrolled.
            cacheBuffer: height
            moveDisplaced: Transition { YAnimator { duration: Kirigami.Units.longDuration } }

            Keys.onPressed: event => {
                const item = root.line?.kind === "item" ? root.line : null
                if (event.modifiers & ~Qt.KeypadModifier)
                    return
                switch (event.key) {
                case Qt.Key_Space:
                    if (item && !root.off)
                        root.window.check(item)
                    else if (root.line?.kind === "checkedHead")
                        AppModel.run("set", { hideChecked: !AppModel.settings.hideChecked })
                    break
                case Qt.Key_Return:
                case Qt.Key_Enter:
                    if (item && !root.off)
                        root.window.panels.item(item.key)
                    break
                case Qt.Key_Delete:
                    if (item && !root.off)
                        root.window.deleteItem(item)
                    break
                case Qt.Key_Home:
                    currentIndex = 0
                    break
                case Qt.Key_End:
                    currentIndex = count - 1
                    break
                default:
                    return
                }
                event.accepted = true
            }

            // Only the room for them, and only a moment later: the view makes a second one if the size changes meanwhile.
            header: Item { Component.onCompleted: Qt.callLater(() => height = Qt.binding(() => heading.implicitHeight)) }

            delegate: Loader {
                id: slot
                required property var row
                required property int index
                width: ListView.view.width
                sourceComponent: ({ section: section, item: item, checkedHead: checkedHead })[row.kind]

                Component {
                    id: item
                    ItemRow {
                        row: slot.row
                        index: slot.index
                        view: list
                        window: root.window
                        off: root.off
                        onDropped: at => root.drop(at)
                    }
                }
                Component {
                    id: section
                    SectionRow {
                        row: slot.row
                        window: root.window
                        off: root.off || root.shopping
                        highlighted: slot.ListView.isCurrentItem && list.activeFocus
                        onAdd: adder.addTo(slot.row.key)
                    }
                }
                Component {
                    id: checkedHead
                    CheckedHead {
                        count: slot.row.count
                        window: root.window
                        off: root.off
                        highlighted: slot.ListView.isCurrentItem && list.activeFocus
                    }
                }
            }

            footer: Item { Component.onCompleted: Qt.callLater(() => height = Qt.binding(() => foot.implicitHeight)) }
        }
    }

    ColumnLayout {
        id: heading
        objectName: "heading"
        parent: list.headerItem
        width: list.width
        spacing: 0

        TitleBox {
            id: title
            Layout.fillWidth: true
            visible: !root.shopping
            KeyNavigation.tab: adder.box
            onEntered: adder.takeFocus()
        }
        Blocks {
            Layout.fillWidth: true
            Layout.margins: Kirigami.Units.gridUnit
            visible: !root.shopping && !!root.note.body
            blocks: root.note.body ? AppModel.run("blocks", { text: root.note.body }) : []
            off: root.off
            onTicked: (line, on) => AppModel.run("tick", { id: root.note.key, line: line, on: on })
        }
        Adder {
            id: adder
            Layout.fillWidth: true
            Layout.leftMargin: Kirigami.Units.gridUnit
            Layout.rightMargin: Kirigami.Units.gridUnit
            visible: !root.off && !root.shopping
            window: root.window
            onLeave: root.takeFocus()
        }
    }
    Foot {
        id: foot
        parent: list.footerItem
        width: list.width
    }
}
