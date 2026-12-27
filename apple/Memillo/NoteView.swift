// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

struct NoteView: View {
    let id: String
    let core: Core
    @Environment(AppModel.self) private var model
    /// Counts up to put the cursor in the text.
    @State private var toText = 0

    var body: some View {
        if let state = model.state, let note = state.rows.note(id: id) {
            let member = state.rows.member(note: id)
            Group {
                if note.kind == .list {
                    ListPage(note: note, state: state, core: core)
                } else if model.editing && note.trashed == 0 {
                    VStack(spacing: 0) {
                        TitleField(id: id, core: core) { toText += 1 }.padding(.horizontal, 16).padding(.top, 10)
                        TextEditing(id: id, core: core, focused: !model.isNew(id), focus: toText)
                    }
                } else {
                    reading(note)
                }
            }
            .background { Tint.paper(member.color).ignoresSafeArea() }
            .toolbar { if model.shopping { shoppingTools(note) } else { tools(note, member) } }
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #else
            .navigationTitle(note.title.isEmpty ? "Untitled" : note.title)
            #endif
            .sheet(item: Bindable(model).panel) { PanelView(panel: $0, id: id, core: core) }
        }
    }

    private func reading(_ note: Note) -> some View {
        GeometryReader { page in
            ScrollView {
                VStack(alignment: .leading, spacing: 12) {
                    TitleField(id: id, core: core) { model.editing = true }
                    BlocksView(blocks: MarkdownKt.parseMarkdown(text: note.body), tick: tick(note)).textSelection(.enabled)
                    Foot(note: note)
                }
                .padding(16)
                .frame(maxWidth: 760, alignment: .leading)
                // Also below a short text, a tap begins editing.
                .frame(maxWidth: .infinity, minHeight: page.size.height, alignment: .top)
                .contentShape(.rect)
                .onTapGesture { if note.trashed == 0 { model.editing = true } }
            }
        }
    }

    private func tick(_ note: Note) -> ((BlockCheckbox) -> Void)? {
        if note.trashed != 0 { return nil }
        return { _ = core.notes.setText(id: note.id, text: MarkdownKt.tick(text: note.body, line: $0.line, checked: !$0.checked)) }
    }

    @ToolbarContentBuilder private func shoppingTools(_ note: Note) -> some ToolbarContent {
        ToolbarItem(placement: .principal) { Text(note.title.isEmpty ? "List" : note.title).font(.headline) }
        ToolbarItem(placement: .primaryAction) { Button("Done shopping") { model.shopping = false } }
    }

    @ToolbarContentBuilder private func tools(_ note: Note, _ member: Member) -> some ToolbarContent {
        ToolbarItemGroup(placement: .primaryAction) {
            if note.kind == .list {
                Button("Shopping view", systemImage: "cart") { model.shopping = true }.help("Large rows, and the screen stays on")
            } else if model.editing {
                Button("Done") { model.editing = false }.fontWeight(.semibold)
            } else {
                Button("Edit", systemImage: "pencil") { model.editing = true }
            }
            Button("Remind me", systemImage: core.reminders.of(state: model.state!, note: id, item: "") == nil ? "bell" : "bell.fill") { model.panel = .remind(item: "") }
            Button("Share", systemImage: note.members.isEmpty ? "person.badge.plus" : "person.2.fill") { model.panel = .share }
            Menu("More", systemImage: "ellipsis.circle") {
                NoteActions(id: id, member: member)
                Divider()
                Button("Labels…", systemImage: "tag") { model.panel = .labels }
                if note.kind == .list {
                    Button("Add a section…", systemImage: "text.line.first.and.arrowtriangle.forward") { model.panel = .newSection }
                    Button(note.body.isEmpty ? "Add a text…" : "Edit the text…", systemImage: "text.alignleft") { model.panel = .text }
                    Button("Turn into a note", systemImage: "note.text") { core.notes.toText(id: id) }
                } else {
                    Button("Turn into a list", systemImage: "checklist") {
                        model.editing = false
                        core.notes.toList(id: id)
                    }
                }
                Button("Earlier versions…", systemImage: "clock.arrow.circlepath") { model.panel = .versions }
            }
        }
    }
}

struct Foot: View {
    let note: Note
    @Environment(AppModel.self) private var model

    var body: some View {
        let others = ([note.owner] + note.members).filter { $0 != model.state?.user }
        let changed = note.changed > 0 ? "Changed \(Date(core: note.changed).words)" : ""
        Text([changed, others.isEmpty ? "" : "shared with \(others.joined(separator: ", "))"].filter { !$0.isEmpty }.joined(separator: ", "))
            .font(.footnote).foregroundStyle(.secondary).padding(.top, 8)
    }
}

struct TitleField: View {
    let id: String
    /// After Enter.
    let next: () -> Void
    @State private var editor: Editor
    @State private var text: String
    @FocusState private var focused: Bool
    @Environment(AppModel.self) private var model

    init(id: String, core: Core, next: @escaping () -> Void) {
        self.id = id
        self.next = next
        let editor = core.notes.editor(id: id, field: .title)
        _editor = SwiftUI.State(initialValue: editor)
        _text = SwiftUI.State(initialValue: editor.start)
    }

    var body: some View {
        TextField("Title", text: $text)
            .textFieldStyle(.plain)
            .font(.title2.bold())
            .focused($focused)
            .submitLabel(.next)
            .onSubmit(next)
            .disabled(model.state?.rows.note(id: id)?.trashed != 0)
            .onChange(of: text) { if !editor.typed(text: text) { model.say("This title is too long to save.") } }
            .onChange(of: model.state) {
                if let state = model.state, let new = editor.incoming(state: state, box: text, start: 0, end: 0) { text = new.text }
            }
            .task {
                guard model.isNew(id), text.isEmpty else { return }
                // Once the page is in place, or the keyboard doesn't come.
                try? await Task.sleep(for: .milliseconds(350))
                focused = true
            }
    }
}
