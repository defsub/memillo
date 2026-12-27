// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import Network
import SwiftUI
#if os(iOS)
import BackgroundTasks
import WidgetKit
#endif

/// Where the home screen is.
enum Spot: Hashable {
    case home, reminders, archive, trash, label(String)

    var place: any Place {
        switch self {
        case .home: PlaceHome.shared
        case .reminders: PlaceReminders.shared
        case .archive: PlaceArchive.shared
        case .trash: PlaceTrash.shared
        case let .label(id): PlaceLabeled(label: id)
        }
    }
}

/// What a note, or a line of it, is asked for.
enum Panel: Identifiable, Hashable {
    case color, labels, share, versions, text, item(String), section(String), newSection, remind(item: String)
    var id: Self { self }
}

/// The core and what it says now, in a form SwiftUI follows; and what's open.
@MainActor @Observable
final class AppModel {
    /// One, also for the widget's buttons and the notifications', which may start the app without a window.
    static let shared = AppModel()

    /// Nil until the notes are read from the disk.
    private(set) var core: Core?
    private(set) var broken: String?
    private(set) var state: CoreState?
    private(set) var status: SyncStatus?
    private(set) var notices: [Notice] = []
    private(set) var session = Session.none
    private(set) var settings = AppSettings(theme: .system, grid: true, hideChecked: false)

    var spot: Spot? = .home
    var note: String?
    /// The line of the open list that the keyboard is at.
    var line: String?
    var column = NavigationSplitViewColumn.content
    var query = ""
    var searching = false
    var panel: Panel?
    var editing = false
    var shopping = false { didSet { stayAwake(shopping) } }
    var askToDelete: [Note] = []
    var signingIn = false
    /// A note that was just made: if it stays empty, it goes.
    @ObservationIgnored private var made: String?

    struct Message: Identifiable { let id = UUID(); let text: String; var button = "Undo"; var action: (() -> Void)? }
    private(set) var message: Message?
    @ObservationIgnored private var hiding: Task<Void, Never>?
    @ObservationIgnored weak var undoManager: UndoManager?

    @ObservationIgnored private var opening: Task<Core?, Never>?
    @ObservationIgnored private var watching: [Watching] = []
    @ObservationIgnored private var telling: Task<Void, Never>?
    @ObservationIgnored private var active = false
    @ObservationIgnored private var lists: Handoff.Lists?
    @ObservationIgnored private let network = NWPathMonitor()
    #if os(macOS)
    @ObservationIgnored private var awake: (any NSObjectProtocol)?
    #endif

    // MARK: Starting

    /// The core, once the notes are read.
    @discardableResult
    func ready() async -> Core? {
        if opening == nil { opening = Task { await open() } }
        return await opening!.value
    }

    private func open() async -> Core? {
        #if DEBUG && os(macOS)
        let secrets: SecretStore = DebugSecret()
        #else
        let secrets: SecretStore = KeychainSecret()
        #endif
        let folder = URL.applicationSupportDirectory.appending(path: "Memillo").path(percentEncoded: false)
        let core: Core
        do {
            core = try await AppleCoreKt.openAppleCore(folder: folder, secrets: secrets)
        } catch {
            broken = error.localizedDescription
            return nil
        }
        follow(core.watchedSettings) { $0.settings = $1 }
        follow(core.watchedState) {
            $0.state = $1
            $0.tellOthersSoon()
        }
        follow(core.watchedStatus) { $0.status = $1 }
        watching.append(core.watchedNotices.watch { [weak self] value in
            MainActor.assumeIsolated { self?.notices = value as? [Notice] ?? [] }
        })
        self.core = core
        follow(core.watchedSession) {
            $0.session = $1
            if $1 == .open && $0.active { $0.core?.sync.start() }
        }
        network.pathUpdateHandler = { path in
            if path.status == .satisfied { core.sync.reconnected() }
        }
        network.start(queue: .main)
        return core
    }

