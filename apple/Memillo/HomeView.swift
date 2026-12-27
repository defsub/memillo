// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

/// The sidebar, the notes of a place, and the open one; side by side if there's room.
struct HomeView: View {
    @Environment(AppModel.self) private var model
    @State private var columns = NavigationSplitViewVisibility.all

    var body: some View {
        @Bindable var model = model
        NavigationSplitView(columnVisibility: $columns, preferredCompactColumn: $model.column) {
            Sidebar().navigationSplitViewColumnWidth(min: 180, ideal: 220)
        } content: {
            ShelfView().navigationSplitViewColumnWidth(min: 280, ideal: 380, max: 700)
        } detail: {
            // On a phone, going back has no other sign than the column.
            NavigationStack {
                if let id = model.note, model.state?.rows.note(id: id) != nil {
                    NoteView(id: id, core: model.core!).id(id)
                } else {
                    Text("No note is open").foregroundStyle(.secondary).frame(maxWidth: .infinity, maxHeight: .infinity).background(Tint.ground)
                }
            }
        }
        .onChange(of: model.column) { old, new in
            #if os(iOS)
            if old == .detail && new != .detail && UIDevice.current.userInterfaceIdiom == .phone { model.leaveNote() }
            #endif
        }
        .onChange(of: model.state) {
            if let id = model.note, model.state?.rows.note(id: id) == nil {
                model.show(nil)
                model.say("This note was deleted, or is no longer shared with you.")
            }
        }
        .sheet(isPresented: $model.signingIn) {
            NavigationStack {
                SignInView { model.signingIn = false }
                    .toolbar { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { model.signingIn = false } } }
            }
            #if os(macOS)
            .frame(width: 460, height: 480)
            #endif
        }
        .confirmationDialog(
            model.askToDelete.count == 1 ? "Delete “\(model.askToDelete[0].title.isEmpty ? "Untitled" : model.askToDelete[0].title)” for good?" : "Delete \(plural(model.askToDelete.count, "note")) for good?",
            isPresented: Binding { !model.askToDelete.isEmpty } set: { if !$0 { model.askToDelete = [] } }, titleVisibility: .visible, presenting: model.askToDelete
        ) { notes in
            Button("Delete", role: .destructive) { for n in notes { model.core?.notes.delete(id: n.id) } }
        } message: { _ in Text("This can't be undone.") }
    }
}

private struct Sidebar: View {
    @Environment(AppModel.self) private var model
    @State private var renaming: NoteLabel?
    @State private var deleting: NoteLabel?
    @State private var name = ""
    #if os(iOS)
    @State private var settings = false
    #endif

    var body: some View {
        List(selection: Binding { model.spot } set: { if let spot = $0 { model.go(spot) } }) {
            Label("Notes", systemImage: "square.grid.2x2").tag(Spot.home)
            Label("Reminders", systemImage: "bell").tag(Spot.reminders)
            Label("Archive", systemImage: "archivebox").tag(Spot.archive)
            Label("Trash", systemImage: "trash").tag(Spot.trash)
            let labels = model.state?.rows.labels ?? []
            if !labels.isEmpty {
                Section("Labels") {
                    ForEach(labels, id: \.id) { label in
                        Label(label.name, systemImage: "tag").tag(Spot.label(label.id))
                            .contextMenu {
                                Button("Rename…", systemImage: "pencil") {
                                    name = label.name
                                    renaming = label
                                }
                                Button("Delete…", systemImage: "trash", role: .destructive) { deleting = label }
                            }
                    }
                }
            }
        }
        .navigationTitle("Memillo")
        .safeAreaInset(edge: .bottom) { SyncLine().padding(10).frame(maxWidth: .infinity, alignment: .leading) }
        #if os(iOS)
        .toolbar {
            ToolbarItem(placement: .topBarTrailing) {
                // With its color, or it turns white when an iPad is turned.
                Button { settings = true } label: { Label("Settings", systemImage: "gearshape").foregroundStyle(Color(.accent)) }
            }
        }
        .sheet(isPresented: $settings) {
            NavigationStack {
                SettingsView().navigationTitle("Settings").navigationBarTitleDisplayMode(.inline)
                    .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Done") { settings = false } } }
            }
        }
        #endif
        .alert("Rename label", isPresented: Binding { renaming != nil } set: { if !$0 { renaming = nil } }, presenting: renaming) { label in
            TextField("Name", text: $name)
            Button("Rename") { if !name.trimmingCharacters(in: .whitespaces).isEmpty { model.core?.notes.renameLabel(label: label.id, name: name) } }
            Button("Cancel", role: .cancel) {}
        }
        .confirmationDialog("Delete the label “\(deleting?.name ?? "")”?", isPresented: Binding { deleting != nil } set: { if !$0 { deleting = nil } }, titleVisibility: .visible, presenting: deleting) { label in
            Button("Delete", role: .destructive) {
                model.core?.notes.deleteLabel(label: label.id)
                if model.spot == .label(label.id) { model.go(.home) }
            }
        } message: { _ in Text("It's taken off its notes. The notes stay.") }
    }
}

