// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import app.memillo

/** Where to go: the places, and the labels, those under another indented. */
Kirigami.OverlayDrawer {
    id: root

    required property var window
    readonly property var commands: window.commands

    function openMenu() {
        menu.popup(button, 0, button.height)
    }

    edge: Qt.application.layoutDirection === Qt.RightToLeft ? Qt.RightEdge : Qt.LeftEdge
    width: Kirigami.Units.gridUnit * 12
    closePolicy: modal ? Controls.Popup.CloseOnEscape | Controls.Popup.CloseOnReleaseOutside : Controls.Popup.NoAutoClose
    focus: modal
    leftPadding: 0
    rightPadding: 0
    topPadding: 0
    bottomPadding: 0
    Kirigami.Theme.colorSet: Kirigami.Theme.View
    Kirigami.Theme.inherit: false

    contentItem: ColumnLayout {
        spacing: 0

        Kirigami.AbstractApplicationHeader {
            Layout.fillWidth: true
            // Its own size may have the menu bar's height in it, which the sidebar is under already.
            readonly property real extra: AppModel.showMenuBar ? root.window.menuBar.height : 0
            topPadding: Kirigami.Units.mediumSpacing
            preferredHeight: root.window.pageStack.globalToolBar.preferredHeight - extra
            Layout.preferredHeight: preferredHeight
            Layout.maximumHeight: preferredHeight

            contentItem: RowLayout {
                anchors.fill: parent

                Kirigami.Heading {
                    Layout.fillWidth: true
                    Layout.leftMargin: Kirigami.Units.largeSpacing
                    text: i18n("Memillo")
                    elide: Text.ElideRight
                }
                Controls.ToolButton {
                    id: button
                    // The menu bar has it all.
                    visible: !AppModel.showMenuBar
                    icon.name: "application-menu-symbolic"
                    text: i18n("Menu")
                    display: Controls.AbstractButton.IconOnly
                    down: pressed || menu.visible
                    onClicked: menu.visible ? menu.close() : root.openMenu()

                    Controls.Menu {
                        id: menu

                        Controls.MenuItem { action: root.commands.newNote }
                        Controls.MenuItem { action: root.commands.newList }
                        Controls.MenuItem { action: root.commands.undo }
                        Controls.MenuItem { action: root.commands.search }
                        Controls.MenuItem { action: root.commands.refresh }
                        Controls.MenuSeparator {}
                        GoMenu { commands: root.commands }
                        NoteMenu { commands: root.commands }
                        ItemMenu { commands: root.commands }
                        Controls.MenuSeparator {}
                        Controls.MenuItem { action: root.commands.grid }
                        Controls.MenuItem { action: root.commands.sidebar }
                        Controls.MenuItem { action: root.commands.menuBar }
                        Controls.MenuItem { action: root.commands.settings }
                        Controls.MenuItem { action: root.commands.about }
                        Controls.MenuItem { action: root.commands.quit }
                    }
                }
            }
        }

        Controls.ScrollView {
            Layout.fillWidth: true
            Layout.fillHeight: true
            Controls.ScrollBar.horizontal.policy: Controls.ScrollBar.AlwaysOff

            Flickable {
                contentHeight: places.height
                clip: true

                Column {
                    id: places
                    width: parent.width

                    Place { place: "home"; text: root.commands.notes.text; icon.name: root.commands.notes.icon.name }
                    Place { place: "reminders"; text: root.commands.reminders.text; icon.name: root.commands.reminders.icon.name }
                    Place { place: "archive"; text: root.commands.archived.text; icon.name: root.commands.archived.icon.name }
                    Place { place: "trash"; text: root.commands.trashed.text; icon.name: root.commands.trashed.icon.name }
                    Kirigami.ListSectionHeader {
                        width: parent.width
                        visible: AppModel.labels.length > 0
                        text: i18n("Labels")
                    }
                    Repeater {
                        model: AppModel.labels

                        Place {
                            id: label
                            required property var modelData
                            readonly property var parts: modelData.name.split("/")
                            /** One that's under another label there is, is shown under it. */
                            readonly property int depth: {
                                let depth = 0
                                for (let i = 1; i < parts.length; ++i)
                                    if (AppModel.labels.some(l => l.name.toLowerCase() === parts.slice(0, i).join("/").toLowerCase()))
                                        ++depth
                                return depth
                            }
                            place: modelData.key
                            text: parts.slice(depth).join("/") || i18n("Unnamed")
                            icon.name: "tag"
                            leftPadding: Kirigami.Units.largeSpacing + depth * Kirigami.Units.gridUnit

                            Controls.ToolButton {
                                anchors { right: parent.right; rightMargin: Kirigami.Units.smallSpacing; verticalCenter: parent.verticalCenter }
                                visible: label.hovered || label.activeFocus || activeFocus || change.visible
                                icon.name: "overflow-menu"
                                display: Controls.AbstractButton.IconOnly
                                text: i18n("Change the label %1", label.modelData.name)
                                onClicked: change.popup(this, 0, height)

                                Controls.Menu {
                                    id: change
                                    Controls.MenuItem {
                                        text: i18n("Rename…")
                                        icon.name: "edit-rename"
                                        onTriggered: root.window.panels.name(i18n("Rename label"), label.modelData.name, i18n("Name"), name => AppModel.run("renameLabel", { id: label.modelData.key, name: name }))
                                    }
                                    Controls.MenuItem {
                                        text: i18n("Delete…")
                                        icon.name: "edit-delete"
                                        onTriggered: root.window.panels.confirm(i18n("Delete the label “%1”?", label.modelData.name), i18n("It’s taken off its notes. The notes stay."), i18n("Delete"), () => {
                                            const id = label.modelData.key
                                            if (AppModel.place === id)
                                                AppModel.go("home")
                                            AppModel.run("deleteLabel", { id: id })
                                        })
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        Kirigami.Separator {
            Layout.fillWidth: true
        }
        Controls.Label {
            Layout.fillWidth: true
            Layout.margins: Kirigami.Units.largeSpacing
            visible: !!AppModel.status.offline
            text: AppModel.status.unsent > 0 ? i18n("Offline, %1 unsent", AppModel.status.unsent) : i18n("Offline")
            color: Kirigami.Theme.neutralTextColor
            Controls.ToolTip.text: AppModel.status.problem ? AppModel.words(AppModel.status.problem) : ""
            Controls.ToolTip.visible: over.hovered && Controls.ToolTip.text !== ""
            HoverHandler { id: over }
        }
        Controls.ItemDelegate {
            Layout.fillWidth: true
            text: i18n("Settings")
            icon.name: "settings-configure"
            onClicked: {
                if (root.modal)
                    root.close()
                root.commands.settings.trigger()
            }
        }
    }

    component Place: Controls.ItemDelegate {
        required property string place
        width: places.width
        highlighted: AppModel.place === place && !AppModel.query
        leftPadding: Kirigami.Units.largeSpacing
        Keys.onDownPressed: nextItemInFocusChain(true).forceActiveFocus(Qt.TabFocusReason)
        Keys.onUpPressed: nextItemInFocusChain(false).forceActiveFocus(Qt.BacktabFocusReason)
        onClicked: {
            root.window.goHome()
            AppModel.go(place)
            if (root.modal)
                root.close()
        }
    }
}
