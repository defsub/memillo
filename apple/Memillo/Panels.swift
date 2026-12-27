// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

/// The sheets of a note.
struct PanelView: View {
    let panel: Panel
    let id: String
    let core: Core
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        NavigationStack {
            Group {
                switch panel {
                case .color: ColorPanel(id: id, core: core)
                case .labels: LabelsPanel(id: id, core: core)
                case .share: SharePanel(id: id, core: core)
                case .versions: VersionsPanel(id: id, core: core)
                case .text: TextEditing(id: id, core: core, focused: true).navigationTitle("Text")
                case let .item(item): ItemPanel(id: item, core: core)
                case let .section(section): SectionPanel(note: id, section: section, core: core)
                case .newSection: SectionPanel(note: id, section: nil, core: core)
                case let .remind(item): RemindPanel(note: id, item: item, core: core)
                }
            }
            .formStyle(.grouped)
            .toolbar {
                if [.labels, .share, .text, .color].contains(panel) { ToolbarItem(placement: .confirmationAction) { Button("Done") { dismiss() } } }
                else { ToolbarItem(placement: .cancellationAction) { Button("Cancel") { dismiss() } } }
            }
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
        }
        #if os(macOS)
        .frame(width: 440, height: height)
        #else
        .presentationDetents(panel == .text || panel == .versions ? [.large] : [.medium, .large])
        #endif
    }

    private var height: CGFloat {
        switch panel {
        case .text, .versions: 500
        case .section, .newSection: 150
        case .color: 190
        default: 380
        }
    }
}

private struct ColorPanel: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model

    var body: some View {
        let now = model.state?.rows.member(note: id).color ?? ""
        LazyVGrid(columns: [GridItem(.adaptive(minimum: 48))], spacing: 12) {
            ForEach(NotesKt.noteColors, id: \.self) { color in
                Button { core.notes.color(id: id, color: color) } label: {
                    Circle().fill(Tint.paper(color)).overlay { Circle().strokeBorder(Tint.edge(color), lineWidth: 2) }
                        .overlay { if color == now { Image(systemName: "checkmark") } }
                        .frame(width: 44, height: 44)
                }
                .buttonStyle(.plain)
                .accessibilityLabel(color.isEmpty ? "None" : color)
            }
        }
        .padding()
        .frame(maxHeight: .infinity, alignment: .top)
        .navigationTitle("Color")
    }
}

private struct LabelsPanel: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model
    @State private var name = ""

    var body: some View {
        let on = Set(model.state?.rows.member(note: id).labels ?? [])
        Form {
            Section {
                HStack {
                    TextField("New label", text: $name).onSubmit(add)
                    Button("Add", action: add).disabled(name.trimmingCharacters(in: .whitespaces).isEmpty)
                }
            } footer: { Text("With a slash, as in House/Garden, one label is under another.") }
            ForEach(model.state?.rows.labels ?? [], id: \.id) { label in
                Toggle(label.name, isOn: Binding { on.contains(label.id) } set: { core.notes.label(id: id, label: label.id, on: $0) })
            }
        }
        .navigationTitle("Labels")
    }

    private func add() {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return }
        core.notes.label(id: id, label: core.notes.doNewLabel(name: name), on: true)
        name = ""
    }
}

private struct SharePanel: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model
    @State private var user = ""

    var body: some View {
        let note = model.state?.rows.note(id: id)
        let own = core.notes.isOwner(id: id)
        Form {
            Section {
                ForEach(note?.members ?? [], id: \.self) { member in
                    HStack {
                        Text(member)
                        Spacer()
                        if own { Button("Remove", role: .destructive) { core.notes.unshare(id: id, user: member) }.buttonStyle(.borderless) }
                    }
                }
                if own {
                    HStack {
                        TextField("Their user name", text: $user).plainText().onSubmit(share)
                        Button("Share", action: share).disabled(user.trimmingCharacters(in: .whitespaces).isEmpty)
                    }
                }
            } footer: {
                Text(own ? "People on this server who can see and change this note." : "This is \(note?.owner ?? "")'s note. They choose who has it.")
            }
        }
        .navigationTitle("Share")
    }

    private func share() {
        let name = user.trimmingCharacters(in: .whitespaces)
        if name.isEmpty { return }
        if name == model.state?.user { return model.say("That's you.") }
        core.notes.share(id: id, user: name)
        user = ""
    }
}

private struct VersionsPanel: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var versions: [Version]?
    @State private var chosen = 0
    @State private var error = ""

    var body: some View {
        Group {
            if let versions, !versions.isEmpty {
                VStack(spacing: 0) {
                    Picker("Version", selection: $chosen) {
                        ForEach(versions.indices, id: \.self) { Text("until \(Date(core: versions[$0].time).words), then changed by \(versions[$0].user)").tag($0) }
                    }
                    .labelsHidden()
                    .padding()
                    Divider()
                    ScrollView {
                        VStack(alignment: .leading, spacing: 12) {
                            Text(versions[chosen].title.isEmpty ? "Untitled" : versions[chosen].title).font(.title2.bold())
                            BlocksView(blocks: MarkdownKt.parseMarkdown(text: versions[chosen].body)).textSelection(.enabled)
                        }
                        .padding()
                        .frame(maxWidth: .infinity, alignment: .leading)
                    }
                }
                .toolbar {
                    ToolbarItem(placement: .confirmationAction) {
                        Button("Bring back") {
                            model.editing = false
                            core.notes.bringBack(id: id, version: versions[chosen])
                            model.say("Brought back. What was there before is an earlier version now.")
                            dismiss()
                        }
                    }
                }
            } else {
                Group {
                    if !error.isEmpty { Text(error) }
                    else if versions == nil { ProgressView() }
                    else { Text("There are none yet. They are kept as the title and text change; a list's items have none.") }
                }
                .foregroundStyle(.secondary).multilineTextAlignment(.center).padding().frame(maxWidth: .infinity, maxHeight: .infinity)
            }
        }
        .navigationTitle("Earlier versions")
        .task {
            do { versions = try await core.notes.versions(id: id) } catch { self.error = words(for: error) }
        }
    }
}

