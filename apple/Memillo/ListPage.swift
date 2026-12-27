// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

/// A list: adding on top, then what's open with its sections, then what's checked.
struct ListPage: View {
    let note: Note
    let state: CoreState
    let core: Core
    @Environment(AppModel.self) private var model
    /// Where new items go.
    @State private var section = ""
    @State private var adding = 0

    var body: some View {
        @Bindable var model = model
        let contents = core.lists.contents(state: state, note: note.id)
        let lines = contents.open
        let off = note.trashed != 0
        ScrollViewReader { reader in
            List(selection: selection) {
                Group {
                    Group {
                        if !model.shopping {
                            TitleField(id: note.id, core: core) { adding += 1 }.listRowSeparator(.hidden)
                            if !note.body.isEmpty {
                                BlocksView(blocks: MarkdownKt.parseMarkdown(text: note.body)) {
                                    _ = core.notes.setText(id: note.id, text: MarkdownKt.tick(text: note.body, line: $0.line, checked: !$0.checked))
                                }
                            }
                            if !off { Adder(note: note, state: state, core: core, section: $section, focus: adding) }
                        }
                    }
                    .selectionDisabled()
                    ForEach(lines, id: \.id) { line in
                        Group {
                            if let entry = line as? LineEntry {
                                ItemRow(item: entry.item, sub: entry.sub, off: off, state: state)
                            } else if let head = line as? LineHead {
                                SectionRow(section: head.section, off: off, core: core, state: state) {
                                    section = head.section.id
                                    adding += 1
                                    reader.scrollTo("add")
                                }
                                .selectionDisabled()
                            }
                        }
                        .moveDisabled(off || line is LineHead)
                    }
                    .onMove { from, to in move(lines, from, to) }
                    Group {
                        if !lines.contains(where: { $0 is LineEntry }) && !contents.checked.isEmpty {
                            Text("All done.").foregroundStyle(.secondary).frame(maxWidth: .infinity).padding(.vertical, 12)
                        }
                        if !contents.checked.isEmpty { checkedHead(contents.checked.count, off) }
                    }
                    .selectionDisabled()
                    if !model.settings.hideChecked {
                        ForEach(contents.checked, id: \.id) { ItemRow(item: $0, sub: !$0.parent.isEmpty, off: off, state: state) }
                    }
                    Foot(note: note).selectionDisabled().listRowSeparator(.hidden)
                }
                #if os(iOS)
                .listRowBackground(Color.clear)
                #endif
            }
            .listStyle(.plain)
            .scrollContentBackground(.hidden)
            .environment(\.defaultMinListRowHeight, 10)
            .animation(.default, value: contents)
            #if os(macOS)
            .onKeyPress(.space) { press { model.check($0) } }
            .onKeyPress(.return) { press { model.panel = .item($0.id) } }
            .onKeyPress(.delete) { press { model.delete($0) } }
            #else
            .scrollDismissesKeyboard(.interactively)
            #endif
        }
    }

    /// The keyboard's place in the list; on iOS a tap checks, and nothing is selected.
    private var selection: Binding<String?> {
        #if os(macOS)
        Binding { model.line } set: { model.line = $0 }
        #else
        .constant(nil)
        #endif
    }

    private func press(_ action: (Item) -> Void) -> KeyPress.Result {
        guard let id = model.line, let item = state.rows.item(id: id) else { return .ignored }
        action(item)
        return .handled
    }

    private func move(_ lines: [any Line], _ from: IndexSet, _ to: Int) {
        guard let from = from.first, let entry = lines[from] as? LineEntry else { return }
        func moves(_ line: any Line) -> Bool {
            line.id == entry.id || { $0?.sub == true && $0?.item.parent == entry.id }(line as? LineEntry)
        }
        let above = lines[..<to].filter { !moves($0) }
        let next = lines[to...].first { !moves($0) } as? LineEntry
        // Between two that are under another, it's under that too; and one that was, stays so if it can.
        let sub = next?.sub == true || entry.sub && above.last is LineEntry
        core.lists.move(item: entry.id, index: Int32(above.count), sub: sub)
    }

    private func checkedHead(_ count: Int, _ off: Bool) -> some View {
        HStack {
            Button {
                model.change { $0.doCopy(theme: $0.theme, grid: $0.grid, hideChecked: !$0.hideChecked) }
            } label: {
                Label("Checked (\(count))", systemImage: model.settings.hideChecked ? "chevron.right" : "chevron.down").font(.subheadline.weight(.medium))
            }
            Spacer()
            if !off {
                Menu("Uncheck or delete all", systemImage: "ellipsis") {
                    Button("Uncheck all", systemImage: "arrow.uturn.backward") { model.say("\(plural(count, "item")) unchecked.", undo: core.lists.uncheckAll(note: note.id)) }
                    Button("Delete checked", systemImage: "trash", role: .destructive) { model.say("\(plural(count, "item")) deleted.", undo: core.lists.deleteChecked(note: note.id)) }
                }
                .labelStyle(.iconOnly)
                .menuIndicator(.hidden)
                .fixedSize()
            }
        }
        .buttonStyle(.borderless)
        .foregroundStyle(.secondary)
        .padding(.top, 8)
    }
}

