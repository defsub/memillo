// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import app.memillo

/** Until the notes are read from the disk, which takes no time, unless the wallet asks for its password. */
Kirigami.Page {
    property var window

    Kirigami.PlaceholderMessage {
        anchors.centerIn: parent
        width: parent.width - Kirigami.Units.gridUnit * 4
        visible: AppModel.state === AppModel.Broken
        icon.name: "dialog-error"
        text: AppModel.trouble
        helpfulAction: Kirigami.Action {
            text: i18n("Try Again")
            icon.name: "view-refresh"
            onTriggered: AppModel.open()
        }
    }
}
