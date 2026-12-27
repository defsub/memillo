// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick.Controls as Controls

Controls.Menu {
    required property var commands

    title: i18n("&Go")
    Controls.MenuItem { action: commands.notes }
    Controls.MenuItem { action: commands.reminders }
    Controls.MenuItem { action: commands.archived }
    Controls.MenuItem { action: commands.trashed }
    Controls.MenuSeparator {}
    Controls.MenuItem { action: commands.next }
    Controls.MenuItem { action: commands.previous }
    Controls.MenuItem { action: commands.back }
}
