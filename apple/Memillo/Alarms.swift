// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import UserNotifications

/// The system rings for the reminders, also when the app isn't running.
@MainActor
final class Alarms: NSObject, UNUserNotificationCenterDelegate {
    static let shared = Alarms()
    private let center = UNUserNotificationCenter.current()
    private var last: [String: String]?

    func setUp() {
        center.delegate = self
        let done = UNNotificationAction(identifier: "done", title: "Done")
        let snooze = UNNotificationAction(identifier: "snooze", title: "Snooze for an hour")
        center.setNotificationCategories([UNNotificationCategory(identifier: "reminder", actions: [done, snooze], intentIdentifiers: [])])
    }

    /// Has the system ring at these and no others. Asks for permission when there's first something to ring for.
    func schedule(_ alarms: [Alarm], ask: Bool) async {
        let now = Dictionary(uniqueKeysWithValues: alarms.map { ($0.id, "\($0.time) \($0.title) \($0.text)") })
        if now == last { return }
        if !alarms.isEmpty, await center.notificationSettings().authorizationStatus == .notDetermined {
            guard ask else { return }
            _ = try? await center.requestAuthorization(options: [.alert, .sound])
        }
        let pending = Set(await center.pendingNotificationRequests().map(\.identifier))
        center.removePendingNotificationRequests(withIdentifiers: pending.filter { now[$0] == nil })
        for alarm in alarms where last?[alarm.id] != now[alarm.id] || !pending.contains(alarm.id) {
            let content = UNMutableNotificationContent()
            content.title = alarm.title.isEmpty ? "Reminder" : alarm.title
            content.body = alarm.text
            content.sound = .default
            content.categoryIdentifier = "reminder"
            content.threadIdentifier = alarm.note
            content.userInfo = ["note": alarm.note]
            let when = Calendar.current.dateComponents([.year, .month, .day, .hour, .minute, .second], from: Date(core: alarm.time))
            try? await center.add(UNNotificationRequest(identifier: alarm.id, content: content, trigger: UNCalendarNotificationTrigger(dateMatching: when, repeats: false)))
        }
        last = now
    }

    /// Takes away the notifications that are dealt with, here or on another device.
    func keep(_ due: [Alarm]) async {
        let ids = Set(due.map(\.id))
        let old = await center.deliveredNotifications().map(\.request.identifier).filter { !ids.contains($0) }
        if !old.isEmpty { center.removeDeliveredNotifications(withIdentifiers: old) }
    }

    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, willPresent notification: UNNotification, withCompletionHandler show: @escaping (UNNotificationPresentationOptions) -> Void) {
        show([.banner, .list, .sound])
    }

    /// Not the async form: Swift says it's done on some other thread than the main one, and UIKit quits the app.
    nonisolated func userNotificationCenter(_ center: UNUserNotificationCenter, didReceive response: UNNotificationResponse, withCompletionHandler completed: @escaping () -> Void) {
        let id = response.notification.request.identifier
        let note = response.notification.request.content.userInfo["note"] as? String
        let action = response.actionIdentifier
        nonisolated(unsafe) let completed = completed
        Task { @MainActor in
            await answer(action, id, note)
            completed()
        }
    }

    private func answer(_ action: String, _ id: String, _ note: String?) async {
        let model = AppModel.shared
        guard let core = await model.ready() else { return }
        switch action {
        case "done": core.reminders.done(id: id)
        case "snooze": core.reminders.snooze(id: id, minutes: 60)
        default:
            if let note, model.state?.rows.note(id: note) != nil { model.show(note) }
            return
        }
        await model.refreshInBackground()
    }
}
