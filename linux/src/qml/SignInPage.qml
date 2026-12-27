// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import QtQuick.Controls as Controls
import QtQuick.Layouts
import org.kde.kirigami as Kirigami
import org.kde.kirigamiaddons.formcard as FormCard
import app.memillo

/** Signs in with a password, or with a code that's approved where the user is signed in already. */
FormCard.FormCardPage {
    id: root

    required property var window
    property bool busy: false
    property string trouble
    property bool needsPasscode: false
    /** {"server", "code", "url"} while it waits to be approved. */
    property var code: null

    title: i18n("Sign In")
    Component.onCompleted: {
        server.text = AppModel.session.server ?? ""
        user.text = AppModel.session.user ?? ""
        Qt.callLater(root.takeFocus)
    }
    function takeFocus() {
        // By then it can be gone again.
        if (![server, user, password, passcode].some(field => !field || field.activeFocus))
            (server.text ? password : server).forceActiveFocus()
    }
    // After a sign-out, the settings and the question close meanwhile, and take the focus with them.
    Timer {
        interval: Kirigami.Units.veryLongDuration
        running: true
        onTriggered: root.takeFocus()
    }
    Component.onDestruction: if (code) AppModel.run("cancelCode")

    function came(value, error) {
        busy = false
        if (error) {
            const wrong = error.kind === "notAllowed" || error.kind === "refused" && error.status === 401
            trouble = wrong ? i18n("The user name, password or code is wrong.") : AppModel.words(error)
        } else if (value.signedIn === "needsPasscode") {
            needsPasscode = true
            Qt.callLater(() => passcode?.forceActiveFocus())
        } else if (value.signedIn === "wouldLose") {
            window.panels.confirm(i18n("Lose unsent changes?"), i18np("This device has %1 change by %2 that the server doesn’t have yet.", "This device has %1 changes by %2 that the server doesn’t have yet.", value.unsent, value.user), i18n("Sign In, and Lose Them"), () => AppModel.ask("replaceAccount", {}, () => {}))
        }
    }
    function signIn() {
        if (busy || !server.text.trim() || !user.text.trim() || !password.text)
            return
        busy = true
        trouble = ""
        AppModel.ask("signIn", { server: server.text, user: user.text, password: password.text, passcode: passcode.text, device: AppModel.deviceName() }, came)
    }
    function link() {
        if (busy || !server.text.trim())
            return
        busy = true
        trouble = ""
        AppModel.ask("newCode", { server: server.text, device: AppModel.deviceName() }, (value, error) => {
            if (error)
                return came(null, error)
            busy = false
            code = value
            AppModel.ask("waitForCode", {}, (done, failed) => {
                const waited = code === value
                if (waited)
                    code = null
                if (!failed)
                    came(done, null)
                else if (waited)
                    trouble = failed.status === 404 ? i18n("The code is too old. Get a new one.") : AppModel.words(failed)
            })
        })
    }

    Kirigami.InlineMessage {
        Layout.fillWidth: true
        Layout.margins: Kirigami.Units.largeSpacing
        visible: !!root.trouble
        type: Kirigami.MessageType.Error
        text: root.trouble
    }

    FormCard.FormHeader {
        title: i18n("Your notes and lists, on your own server")
    }
    FormCard.FormCard {
        visible: !root.code
        enabled: !root.busy

        FormCard.FormTextFieldDelegate {
            id: server
            label: i18n("Server")
            placeholderText: "https://notes.example.org"
            inputMethodHints: Qt.ImhUrlCharactersOnly | Qt.ImhNoAutoUppercase
            onAccepted: user.forceActiveFocus()
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormTextFieldDelegate {
            id: user
            label: i18n("User name")
            inputMethodHints: Qt.ImhNoAutoUppercase
            onAccepted: password.forceActiveFocus()
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormPasswordFieldDelegate {
            id: password
            label: i18n("Password")
            onAccepted: root.signIn()
        }
        FormCard.FormDelegateSeparator { visible: root.needsPasscode }
        FormCard.FormTextFieldDelegate {
            id: passcode
            visible: root.needsPasscode
            label: i18n("Two-factor code")
            inputMethodHints: Qt.ImhDigitsOnly
            onAccepted: root.signIn()
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormButtonDelegate {
            text: root.busy ? i18n("Signing in…") : i18n("Sign In")
            icon.name: "network-connect"
            onClicked: root.signIn()
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormButtonDelegate {
            text: i18n("Sign in with another device or the browser")
            icon.name: "smartphone"
            enabled: server.text.trim() !== ""
            onClicked: root.link()
        }
    }
    FormCard.FormCard {
        visible: !!root.code

        FormCard.FormTextDelegate {
            text: i18n("Where you’re already signed in, open this page and enter the code:")
            description: root.code ? root.code.server + "/link" : ""
        }
        Kirigami.SelectableLabel {
            Layout.alignment: Qt.AlignHCenter
            Layout.margins: Kirigami.Units.gridUnit
            text: root.code?.code ?? ""
            font.family: Kirigami.Theme.fixedWidthFont.family
            font.pointSize: Kirigami.Theme.defaultFont.pointSize * 3
        }
        FormCard.FormButtonDelegate {
            text: i18n("Open the page here")
            icon.name: "internet-web-browser"
            onClicked: AppModel.openLink(root.code.url)
        }
        FormCard.FormDelegateSeparator {}
        FormCard.FormButtonDelegate {
            text: i18n("Use a password instead")
            icon.name: "go-previous"
            onClicked: {
                root.code = null
                AppModel.run("cancelCode")
            }
        }
    }
    FormCard.FormCard {
        Layout.topMargin: Kirigami.Units.gridUnit
        visible: root.window.signingIn

        FormCard.FormButtonDelegate {
            text: i18n("Not now")
            icon.name: "go-previous"
            onClicked: root.window.signingIn = false
        }
    }
}
