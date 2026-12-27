// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import app.memillo

/** The title over a note, to change in place. */
TextBox {
    id: root

    /** Enter was pressed: on to what's below. */
    signal entered()

    field: "title"
    leftPadding: Kirigami.Units.gridUnit
    rightPadding: Kirigami.Units.gridUnit
    topPadding: Kirigami.Units.largeSpacing
    placeholderText: i18n("Title")
    font.pointSize: Kirigami.Theme.defaultFont.pointSize * 1.6
    Accessible.name: i18n("Title")
    onLeave: entered()

    Controls.Label {
        anchors { left: parent.left; bottom: parent.bottom; leftMargin: parent.leftPadding }
        visible: root.tooLong
        text: i18n("This title is too long to save.")
        font: Kirigami.Theme.smallFont
        color: Kirigami.Theme.negativeTextColor
    }
}