/// How it's going with the server, if that's worth a mention.
struct SyncLine: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        let unsent = Int(model.state?.unsent ?? 0)
        if model.status?.unsaved == true {
            Label("Changes can't be saved: the disk may be full", systemImage: "exclamationmark.triangle.fill").foregroundStyle(.red).font(.footnote)
        } else if model.status?.offline == true && model.session == .open {
            Label(unsent == 0 ? "Offline" : "Offline, \(unsent) unsent", systemImage: "icloud.slash").foregroundStyle(.secondary).font(.footnote)
                .help(model.status?.problem.map(words) ?? "")
        }
    }
}

private struct ShelfView: View {
    @Environment(\.dynamicTypeSize) private var letters
    @Environment(AppModel.self) private var model
    @State private var width: CGFloat = 0
    #if os(iOS)
    @Environment(\.horizontalSizeClass) private var size
    #endif

    var body: some View {
        @Bindable var model = model
        let shelf = model.shelf
        ScrollViewReader { reader in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    Bars()
                    if let shelf {
                        if model.state?.loaded != true && model.state?.unsent == 0 {
                            VStack(spacing: 12) {
                                ProgressView()
                                Text(model.status?.offline == true ? model.status?.problem.map(words) ?? "Offline" : "Getting your notes…").foregroundStyle(.secondary)
                            }
                            .frame(maxWidth: .infinity)
                            .padding(.top, 80)
                        } else if shelf.pinned.isEmpty && shelf.others.isEmpty {
                            Text(empty).foregroundStyle(.secondary).multilineTextAlignment(.center).frame(maxWidth: .infinity).padding(.top, 80)
                        }
                        if !shelf.pinned.isEmpty {
                            heading("Pinned")
                            Cards(cards: shelf.pinned, columns: count)
                            if !shelf.others.isEmpty { heading("Others") }
                        }
                        Cards(cards: shelf.others, columns: count)
                    }
                }
                .padding(12)
            }
            .onChange(of: model.note) { _, id in if let id { withAnimation { reader.scrollTo(id) } } }
        }
        .onGeometryChange(for: CGFloat.self) { $0.size.width } action: { width = $0 }
        .background(Tint.ground)
        .refreshable {
            // Not cancelled with the gesture's task.
            await Task { do { try await model.core?.sync.refresh() } catch { model.say(words(for: error)) } }.value
        }
        .navigationTitle(title)
        #if os(iOS)
        .navigationBarTitleDisplayMode(.inline)
        #else
        .focusable()
        .focusEffectDisabled()
        .onKeyPress(.downArrow) { model.step(1); return .handled }
        .onKeyPress(.upArrow) { model.step(-1); return .handled }
        #endif
        .searchable(text: $model.query, isPresented: $model.searching, prompt: "Search all notes")
        .toolbar { tools }
    }

    @ToolbarContentBuilder private var tools: some ToolbarContent {
        #if os(iOS)
        ToolbarItemGroup(placement: .bottomBar) {
            Button { model.create(.list) } label: { HStack { Image(systemName: "checklist"); Text("List") }.accessibilityElement(children: .ignore).accessibilityLabel("New list") }
            Spacer()
            Button { model.create(.text) } label: { HStack { Image(systemName: "square.and.pencil"); Text("Note") }.accessibilityElement(children: .ignore).accessibilityLabel("New note") }
        }
        #else
        ToolbarItemGroup {
            Button("New list", systemImage: "checklist") { model.create(.list) }.help("New list (⌘L)")
            Button("New note", systemImage: "square.and.pencil") { model.create(.text) }.help("New note (⌘N)")
        }
        #endif
        if model.spot == .trash, let mine = model.shelf?.others.map(\.note).filter({ model.core?.notes.isOwner(id: $0.id) == true }), !mine.isEmpty {
            ToolbarItem { Button("Empty") { model.askToDelete = mine } }
        } else {
            ToolbarItem {
                let grid = model.settings.grid
                Button(grid ? "Show as a list" : "Show as a grid", systemImage: grid ? "rectangle.grid.1x2" : "square.grid.2x2") {
                    model.change { $0.doCopy(theme: $0.theme, grid: !$0.grid, hideChecked: $0.hideChecked) }
                }
            }
        }
    }

    private var count: Int { model.settings.grid && !letters.isAccessibilitySize ? max(1, min(6, Int((width - 12) / 172))) : 1 }

    private func heading(_ text: String) -> some View { Text(text).font(.subheadline.weight(.medium)).foregroundStyle(.secondary).accessibilityAddTraits(.isHeader) }

    private var title: String {
        if !model.query.isEmpty { return "Search" }
        switch model.spot ?? .home {
        case .home: return "Notes"
        case .reminders: return "Reminders"
        case .archive: return "Archive"
        case .trash: return "Trash"
        case let .label(id): return model.state?.rows.label(id: id)?.name ?? "Deleted label"
        }
    }

    private var empty: String {
        if !model.query.isEmpty { return "Nothing found." }
        switch model.spot ?? .home {
        case .home: return "No notes yet. Make a list or a note with the buttons \(place)."
        case .reminders: return "No reminders are set."
        case .archive: return "Nothing is archived."
        case .trash: return "The trash is empty.\nNotes are deleted after 30 days in it."
        case .label: return "No notes have this label."
        }
    }

    private var place: String {
        #if os(iOS)
        "below"
        #else
        "above"
        #endif
    }
}

