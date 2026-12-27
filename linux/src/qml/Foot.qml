// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** Under a note: its labels and reminder, when it changed, and who else has it. */
ColumnLayout {
    readonly property var note: AppModel.note

    spacing: Kirigami.Units.smallSpacing
    Flow {
        Layout.fillWidth: true
        Layout.leftMargin: Kirigami.Units.gridUnit
        Layout.topMargin: Kirigami.Units.largeSpacing
        spacing: Kirigami.Units.largeSpacing
        visible: note.reminder > 0 || note.labels?.length > 0
        Chip { visible: note.reminder > 0; icon: "appointment-reminder"; text: AppModel.now ? AppModel.timeWords(note.reminder ?? 0) : "" }
        Repeater {
            model: AppModel.labels.filter(l => note.labels?.includes(l.key))
            Chip { required property var modelData; icon: "tag"; text: modelData.name }
        }
    }
    Controls.Label {
        Layout.fillWidth: true
        Layout.leftMargin: Kirigami.Units.gridUnit
        Layout.rightMargin: Kirigami.Units.gridUnit
        Layout.topMargin: Kirigami.Units.largeSpacing
        Layout.bottomMargin: Kirigami.Units.gridUnit
        wrapMode: Text.Wrap
        textFormat: Text.PlainText
        font: Kirigami.Theme.smallFont
        color: Kirigami.ColorUtils.linearInterpolation(Kirigami.Theme.backgroundColor, Kirigami.Theme.textColor, 0.7)
        text: {
            const changed = AppModel.now ? i18n("Changed %1", AppModel.timeWords(note.changed ?? 0)) : ""
            return note.others?.length ? i18nc("When it changed, and who has it", "%1, shared with %2", changed, note.others.join(", ")) : changed
        }
    }
}