private struct ItemPanel: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var text = ""
    @State private var hasDue = false
    @State private var due = Date.now
    @State private var section = ""

    var body: some View {
        if let state = model.state, let item = state.rows.item(id: id) {
            let sections = state.rows.sections(note: item.note)
            Form {
                TextField("Text", text: $text, axis: .vertical).lineLimit(1...6)
                ForEach(links, id: \.self) { Link($0.absoluteString, destination: $0).lineLimit(1) }
                Toggle("Due", isOn: $hasDue.animation())
                if hasDue { DatePicker("Day", selection: $due, displayedComponents: .date) }
                if item.parent.isEmpty && !sections.isEmpty {
                    Picker("Section", selection: $section) {
                        Text("None").tag("")
                        ForEach(sections, id: \.id) { Text($0.name).tag($0.id) }
                    }
                }
                Button("Remind me…", systemImage: "bell") {
                    save(item)
                    model.panel = .remind(item: id)
                }
                Button("Delete", systemImage: "trash", role: .destructive) {
                    dismiss()
                    model.delete(item)
                }
                .tint(.red)
            }
            .navigationTitle("Item")
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") { if save(item) { dismiss() } }.disabled(text.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
            .onAppear {
                text = item.text
                hasDue = !item.due.isEmpty
                due = Day.date(item.due) ?? .now
                section = sections.contains { $0.id == item.section } ? item.section : ""
            }
        }
    }

    private var links: [URL] {
        text.split(whereSeparator: \.isWhitespace).filter { $0.hasPrefix("https://") || $0.hasPrefix("http://") }.compactMap { URL(string: String($0)) }
    }

    @discardableResult
    private func save(_ item: Item) -> Bool {
        if !core.lists.setText(item: id, text: text) {
            model.say("This text is too long for an item.")
            return false
        }
        let day = hasDue ? Day.string(due) : ""
        if day != item.due { core.lists.setDue(item: id, day: day) }
        if item.parent.isEmpty && section != item.section && (section.isEmpty == false || model.state?.rows.sections(note: item.note).contains { $0.id == item.section } == true) {
            core.lists.setSection(item: id, section: section)
        }
        return true
    }
}

private struct SectionPanel: View {
    let note: String
    let section: String?
    let core: Core
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var name = ""
    @FocusState private var focused: Bool

    var body: some View {
        Form { TextField("Name", text: $name, prompt: Text("Such as Dairy")).focused($focused).onSubmit(save) }
            .navigationTitle(section == nil ? "New section" : "Rename section")
            .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Save", action: save).disabled(name.trimmingCharacters(in: .whitespaces).isEmpty) } }
            .onAppear {
                name = model.state?.rows.sections(note: note).first { $0.id == section }?.name ?? ""
                focused = true
            }
    }

    private func save() {
        if name.trimmingCharacters(in: .whitespaces).isEmpty { return }
        if let section { core.lists.renameSection(section: section, name: name) } else { _ = core.lists.addSection(note: note, name: name) }
        dismiss()
    }
}

private struct RemindPanel: View {
    let note: String
    let item: String
    let core: Core
    @Environment(AppModel.self) private var model
    @Environment(\.dismiss) private var dismiss
    @State private var time = at(1, 9)

    var body: some View {
        let old = model.state.flatMap { core.reminders.of(state: $0, note: note, item: item) }
        Form {
            Section {
                if Calendar.current.component(.hour, from: .now) < 18 { Button("This evening") { set(Self.at(0, 18)) } }
                Button("Tomorrow morning") { set(Self.at(1, 9)) }
                Button("Next week") { set(Self.at(7, 9)) }
            }
            Section { DatePicker("At", selection: $time) }
            if let old {
                Button("No reminder", role: .destructive) {
                    core.reminders.remove(id: old.id)
                    dismiss()
                }
            }
        }
        .navigationTitle("Remind me")
        .toolbar { ToolbarItem(placement: .confirmationAction) { Button("Set") { set(time) } } }
        .onAppear { if let old { time = Date(core: old.time) } }
    }

    private func set(_ date: Date) {
        core.reminders.set(note: note, item: item, time: date.core)
        model.say("You'll be reminded \(date.words).")
        dismiss()
    }

    private static func at(_ days: Int, _ hour: Int) -> Date {
        let day = Calendar.current.date(byAdding: .day, value: days, to: .now)!
        return Calendar.current.date(bySettingHour: hour, minute: 0, second: 0, of: day)!
    }
}