private struct Adder: View {
    let note: Note
    let state: CoreState
    let core: Core
    @Binding var section: String
    let focus: Int
    @Environment(AppModel.self) private var model
    @State private var text = ""
    @State private var chosen = -1
    #if os(iOS)
    @State private var focused = false
    @State private var field = ItemField.Control()
    #else
    @FocusState private var focused: Bool
    #endif

    var body: some View {
        let past = focused ? core.lists.suggestions(note: note.id, typed: text, most: 6) : []
        let sections = state.rows.sections(note: note.id)
        VStack(alignment: .leading, spacing: 0) {
            HStack(spacing: 10) {
                Image(systemName: "plus").foregroundStyle(.tint)
                #if os(iOS)
                ItemField(prompt: "Add an item", control: field) { text = $0 } focused: { focused = $0 } enter: { enter($0) }
                #else
                // With more than one line, so that what's pasted keeps its lines.
                TextField("Add an item", text: $text, axis: .vertical)
                    .textFieldStyle(.plain)
                    .focused($focused)
                    .onChange(of: text) { _, new in
                        chosen = -1
                        if new.contains(where: \.isNewline) { enter(new) }
                    }
                    .onSubmit {
                        if let item = past[safe: chosen] { take(item.text) } else { enter(text) }
                        focused = true
                    }
                    .onKeyPress(.downArrow) { choose(1, past.count) }
                    .onKeyPress(.upArrow) { choose(-1, past.count) }
                #endif
                if !sections.isEmpty {
                    Picker("Section", selection: $section) {
                        Text("No section").tag("")
                        ForEach(sections, id: \.id) { Text($0.name).tag($0.id) }
                    }
                    .labelsHidden()
                    .fixedSize()
                    .onChange(of: sections.map(\.id)) { _, ids in if !ids.contains(section) { section = "" } }
                }
            }
            ForEach(Array(past.enumerated()), id: \.element.id) { i, item in
                Button { take(item.text) } label: {
                    HStack {
                        Text(item.text)
                        Spacer()
                        Text(item.deleted ? sections.first { $0.id == item.section }?.name ?? "" : "checked").font(.footnote).foregroundStyle(.secondary)
                    }
                    .padding(.vertical, 8)
                    .padding(.horizontal, 6)
                    .background(i == chosen ? AnyShapeStyle(.tint.opacity(0.2)) : AnyShapeStyle(.clear), in: .rect(cornerRadius: 6))
                    .contentShape(.rect)
                }
                .buttonStyle(.plain)
                .padding(.leading, 20)
            }
            .padding(.top, 4)
        }
        .padding(.vertical, 4)
        .id("add")
        .onChange(of: focus) {
            #if os(iOS)
            field.focus()
            #else
            focused = true
            #endif
        }
    }

    private func choose(_ by: Int, _ count: Int) -> KeyPress.Result {
        if count == 0 { return .ignored }
        let n = count + 1 // one more, for none
        chosen = (chosen + 1 + by + n) % n - 1
        return .handled
    }

    private func take(_ item: String) {
        text = ""
        #if os(iOS)
        field.clear()
        #endif
        add(item)
    }

    private func enter(_ typed: String) {
        text = ""
        let lines = typed.split(whereSeparator: \.isNewline).filter { !$0.allSatisfy(\.isWhitespace) }
        if lines.count > 1 {
            let count = core.lists.addLines(note: note.id, text: lines.joined(separator: "\n"), section: section)
            model.say("\(plural(Int(count), "item")) added.")
        } else if let line = lines.first {
            // One that's too long for an item is split, not cut.
            if line.utf8.count > Int(Limits.shared.ITEM) { core.lists.addLines(note: note.id, text: String(line), section: section) } else { add(String(line)) }
        }
    }

    private func add(_ item: String) {
        if let there = core.lists.add(note: note.id, text: item, section: section) as? AddedThere {
            let to = section
            model.say(AppModel.Message(text: "“\(there.item.text)” is on the list already.", button: "Add again") { core.lists.addAgain(note: note.id, text: item, section: to) })
        }
    }
}

private struct ItemRow: View {
    let item: Item
    let sub: Bool
    let off: Bool
    let state: CoreState
    @Environment(AppModel.self) private var model

