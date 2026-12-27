// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import Foundation
import MemilloCore

extension Error {
    /// What the core threw. Kotlin's exceptions arrive wrapped in an `NSError`.
    var core: MemilloException? { (self as NSError).userInfo["KotlinException"] as? MemilloException }
}

func words(for error: Error) -> String { error.core.map(words) ?? error.localizedDescription }

func words(for error: MemilloException) -> String {
    switch error {
    case is MemilloException.NotAllowed: "You're not signed in anymore."
    case is MemilloException.Unreachable: "The server can't be reached."
    case let e as MemilloException.Refused: "The server said: \(e.message ?? "\(e.status)")."
    default: "That doesn't look like a Memillo server."
    }
}

func plural(_ n: Int, _ one: String) -> String { "\(n) \(one)\(n == 1 ? "" : "s")" }

extension Date {
    init(core time: Int64) { self.init(timeIntervalSince1970: Double(time) / 1000) }
    var core: Int64 { Int64(timeIntervalSince1970 * 1000) }

    /// "today at 18:00", "31 Jan at 9:00".
    var words: String {
        let day = Calendar.current.isDateInToday(self) ? "today" : Calendar.current.isDateInTomorrow(self) ? "tomorrow"
            : Calendar.current.isDateInYesterday(self) ? "yesterday"
            : formatted(Calendar.current.isDate(self, equalTo: .now, toGranularity: .year) ? .dateTime.day().month() : .dateTime.day().month().year())
        return "\(day) at \(formatted(date: .omitted, time: .shortened))"
    }
}

/// Days as the core has them, such as 2027-01-31, whatever the user's calendar.
enum Day {
    private static let format = {
        let f = DateFormatter()
        f.locale = Locale(identifier: "en_US_POSIX")
        f.dateFormat = "yyyy-MM-dd"
        return f
    }()

    static func date(_ day: String) -> Date? { format.date(from: day) }
    static func string(_ date: Date) -> String { format.string(from: date) }
    static func isPast(_ day: String) -> Bool { day < string(.now) }

    static func words(_ day: String) -> String {
        guard let date = date(day) else { return day }
        if Calendar.current.isDateInToday(date) { return "today" }
        if Calendar.current.isDateInTomorrow(date) { return "tomorrow" }
        return date.formatted(.dateTime.day().month().weekday())
    }
}
