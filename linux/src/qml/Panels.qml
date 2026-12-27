// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.kirigamiaddons.dateandtime as Dates
import app.memillo

/** What's asked in a dialog. Each is made when it's opened, and shows the note as it is by then. */
Item {
    id: root

    required property var window

    function show(component, properties) {
        const dialog = component.createObject(window.contentItem, properties ?? {})
        dialog.closed.connect(() => dialog.destroy(1000))
        dialog.open()
    }
    function color() { show(colorDialog) }
    function labels() { show(labelsDialog) }
    function share() { show(shareDialog) }
    function versions() { show(versionsDialog) }
    function remind(item) { show(remindDialog, { item: item?.key ?? "", old: item ? item.reminder : AppModel.note.reminder, oldId: item ? item.reminderId : AppModel.note.reminderId }) }
    function item(key) { show(itemDialog, { key: key }) }
    /** Asks for a name; `first` is the one there is. */
    function name(title, first, prompt, save) { show(nameDialog, { title: title, first: first, prompt: prompt, save: save }) }
    function confirm(title, text, button, yes) { show(confirmDialog, { title: title, subtitle: text, button: button, yes: yes }) }
    function about() { if (window.pageStack.layers.depth === 1) window.pageStack.layers.push(Qt.createComponent("app.memillo", "AboutPage")) }

    component Sheet: Kirigami.Dialog {
        preferredWidth: Kirigami.Units.gridUnit * 22
        padding: Kirigami.Units.largeSpacing
        standardButtons: Controls.Dialog.Close
        // Nothing is asked of a note that's gone.
        readonly property bool gone: !AppModel.note.key
        onGoneChanged: if (gone) close()
    }

    Component {
        id: colorDialog
        Sheet {
            title: i18n("Color")
            onOpened: colors.children[0].forceActiveFocus()
            GridLayout {
                id: colors
                columns: 6
                Repeater {
                    model: AppModel.run("colors")
                    Controls.AbstractButton {
                        id: dot
                        required property string modelData
                        readonly property bool chosen: AppModel.note.color === modelData
                        implicitWidth: Kirigami.Units.gridUnit * 2.5
                        implicitHeight: implicitWidth
                        focusPolicy: Qt.StrongFocus
                        text: Tints.names[modelData]
                        checked: chosen
                        Controls.ToolTip.text: text
                        Controls.ToolTip.visible: hovered || visualFocus
                        onClicked: AppModel.run("color", { id: AppModel.note.key, color: modelData })
                        Keys.onRightPressed: nextItemInFocusChain(true).forceActiveFocus(Qt.TabFocusReason)
                        Keys.onLeftPressed: nextItemInFocusChain(false).forceActiveFocus(Qt.BacktabFocusReason)
                        background: Rectangle {
                            radius: width / 2
                            color: Tints.paper(dot.modelData, Kirigami.Theme.backgroundColor)
                            border.width: dot.activeFocus || dot.chosen ? 3 : 1
                            border.color: dot.activeFocus || dot.chosen ? Kirigami.Theme.highlightColor : Tints.edge(dot.modelData, Kirigami.Theme.backgroundColor, Kirigami.Theme.disabledTextColor)
                        }
                        contentItem: Item {
                            Kirigami.Icon {
                                anchors.centerIn: parent
                                visible: dot.chosen
                                source: "checkmark"
                                width: Kirigami.Units.iconSizes.small
                                height: width
                            }
                        }
                    }
                }
            }
        }
    }

    Component {
        id: labelsDialog
        Sheet {
            title: i18n("Labels")
            onOpened: fresh.forceActiveFocus()
            ColumnLayout {
                RowLayout {
                    Controls.TextField {
                        id: fresh
                        Layout.fillWidth: true
                        placeholderText: i18n("New label")
                        function add() {
                            if (!text.trim())
                                return
                            AppModel.run("label", { id: AppModel.note.key, label: AppModel.run("newLabel", { name: text }), on: true })
                            clear()
                        }
                        Keys.onReturnPressed: add()
                    }
                    Controls.Button {
                        text: i18n("Add")
                        enabled: fresh.text.trim() !== ""
                        onClicked: fresh.add()
                    }
                }
                Controls.Label {
                    Layout.fillWidth: true
                    text: i18n("With a slash, as in House/Garden, one label is under another.")
                    wrapMode: Text.Wrap
                    font: Kirigami.Theme.smallFont
                }
                Repeater {
                    model: AppModel.labels
                    Controls.CheckBox {
                        required property var modelData
                        Layout.fillWidth: true
                        text: modelData.name || i18n("Unnamed")
                        checked: !!AppModel.note.labels?.includes(modelData.key)
                        onToggled: AppModel.run("label", { id: AppModel.note.key, label: modelData.key, on: checked })
                    }
                }
            }
        }
    }

    Component {
        id: shareDialog
        Sheet {
            title: i18n("Share")
            onOpened: if (AppModel.note.mine) user.forceActiveFocus()
            ColumnLayout {
                Controls.Label {
                    Layout.fillWidth: true
                    text: AppModel.note.mine ? i18n("People on this server who can see and change this note.") : i18n("This is a note of %1, who chooses who has it.", AppModel.note.owner)
                    textFormat: Text.PlainText
                    wrapMode: Text.Wrap
                }
                Repeater {
                    model: AppModel.note.members ?? []
                    RowLayout {
                        required property string modelData
                        Controls.Label {
                            Layout.fillWidth: true
                            text: modelData
                            textFormat: Text.PlainText
                        }
                        Controls.Button {
                            visible: !!AppModel.note.mine
                            text: i18n("Remove")
                            Accessible.name: i18n("Remove %1", modelData)
                            onClicked: AppModel.run("unshare", { id: AppModel.note.key, user: modelData })
                        }
                    }
                }
                RowLayout {
                    visible: !!AppModel.note.mine
                    Controls.TextField {
                        id: user
                        Layout.fillWidth: true
                        placeholderText: i18n("Their user name")
                        inputMethodHints: Qt.ImhNoAutoUppercase
                        function share() {
                            const name = text.trim()
                            if (!name)
                                return
                            if (name === AppModel.session.user) {
                                root.window.say(i18n("That’s you."))
                                return
                            }
                            AppModel.run("share", { id: AppModel.note.key, user: name })
                            clear()
                        }
                        Keys.onReturnPressed: share()
                    }
                    Controls.Button {
                        text: i18n("Share")
                        enabled: user.text.trim() !== ""
                        onClicked: user.share()
                    }
                }
            }
        }
    }

    Component {
        id: versionsDialog
        Sheet {
            id: earlier
            property var versions: null
            property string trouble
            title: i18n("Earlier Versions")
            preferredWidth: Kirigami.Units.gridUnit * 34
            preferredHeight: Kirigami.Units.gridUnit * 28
            Component.onCompleted: AppModel.ask("versions", { id: AppModel.note.key }, (value, error) => {
                if (error)
                    trouble = AppModel.words(error)
                else
                    versions = value
            })
            customFooterActions: Kirigami.Action {
                text: i18n("Bring Back")
                icon.name: "edit-undo"
                visible: !!earlier.versions?.length
                onTriggered: {
                    AppModel.run("bringBack", { id: AppModel.note.key, version: earlier.versions[which.currentIndex] })
                    root.window.say(i18n("Brought back. What was there before is an earlier version now."))
                    earlier.close()
                }
            }
            ColumnLayout {
                Controls.BusyIndicator {
                    Layout.alignment: Qt.AlignHCenter
                    visible: !earlier.versions && !earlier.trouble
                }
                Controls.Label {
                    Layout.fillWidth: true
                    visible: !!earlier.trouble || earlier.versions?.length === 0
                    text: earlier.trouble || i18n("There are none yet. They are kept as the title and text change; a list’s items have none.")
                    wrapMode: Text.Wrap
                }
                Controls.ComboBox {
                    id: which
                    Layout.fillWidth: true
                    visible: !!earlier.versions?.length
                    model: (earlier.versions ?? []).map(v => i18n("until %1, then changed by %2", AppModel.timeWords(v.time), v.user))
                    onVisibleChanged: if (visible) forceActiveFocus()
                }
                Kirigami.Heading {
                    Layout.fillWidth: true
                    level: 2
                    visible: text !== ""
                    text: earlier.versions?.[which.currentIndex]?.title ?? ""
                    textFormat: Text.PlainText
                    wrapMode: Text.Wrap
                }
                Blocks {
                    Layout.fillWidth: true
                    off: true
                    blocks: AppModel.run("blocks", { text: earlier.versions?.[which.currentIndex]?.body ?? "" })
                }
            }
        }
    }

    Component {
        id: itemDialog
        Sheet {
            id: about
            property string key
            readonly property var item: {
                AppModel.note
                return (AppModel.note.open ?? []).concat(AppModel.note.checked ?? []).find(l => l.key === key) ?? null
            }
            title: i18n("Item")
            onItemChanged: if (!item) close()
            onOpened: {
                text.text = item.text
                text.forceActiveFocus()
                text.cursorPosition = text.length
            }
            /** False if it can't be saved: then the dialog stays. An empty one keeps its last text. */
            function save() {
                if (!text.text.trim() || AppModel.run("setItemText", { item: key, text: text.text }))
                    return true
                root.window.say(i18n("This text is too long for an item."))
                return false
            }
            standardButtons: Controls.Dialog.Cancel
            customFooterActions: Kirigami.Action {
                text: i18n("Save")
                icon.name: "dialog-ok"
                onTriggered: if (about.save()) about.close()
            }
            Dates.DatePopup {
                id: day
                autoAccept: true
                onAccepted: AppModel.run("setDue", { item: about.key, day: Qt.formatDate(value, "yyyy-MM-dd") })
            }
            Kirigami.FormLayout {
                Controls.TextArea {
                    id: text
                    Kirigami.FormData.label: i18n("Text:")
                    Layout.fillWidth: true
                    Layout.preferredWidth: Kirigami.Units.gridUnit * 14
                    textFormat: TextEdit.PlainText
                    wrapMode: TextEdit.Wrap
                    KeyNavigation.priority: KeyNavigation.BeforeItem
                    KeyNavigation.tab: due
                    Keys.onReturnPressed: event => {
                        if (event.modifiers & Qt.ShiftModifier)
                            event.accepted = false
                        else if (about.save())
                            about.close()
                    }
                }
                Repeater {
                    model: (about.item?.text ?? "").match(/https?:\/\/\S+/g) ?? []
                    Kirigami.UrlButton {
                        required property string modelData
                        Layout.maximumWidth: Kirigami.Units.gridUnit * 14
                        text: modelData
                        url: modelData
                        onClicked: AppModel.openLink(modelData)
                    }
                }
                RowLayout {
                    Kirigami.FormData.label: i18n("Due:")
                    Controls.Button {
                        id: due
                        text: about.item?.due ? AppModel.dayWords(about.item.due) : i18n("No date")
                        icon.name: "view-calendar-day"
                        onClicked: {
                            day.value = about.item.due ? new Date(about.item.due + "T12:00") : new Date()
                            day.open()
                        }
                    }
                    Controls.Button {
                        visible: !!about.item?.due
                        icon.name: "edit-clear"
                        display: Controls.AbstractButton.IconOnly
                        text: i18n("No due date")
                        onClicked: AppModel.run("setDue", { item: about.key, day: "" })
                    }
                }
                Controls.ComboBox {
                    Kirigami.FormData.label: i18n("Section:")
                    readonly property var sections: AppModel.note.sections ?? []
                    visible: sections.length > 0 && !about.item?.parent
                    model: [i18n("No section"), ...sections.map(s => s.name)]
                    currentIndex: sections.findIndex(s => s.key === about.item?.section) + 1
                    onActivated: index => AppModel.run("setSection", { item: about.key, section: index > 0 ? sections[index - 1].key : "" })
                }
                Controls.Button {
                    Kirigami.FormData.label: i18n("Reminder:")
                    text: about.item?.reminder ? AppModel.timeWords(about.item.reminder) : i18n("Remind Me…")
                    icon.name: "appointment-reminder"
                    onClicked: {
                        const item = about.item
                        if (!about.save())
                            return
                        about.close()
                        root.remind(item)
                    }
                }
                Controls.Button {
                    text: i18n("Delete")
                    icon.name: "edit-delete"
                    onClicked: {
                        const item = about.item
                        about.close()
                        root.window.deleteItem(item)
                    }
                }
            }
        }
    }

    Component {
        id: remindDialog
        Sheet {
            id: when
            property string item
            property real old: 0
            property string oldId
            property date day: old ? new Date(old) : new Date(Date.now() + 86400000)
            title: i18n("Remind Me")
            onOpened: quick.children[0].forceActiveFocus()
            function at(days, hour) {
                const d = new Date()
                return new Date(d.getFullYear(), d.getMonth(), d.getDate() + days, hour, 0).getTime()
            }
            function set(time) {
                AppModel.run("remind", { note: AppModel.note.key, item: item, time: time })
                root.window.say(i18n("You’ll be reminded %1.", AppModel.timeWords(time)))
                close()
            }
            Dates.DatePopup {
                id: calendar
                autoAccept: true
                onAccepted: when.day = value
            }
            ColumnLayout {
                Controls.Label {
                    visible: when.old > 0
                    text: when.old > 0 ? AppModel.timeWords(when.old) : ""
                }
                ColumnLayout {
                    id: quick
                    Repeater {
                        model: [[i18n("This evening"), 0, 18], [i18n("Tomorrow morning"), 1, 9], [i18n("Next week"), 7, 9]].filter(c => c[1] > 0 || new Date().getHours() < 18)
                        Controls.ItemDelegate {
                            required property var modelData
                            readonly property real time: when.at(modelData[1], modelData[2])
                            Layout.fillWidth: true
                            text: i18nc("Such as Next week, and when that is", "%1: %2", modelData[0], AppModel.timeWords(time))
                            icon.name: "appointment-reminder"
                            Keys.onReturnPressed: click()
                            onClicked: when.set(time)
                        }
                    }
                }
                Kirigami.Separator { Layout.fillWidth: true }
                RowLayout {
                    Controls.Button {
                        Layout.fillWidth: true
                        text: AppModel.dayWords(Qt.formatDate(when.day, "yyyy-MM-dd"))
                        icon.name: "view-calendar-day"
                        onClicked: {
                            calendar.value = when.day
                            calendar.open()
                        }
                    }
                    Controls.SpinBox {
                        id: hour
                        to: 23
                        value: when.old ? new Date(when.old).getHours() : 9
                        editable: true
                        Accessible.name: i18n("Hour")
                    }
                    Controls.Label { text: ":" }
                    Controls.SpinBox {
                        id: minute
                        to: 59
                        value: when.old ? new Date(when.old).getMinutes() : 0
                        editable: true
                        textFromValue: value => String(value).padStart(2, "0")
                        Accessible.name: i18n("Minute")
                    }
                    Controls.Button {
                        text: i18n("Set")
                        onClicked: when.set(new Date(when.day.getFullYear(), when.day.getMonth(), when.day.getDate(), hour.value, minute.value).getTime())
                    }
                }
                Controls.Button {
                    visible: !!when.oldId
                    text: i18n("No Reminder")
                    icon.name: "edit-delete"
                    onClicked: {
                        AppModel.run("removeReminder", { id: when.oldId })
                        when.close()
                    }
                }
                Controls.Label {
                    Layout.fillWidth: true
                    visible: !AppModel.background
                    text: i18n("Reminders show while Memillo is open. To have them always, let it start with the computer, in the settings.")
                    wrapMode: Text.Wrap
                    font: Kirigami.Theme.smallFont
                }
            }
        }
    }

    Component {
        id: nameDialog
        Kirigami.PromptDialog {
            id: naming
            property string first
            property string prompt
            property var save
            standardButtons: Controls.Dialog.Ok | Controls.Dialog.Cancel
            onOpened: {
                field.text = first
                field.forceActiveFocus()
                field.selectAll()
            }
            onAccepted: if (field.text.trim()) save(field.text.trim())
            Controls.TextField {
                id: field
                placeholderText: naming.prompt
                Keys.onReturnPressed: naming.accept()
            }
        }
    }

    Component {
        id: confirmDialog
        Kirigami.PromptDialog {
            id: asking
            property string button
            property var yes
            standardButtons: Controls.Dialog.Cancel
            customFooterActions: Kirigami.Action {
                text: asking.button
                icon.name: "edit-delete"
                onTriggered: {
                    asking.close()
                    asking.yes()
                }
            }
        }
    }
}
