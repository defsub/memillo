// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import org.kde.kirigami as Kirigami
import org.kde.kirigamiaddons.formcard as FormCard
import app.memillo

FormCard.FormCardPage {
    id: root

    required property var window
    property var devices: null
    property string trouble

    title: i18n("Settings")
    actions: Kirigami.Action {
        text: i18n("Back")
        icon.name: "go-previous"
        onTriggered: root.window.goBack()
    }

    Component.onCompleted: load()
    function load() {
        AppModel.ask("devices", {}, (value, error) => {
            trouble = error ? AppModel.words(error) : ""
            if (!error)
                devices = value
        })
    }

    FormCard.FormHeader { title: i18n("Appearance") }
    FormCard.FormCard {
        FormCard.FormComboBoxDelegate {
            readonly property var values: ["System", "Light", "Dark"]
            text: i18n("Theme")
            model: [i18n("System"), i18n("Light"), i18n("Dark")]
            currentIndex: values.indexOf(AppModel.settings.theme)
            onActivated: index => AppModel.run("set", { theme: values[index] })
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormSwitchDelegate {
            text: i18n("Show notes as a grid")
            description: i18n("When no note is open beside them")
            checked: !!AppModel.settings.grid
            onToggled: AppModel.run("set", { grid: checked })
        }
    }

    FormCard.FormHeader { title: i18n("Reminders") }
    FormCard.FormCard {
        FormCard.FormSwitchDelegate {
            text: i18n("Start with the computer")
            description: i18n("Without a window, and it stays when the window is closed. Otherwise reminders show only while Memillo is open, and those that were missed when it’s opened.")
            checked: AppModel.background
            onToggled: AppModel.background = checked
        }
    }

    FormCard.FormHeader { title: i18n("Account") }
    FormCard.FormCard {
        FormCard.FormTextDelegate {
            text: AppModel.session.user ?? ""
            description: AppModel.session.server ?? ""
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormTextDelegate {
            text: i18n("Unsent changes: %1", AppModel.status.unsent ?? 0)
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormButtonDelegate {
            text: i18n("Import and export, on the web page")
            icon.name: "internet-web-browser"
            onClicked: AppModel.openLink(AppModel.session.server)
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormButtonDelegate {
            text: i18n("Sign Out…")
            icon.name: "system-log-out"
            onClicked: {
                const unsent = AppModel.status.unsent ?? 0
                root.window.panels.confirm(i18n("Sign out?"),
                    unsent > 0 ? i18np("%1 change on this device hasn’t reached the server, and would be lost.", "%1 changes on this device haven’t reached the server, and would be lost.", unsent)
                        : i18n("Your notes stay on the server, and are deleted from this device."),
                    unsent > 0 ? i18n("Sign Out, and Lose Them") : i18n("Sign Out"), () => {
                        AppModel.show("")
                        AppModel.ask("signOut", {}, () => {})
                    })
            }
        }
    }

    FormCard.FormHeader { title: i18n("Devices") }
    FormCard.FormCard {
        FormCard.FormTextDelegate {
            visible: !root.devices
            text: root.trouble || i18n("Getting them…")
        }
        Repeater {
            model: root.devices ?? []
            FormCard.FormTextDelegate {
                id: device
                required property var modelData
                text: modelData.name || i18n("Unnamed")
                description: modelData.current ? i18n("This device")
                    : modelData.kind === "device" ? i18n("Used %1", AppModel.timeWords(modelData.seen)) : i18n("API token, used %1", AppModel.timeWords(modelData.seen))
                trailing: Controls.Button {
                    visible: !device.modelData.current
                    text: i18n("Sign Out")
                    onClicked: root.window.panels.confirm(i18n("Sign out “%1”?", device.text), i18n("It won’t be able to use your notes anymore."), i18n("Sign Out"),
                        () => AppModel.ask("signOutDevice", { id: device.modelData.id }, (value, error) => {
                            if (error)
                                root.window.say(AppModel.words(error))
                            root.load()
                        }))
                }
            }
        }
    }
}