/// What the user should know, over the notes: the sign-in, reminders, and changes that didn't go as meant.
private struct Bars: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        if model.session == .ended {
            bar("person.crop.circle.badge.exclamationmark", "This device was signed out. Your notes and unsent changes are still here.") {
                Button("Sign in") { model.signingIn = true }
            }
        }
        SyncLine()
        if let core = model.core, let state = model.state {
            TimelineView(.everyMinute) { _ in
                VStack(spacing: 8) {
                    ForEach(core.reminders.due(state: state), id: \.id) { alarm in
                        bar("bell.fill", [alarm.title.isEmpty ? "Untitled" : alarm.title, alarm.text].filter { !$0.isEmpty }.joined(separator: ", ")) {
                            Button("Done") { core.reminders.done(id: alarm.id) }
                            Button("Snooze") { core.reminders.snooze(id: alarm.id, minutes: 60) }
                        } open: { model.show(alarm.note) }
                    }
                }
            }
        }
        ForEach(model.notices, id: \.id) { notice in
            bar("exclamationmark.bubble", words(notice)) {
                if notice.what == .copied { Button("Show") { model.show(notice.note); model.core?.sync.dismiss(notice: notice) } }
                Button("OK") { model.core?.sync.dismiss(notice: notice) }
            }
        }
    }

    private func words(_ n: Notice) -> String {
        let title = model.state?.rows.note(id: n.note)?.title ?? ""
        let of = title.isEmpty ? "" : " to “\(title)”"
        switch n.what {
        case .copied: return "Someone else changed the same text. Yours is in a note of its own\(title.isEmpty ? "" : ", “\(title)”")."
        case .gone: return "A change\(of) couldn't be made: the note was deleted, or is no longer shared with you."
        case .denied: return "A change\(of) wasn't made: only the note's owner may do that."
        default: return "A change\(of) wasn't made. The server said: \(n.message)."
        }
    }

    private func bar(_ icon: String, _ text: String, @ViewBuilder buttons: () -> some View, open: (() -> Void)? = nil) -> some View {
        VStack(alignment: .leading, spacing: 8) {
            Label(text, systemImage: icon).font(.callout).onTapGesture { open?() }
            HStack(spacing: 20) { buttons() }.buttonStyle(.borderless).font(.callout.weight(.semibold))
        }
        .padding(12)
        .frame(maxWidth: .infinity, alignment: .leading)
        .background(.tint.opacity(0.12), in: .rect(cornerRadius: 10))
    }
}

/// Cards in columns; each goes in the shortest, so that they read left to right.
private struct Cards: View {
    let cards: [Card]
    let columns: Int

    var body: some View {
        HStack(alignment: .top, spacing: 10) {
            ForEach(Array(sorted.enumerated()), id: \.offset) { _, column in
                LazyVStack(spacing: 10) { ForEach(column, id: \.note.id) { CardView(card: $0) } }.frame(maxWidth: .infinity, alignment: .top)
            }
        }
    }

    private var sorted: [[Card]] {
        if columns == 1 { return [cards] }
        var out = Array(repeating: [Card](), count: columns)
        var heights = Array(repeating: 0, count: columns)
        for card in cards {
            let at = heights.indices.min { heights[$0] < heights[$1] }!
            out[at].append(card)
            let text = min(card.note.body.utf16.count, 300)
            heights[at] += 3 + text / 24 + (card.note.kind == .list ? min(card.open.count, 9) : 0) + (card.labels.isEmpty ? 0 : 1)
        }
        return out
    }
}

private struct CardView: View {
    let card: Card
    @Environment(AppModel.self) private var model

