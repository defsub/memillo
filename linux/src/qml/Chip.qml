// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami

/** A small word with a picture, such as a label or a time. */
Row {
    property alias icon: icon.source
    property alias text: label.text
    property alias color: label.color

    spacing: Kirigami.Units.smallSpacing
    Kirigami.Icon {
        id: icon
        anchors.verticalCenter: parent.verticalCenter
        width: Kirigami.Units.iconSizes.small
        height: width
        color: label.color
    }
    Controls.Label {
        id: label
        anchors.verticalCenter: parent.verticalCenter
        textFormat: Text.PlainText
        font: Kirigami.Theme.smallFont
        color: Kirigami.ColorUtils.linearInterpolation(Kirigami.Theme.backgroundColor, Kirigami.Theme.textColor, 0.7)
    }
}
