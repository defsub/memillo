// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick.Controls as Controls

Controls.Menu {
    required property var commands

    title: i18n("&Item")
    Controls.MenuItem { action: commands.check }
    Controls.MenuItem { action: commands.editItem }
    Controls.MenuItem { action: commands.remindItem }
    Controls.MenuSeparator {}
    Controls.MenuItem { action: commands.itemUp }
    Controls.MenuItem { action: commands.itemDown }
    Controls.MenuItem { action: commands.indent }
    Controls.MenuItem { action: commands.outdent }
    Controls.MenuSeparator {}
    Controls.MenuItem { action: commands.deleteItem }
    Controls.MenuItem { action: commands.newSection }
}