    private func follow<T>(_ flow: Watched<T>, change: @escaping @MainActor (AppModel, T) -> Void) {
        watching.append(flow.watch { [weak self] value in
            MainActor.assumeIsolated { if let self { change(self, value) } }
        })
    }

    /// The app is in front.
    func begin() async {
        active = true
        guard let core = await ready(), active, session == .open else { return }
        await takeIn()
        core.sync.start()
    }

    /// It isn't anymore: sends what it can, while the system lets it.
    func end() async {
        active = false
        guard let core else { return }
        core.sync.stop()
        try? await core.saved()
        if session == .open, (state?.unsent ?? 0) > 0 { try? await core.sync.refresh() }
        await tellOthers()
    }

    /// Now and then, while the app isn't open: what's new, and the reminders among it.
    func refreshInBackground() async {
        guard let core = await ready(), session == .open else { return }
        await takeIn()
        try? await core.sync.refresh()
        try? await core.saved()
        await tellOthers()
    }

    // MARK: The widget, the share extension and the notifications

    private func tellOthersSoon() {
        if telling != nil { return }
        telling = Task {
            try? await Task.sleep(for: .milliseconds(500))
            telling = nil
            await tellOthers()
        }
    }

    private func tellOthers() async {
        guard let core, let state else { return }
        await Alarms.shared.schedule(session == .none ? [] : core.reminders.next(state: state, most: 64), ask: active)
        await Alarms.shared.keep(core.reminders.due(state: state))
        var now = Handoff.Lists()
        let home = core.notes.shelf(state: state, place: PlaceHome.shared, query: "")
        for card in home.pinned + home.others where card.note.kind == .list {
            now.lists.append(Handoff.List(
                id: card.note.id, title: card.note.title, color: card.member.color,
                rows: card.open.prefix(12).map { Handoff.Row(id: $0.id, text: $0.item.text, sub: $0.sub) }, open: card.open.count))
        }
        if lists == nil {
            let kept = await Handoff.Desk.shared.lists()
            if lists == nil { lists = kept }
        }
        if now == lists { return }
        lists = now
        await Handoff.Desk.shared.save(now)
        #if os(iOS)
        WidgetCenter.shared.reloadAllTimelines()
        #endif
    }

    /// Takes in what the extensions left.
    private func takeIn() async {
        guard let core, session == .open else { return }
        for (file, left) in await Handoff.Desk.shared.left() {
            if let item = left.item {
                core.lists.check(item: item, on: true)
            } else if let list = left.list, state?.rows.note(id: list) != nil {
                core.lists.addLines(note: list, text: left.text, section: "")
            } else {
                let id = core.notes.create(kind: .text, label: "")
                if !left.title.isEmpty { core.notes.editor(id: id, field: .title).typed(text: left.title) }
                if !core.notes.setText(id: id, text: left.text) { continue }
            }
            // Only when it's safely in the database: twice is better than not at all.
            try? await core.saved()
            await Handoff.Desk.shared.remove(file)
        }
    }

    func check(fromWidget item: String) async {
        guard let core = await ready() else { return }
        core.lists.check(item: item, on: true)
        try? await core.saved()
        await tellOthers()
        if !active { try? await core.sync.refresh() }
    }

    func open(_ url: URL) {
        guard url.scheme == "memillo", url.host() == "note" else { return }
        let id = url.lastPathComponent
        Task {
            await ready()
            if state?.rows.note(id: id) != nil { show(id) }
        }
    }

    // MARK: Going around

    func show(_ id: String?) {
        if id == note {
            if id != nil { column = .detail }
            return
        }
        leaveNote()
        note = id
        column = id == nil ? .content : .detail
    }

    /// The open note is left: by going back, or to another.
    func leaveNote() {
        if let made, made == note {
            core?.notes.dropIfEmpty(id: made)
            self.made = nil
        }
        note = nil
        line = nil
        panel = nil
        editing = false
        shopping = false
    }

