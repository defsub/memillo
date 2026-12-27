// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import app.memillo

/**
 * A box for a note's title or text. Each change is saved at once, and what others write is put in around
 * the cursor.
 */
Controls.TextArea {
    id: root

    /** title or text. */
    required property string field
    /** What's in the box is too long to be saved. */
    property bool tooLong: false
    property int editor: 0
    property bool setting: false

    /** Enter in a title, or Escape. */
    signal leave()

    background: null
    textFormat: TextEdit.PlainText
    wrapMode: TextEdit.Wrap
    readOnly: !!AppModel.note.trashed
    persistentSelection: true

    Component.onCompleted: {
        const edit = AppModel.run("edit", { note: AppModel.note.key, field: field })
        put(edit.text, 0, 0)
        editor = edit.editor
    }
    Component.onDestruction: if (editor) AppModel.run("endEdit", { editor: editor })

    function put(text, start, end) {
        setting = true
        root.text = text
        setting = false
        select(start, end)
    }
    onTextChanged: {
        if (setting || !editor)
            return
        if (field === "title" && text.includes("\n")) {
            // Pasted: a title has one line.
            const at = cursorPosition
            put(text.replace(/\s*\n\s*/g, " "), 0, 0)
            cursorPosition = Math.min(at, length)
        }
        tooLong = !AppModel.run("typed", { editor: editor, text: text })
    }
    function takeIn() {
        // Not while a word is being composed.
        if (!editor || preeditText)
            return
        const now = AppModel.run("incoming", { editor: editor, text: text, start: selectionStart, end: selectionEnd })
        if (now)
            put(now.text, now.start, now.end)
    }
    onPreeditTextChanged: if (!preeditText) Qt.callLater(takeIn)
    Connections {
        target: AppModel
        function onNoteChanged() { root.takeIn() }
    }

    /** What the core's Format gave: in one step, so that it's undone in one. */
    function replace(change) {
        if (!change)
            return false
        remove(change.start, change.end)
        insert(change.start, change.text)
        select(change.from, change.to)
        return true
    }
    function wrap(before, after) { replace(AppModel.run("wrap", { text: text, start: selectionStart, end: selectionEnd, before: before, after: after ?? before })); forceActiveFocus() }
    function prefix(mark) { replace(AppModel.run("prefix", { text: text, start: selectionStart, end: selectionEnd, mark: mark })); forceActiveFocus() }

    Keys.onPressed: event => {
        const enter = event.key === Qt.Key_Return || event.key === Qt.Key_Enter
        if (event.key === Qt.Key_Escape || enter && field === "title") {
            leave()
            event.accepted = true
        } else if (enter && event.modifiers === Qt.NoModifier && selectionStart === selectionEnd) {
            event.accepted = replace(AppModel.run("enter", { text: text, at: cursorPosition }))
        }
    }
    // Tab goes on from a title; in a text it's written.
    KeyNavigation.priority: KeyNavigation.BeforeItem
}