    var body: some View {
        let note = card.note
        let member = card.member
        VStack(alignment: .leading, spacing: 0) {
            Button { if note.trashed == 0 { model.show(note.id) } } label: { words.frame(maxWidth: .infinity, alignment: .leading).padding(12).contentShape(.rect) }
                .buttonStyle(.plain)
                .disabled(note.trashed != 0)
            if note.trashed != 0 && model.core?.notes.isOwner(id: note.id) == true {
                HStack {
                    Button("Restore") { model.core?.notes.restore(id: note.id) }
                    Spacer()
                    Button("Delete", role: .destructive) { model.askToDelete = [note] }
                }
                .buttonStyle(.borderless)
                .font(.callout)
                .padding([.horizontal, .bottom], 12)
            }
        }
        .background(Tint.paper(member.color), in: .rect(cornerRadius: 10))
        .overlay {
            RoundedRectangle(cornerRadius: 10).strokeBorder(model.note == note.id ? AnyShapeStyle(.tint) : AnyShapeStyle(Tint.edge(member.color)), lineWidth: model.note == note.id ? 2 : 1)
                .allowsHitTesting(false)
        }
        #if os(iOS)
        .contentShape(.contextMenuPreview, .rect(cornerRadius: 10))
        #endif
        .contextMenu { if note.trashed == 0 { NoteActions(id: note.id, member: member) } }
        .id(note.id)
    }

    private var words: some View {
        let note = card.note
        let text = MarkdownKt.plainText(text: String(note.body.prefix(600)))
        let open = card.open
        return VStack(alignment: .leading, spacing: 6) {
            HStack(alignment: .firstTextBaseline) {
                if !note.title.isEmpty || (text.isEmpty && open.isEmpty && card.checked == 0) {
                    Text(note.title.isEmpty ? "Untitled" : note.title).font(.headline).lineLimit(3)
                }
                Spacer(minLength: 0)
                if card.member.pinned { Image(systemName: "pin.fill").font(.caption).foregroundStyle(.tint).accessibilityLabel("Pinned") }
            }
            if !text.isEmpty { Text(text).font(.subheadline).lineLimit(9) }
            ForEach(open.prefix(8), id: \.id) { row in
                HStack(alignment: .firstTextBaseline, spacing: 6) {
                    Image(systemName: "square").font(.caption).foregroundStyle(.secondary).accessibilityHidden(true)
                    Text(row.item.text).font(.subheadline).lineLimit(2)
                }
                .padding(.leading, row.sub ? 14 : 0)
            }
            let more = [open.count > 8 ? "\(open.count - 8) more" : "", card.checked > 0 ? "\(card.checked) checked" : ""].filter { !$0.isEmpty }
            if !more.isEmpty { Text(more.joined(separator: ", ")).font(.caption).foregroundStyle(.secondary) }
            chips
        }
        .multilineTextAlignment(.leading)
    }

    @ViewBuilder private var chips: some View {
        VStack(alignment: .leading, spacing: 3) {
            if let next = card.reminder { AlarmChip(time: next.time) }
            if !card.others.isEmpty { Label(card.others.joined(separator: ", "), systemImage: "person.2") }
            if !card.labels.isEmpty { Label(card.labels.map(\.name).joined(separator: ", "), systemImage: "tag") }
            if !model.query.isEmpty && card.member.archived { Label("Archived", systemImage: "archivebox") }
        }
        .labelStyle(Chip()).foregroundStyle(.secondary)
    }
}

struct Chip: LabelStyle {
    func makeBody(configuration: Configuration) -> some View {
        HStack(spacing: 4) {
            configuration.icon.imageScale(.small)
            configuration.title.lineLimit(1)
        }
        .font(.caption)
    }
}

struct AlarmChip: View {
    let time: Int64
    var body: some View {
        let date = Date(core: time)
        Label(date.words, systemImage: "bell").labelStyle(Chip()).foregroundStyle(date < .now ? .red : .secondary)
    }
}

/// What can be done to a note, for the menus on its card and in it.
struct NoteActions: View {
    let id: String
    let member: Member
    @Environment(AppModel.self) private var model

    var body: some View {
        Button(member.pinned ? "Unpin" : "Pin", systemImage: member.pinned ? "pin.slash" : "pin") { model.pin(id) }
        ColorMenu(id: id, member: member)
        Button(member.archived ? "Take out of the archive" : "Archive", systemImage: "archivebox") { model.archive(id) }
        let own = model.core?.notes.isOwner(id: id) == true
        Button(own ? "Move to the trash" : "Leave", systemImage: own ? "trash" : "rectangle.portrait.and.arrow.right", role: .destructive) { model.trash(id) }
    }
}

struct ColorMenu: View {
    let id: String
    let member: Member
    @Environment(AppModel.self) private var model

    var body: some View {
        Picker("Color", systemImage: "paintpalette", selection: Binding { member.color } set: { model.core?.notes.color(id: id, color: $0) }) {
            ForEach(NotesKt.noteColors, id: \.self) { Text($0.isEmpty ? "None" : $0.capitalized).tag($0) }
        }
        .pickerStyle(.menu)
    }
}