    func go(_ to: Spot) {
        query = ""
        spot = to
        column = .content
    }

    func isNew(_ id: String) -> Bool { made == id }

    func create(_ kind: Kind) {
        guard let core else { return }
        var label = ""
        if case let .label(id) = spot { label = id } else if spot != .home { go(.home) }
        query = ""
        let id = core.notes.create(kind: kind, label: label)
        show(id)
        made = id
        editing = kind == .text
    }

    /// The shelf that's shown.
    var shelf: Shelf? {
        guard let core, let state else { return nil }
        return core.notes.shelf(state: state, place: (spot ?? .home).place, query: query)
    }

    /// Opens the next or last note on the shelf.
    func step(_ by: Int) {
        guard let shelf else { return }
        let ids = (shelf.pinned + shelf.others).filter { $0.note.trashed == 0 }.map(\.note.id)
        guard !ids.isEmpty else { return }
        let at = note.flatMap(ids.firstIndex) ?? (by > 0 ? -1 : ids.count)
        show(ids[min(max(at + by, 0), ids.count - 1)])
    }

    // MARK: What's done to notes

    func archive(_ id: String) {
        guard let core, let member = state?.rows.member(note: id) else { return }
        let undo = core.notes.archive(id: id, on: !member.archived)
        if !member.archived && note == id { show(nil) }
        say(member.archived ? "Taken out of the archive." : "Archived.", undo: undo)
    }

    /// Someone else's note is left instead.
    func trash(_ id: String) {
        guard let core else { return }
        if note == id { show(nil) }
        if core.notes.isOwner(id: id) {
            say("Moved to the trash.", undo: core.notes.trash(id: id))
        } else {
            core.notes.leave(id: id)
            say("You left the note.")
        }
    }

    func pin(_ id: String) {
        guard let core, let state else { return }
        core.notes.pin(id: id, on: !state.rows.member(note: id).pinned)
    }

    func check(_ item: Item) {
        guard let core else { return }
        let undo = core.lists.check(item: item.id, on: !item.checked)
        if !item.checked { say("Checked: \(item.text)", undo: undo) }
    }

    func delete(_ item: Item) {
        guard let core else { return }
        say("Deleted: \(item.text)", undo: core.lists.delete(item: item.id))
    }

    func change(_ change: @escaping (AppSettings) -> AppSettings) { core?.settings.update(change: change) }

    func signOut() async {
        show(nil)
        lists = nil
        await Handoff.Desk.shared.clear()
        try? await core?.account.signOut()
        go(.home)
    }

    // MARK: Messages

    /// Something to tell at the bottom of the screen; also the Mac's Undo takes it back.
    func say(_ text: String, undo: Undo? = nil) {
        guard let undo else { return say(Message(text: text)) }
        var used = false
        let once = {
            if !used { undo.undo() }
            used = true
        }
        let message = Message(text: text, action: once)
        undoManager?.registerUndo(withTarget: self) { model in
            MainActor.assumeIsolated {
                once()
                if model.message?.id == message.id { model.message = nil }
            }
        }
        say(message)
    }

    func say(_ message: Message) {
        self.message = message
        hiding?.cancel()
        hiding = Task {
            try? await Task.sleep(for: .seconds(message.action == nil ? 4 : 7))
            if !Task.isCancelled { self.message = nil }
        }
    }

    func act(on message: Message) {
        self.message = nil
        message.action?()
    }

    private func stayAwake(_ on: Bool) {
        #if os(iOS)
        UIApplication.shared.isIdleTimerDisabled = on
        #else
        awake.map(ProcessInfo.processInfo.endActivity)
        awake = on ? ProcessInfo.processInfo.beginActivity(options: .idleDisplaySleepDisabled, reason: "Shopping view") : nil
        #endif
    }
}
