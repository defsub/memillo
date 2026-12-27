// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import Foundation

/// What the app and its extensions leave for each other in the App Group's folder. Only the app has the
/// notes' database: see docs/decisions/003-the-apple-apps.md.
enum Handoff {
    private static let folder: URL? = {
        guard let group = Bundle.main.object(forInfoDictionaryKey: "AppGroup") as? String else { return nil }
        #if os(macOS)
        // Without a team macOS asks about the group, again after each build, and holds up whoever uses it.
        if group == "app.memillo" { return nil }
        #endif
        return FileManager.default.containerURL(forSecurityApplicationGroupIdentifier: group)
    }()

    // MARK: From the app: the lists, for the widget and to share to

    struct Lists: Codable, Equatable {
        var lists: [List] = []
    }

    struct List: Codable, Equatable, Identifiable {
        let id: String
        let title: String
        let color: String
        /// The first of the unchecked items.
        var rows: [Row]
        var open: Int
    }

    struct Row: Codable, Equatable, Identifiable {
        let id: String
        let text: String
        let sub: Bool
    }

    private static var listsFile: URL? { folder?.appending(path: "lists.json") }

    static func lists() -> Lists {
        guard let file = listsFile, let data = try? Data(contentsOf: file) else { return Lists() }
        return (try? JSONDecoder().decode(Lists.self, from: data)) ?? Lists()
    }

    @discardableResult
    static func save(_ lists: Lists) -> Bool { write(lists, to: listsFile) }

    // MARK: To the app: what was shared or checked

    struct Left: Codable {
        /// The list to add to; nil makes a note.
        var list: String?
        var title = ""
        var text = ""
        /// An item to check instead.
        var item: String?
    }

    private static var inbox: URL? { folder?.appending(path: "inbox", directoryHint: .isDirectory) }

    @discardableResult
    static func leave(_ what: Left) -> Bool {
        guard let inbox else { return false }
        try? FileManager.default.createDirectory(at: inbox, withIntermediateDirectories: true)
        // In order of time.
        let name = String(format: "%015.0f-%@.json", Date.now.timeIntervalSince1970 * 1000, UUID().uuidString)
        return write(what, to: inbox.appending(path: name))
    }

    /// What was left, the oldest first. Remove each file when it's in the database.
    static func left() -> [(file: URL, what: Left)] {
        guard let inbox, let files = try? FileManager.default.contentsOfDirectory(at: inbox, includingPropertiesForKeys: nil) else { return [] }
        return files.filter { $0.pathExtension == "json" }.sorted { $0.lastPathComponent < $1.lastPathComponent }.compactMap { file in
            guard let data = try? Data(contentsOf: file), let what = try? JSONDecoder().decode(Left.self, from: data) else { return nil }
            return (file, what)
        }
    }

    /// After signing out.
    static func clear() {
        for case let url? in [listsFile, inbox] { try? FileManager.default.removeItem(at: url) }
    }

    /// The app's way to these files: in turn, and never on the main thread, which must not wait for them.
    actor Desk {
        static let shared = Desk()

        func lists() -> Lists { Handoff.lists() }
        func save(_ lists: Lists) { Handoff.save(lists) }
        func left() -> [(file: URL, what: Left)] { Handoff.left() }
        func remove(_ file: URL) { try? FileManager.default.removeItem(at: file) }
        func clear() { Handoff.clear() }
    }

    @discardableResult
    private static func write(_ value: some Encodable, to file: URL?) -> Bool {
        guard let file, let data = try? JSONEncoder().encode(value) else { return false }
        #if os(iOS)
        let options: Data.WritingOptions = [.atomic, .completeFileProtectionUntilFirstUserAuthentication]
        #else
        let options: Data.WritingOptions = .atomic
        #endif
        return (try? data.write(to: file, options: options)) != nil
    }
}