    var body: some View {
        let large = model.shopping
        let alarm = model.core?.reminders.of(state: state, note: item.note, item: item.id)
        HStack(spacing: 6) {
            #if os(macOS)
            // Elsewhere in the row a click selects it, and a drag moves it.
            if large { checkButton { row(alarm, large) } } else {
                HStack(alignment: .firstTextBaseline, spacing: 10) {
                    checkButton { box }
                    words(alarm)
                }
                .padding(.vertical, 3)
            }
            #else
            checkButton { row(alarm, large) }
            #endif
            if !off && !large {
                Button { model.panel = .item(item.id) } label: { Image(systemName: "ellipsis").foregroundStyle(.secondary).frame(width: 30, height: 28).contentShape(.rect) }
                    .buttonStyle(.borderless)
                    .accessibilityLabel("Edit \(item.text)")
            }
        }
        .padding(.leading, sub ? 28 : 0)
        #if os(macOS)
        .contextMenu { if !off { menu } }
        #else
        // No menu here: it would come before a drag. All it has is behind … and the swipes.
        .swipeActions(edge: .trailing) { if !off { Button("Delete", systemImage: "trash", role: .destructive) { model.delete(item) }.tint(.red) } }
        .swipeActions(edge: .leading) {
            if !off && !item.checked { Button(sub ? "Outdent" : "Indent", systemImage: sub ? "decrease.indent" : "increase.indent") { model.core?.lists.indent(item: item.id, on: !sub) }.tint(.teal) }
        }
        #endif
    }

    private var box: some View {
        Image(systemName: item.checked ? "checkmark.square.fill" : "square").foregroundStyle(item.checked ? AnyShapeStyle(.tint) : AnyShapeStyle(.secondary))
    }

    private func words(_ alarm: Reminder?) -> some View {
        VStack(alignment: .leading, spacing: 2) {
            Text(item.text).strikethrough(item.checked).foregroundStyle(item.checked ? .secondary : .primary)
            if !item.due.isEmpty || alarm != nil {
                ViewThatFits(in: .horizontal) {
                    HStack(spacing: 10) { times(alarm) }
                    VStack(alignment: .leading, spacing: 2) { times(alarm) }
                }
            }
        }
        .frame(maxWidth: .infinity, alignment: .leading)
    }

    @ViewBuilder private func times(_ alarm: Reminder?) -> some View {
        if !item.due.isEmpty {
            Label("due \(Day.words(item.due))", systemImage: "calendar").labelStyle(Chip()).foregroundStyle(Day.isPast(item.due) && !item.checked ? .red : .secondary)
        }
        if let alarm { AlarmChip(time: alarm.time) }
    }

    private func row(_ alarm: Reminder?, _ large: Bool) -> some View {
        HStack(alignment: .firstTextBaseline, spacing: large ? 16 : 10) {
            box
            words(alarm)
        }
        .font(large ? .title2 : .body)
        .padding(.vertical, large ? 10 : 3)
        .contentShape(.rect)
    }

    private func checkButton(@ViewBuilder _ label: () -> some View) -> some View {
        Button { model.check(item) } label: { label() }
            .buttonStyle(.plain)
            .disabled(off)
            .accessibilityLabel(item.text)
            .accessibilityValue(item.checked ? "Checked" : "Not checked")
            .accessibilityAddTraits(.isToggle)
    }

    #if os(macOS)
    @ViewBuilder private var menu: some View {
        Button("Edit…", systemImage: "pencil") { model.panel = .item(item.id) }
        Button("Remind me…", systemImage: "bell") { model.panel = .remind(item: item.id) }
        if !item.checked {
            Button(sub ? "Outdent" : "Indent", systemImage: sub ? "decrease.indent" : "increase.indent") { model.core?.lists.indent(item: item.id, on: !sub) }
        }
        Button("Delete", systemImage: "trash", role: .destructive) { model.delete(item) }
    }
    #endif
}

private struct SectionRow: View {
    let section: ListSection
    let off: Bool
    let core: Core
    let state: CoreState
    let add: () -> Void
    @Environment(AppModel.self) private var model

    var body: some View {
        HStack {
            Text(section.name).font(.headline).foregroundStyle(.tint).accessibilityAddTraits(.isHeader)
            Spacer()
            if !off && !model.shopping {
                Button("Add to \(section.name)", systemImage: "plus", action: add)
                Menu("Section \(section.name)", systemImage: "ellipsis") {
                    let all = state.rows.sections(note: section.note).map(\.id)
                    let at = all.firstIndex(of: section.id) ?? 0
                    Button("Rename…", systemImage: "pencil") { model.panel = .section(section.id) }
                    if at > 0 { Button("Move up", systemImage: "arrow.up") { core.lists.moveSection(section: section.id, index: Int32(at - 1)) } }
                    if at < all.count - 1 { Button("Move down", systemImage: "arrow.down") { core.lists.moveSection(section: section.id, index: Int32(at + 1)) } }
                    Button("Delete, keep its items", systemImage: "trash", role: .destructive) { core.lists.deleteSection(section: section.id) }
                }
                .menuIndicator(.hidden)
                .fixedSize()
            }
        }
        .labelStyle(.iconOnly)
        .buttonStyle(.borderless)
        .padding(.top, 10)
    }
}
