// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import QtQuick
import org.kde.notification
import app.memillo

/** The reminders, as the desktop's notifications. They stay until they're dealt with, here or on another device. */
QtObject {
    id: root

    property var window
    property var shown: ({})

    readonly property Connections heard: Connections {
        target: AppModel
        function onRang(alarm) {
            root.forget(alarm.key)
            const one = notification.createObject(root, { alarm: alarm, title: alarm.title || i18n("Untitled"), text: alarm.text })
            root.shown[alarm.key] = one
            one.sendEvent()
        }
        function onSilenced(key) { root.forget(key) }
    }

    function forget(key) {
        const one = shown[key]
        delete shown[key]
        one?.close()
    }

    readonly property Component notification: Component {
        Notification {
            id: one
            property var alarm

            componentName: "memillo"
            eventId: "reminder"
            iconName: "app.memillo.linux"
            flags: Notification.Persistent
            urgency: Notification.HighUrgency
            defaultAction: NotificationAction {
                label: i18n("Show")
                onActivated: {
                    root.window.comeBack()
                    AppModel.show(one.alarm.note)
                }
            }
            actions: [
                NotificationAction {
                    label: i18n("Done")
                    onActivated: AppModel.run("reminded", { id: one.alarm.key })
                },
                NotificationAction {
                    label: i18n("Snooze for an hour")
                    onActivated: AppModel.run("snooze", { id: one.alarm.key })
                }
            ]
        }
    }
}
