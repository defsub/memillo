// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick.Controls as Controls

Controls.Menu {
    required property var commands

    title: i18n("&Note")
    Controls.MenuItem { action: commands.edit }
    Controls.MenuItem { action: commands.shopping }
    Controls.MenuSeparator {}
    Controls.MenuItem { action: commands.pin }
    Controls.MenuItem { action: commands.remind }
    Controls.MenuItem { action: commands.labels }
    Controls.MenuItem { action: commands.color }
    Controls.MenuItem { action: commands.share }
    Controls.MenuItem { action: commands.versions }
    Controls.MenuItem { action: commands.turn }
    Controls.MenuSeparator {}
    Controls.MenuItem { action: commands.archive }
    Controls.MenuItem { action: commands.trash }
}
