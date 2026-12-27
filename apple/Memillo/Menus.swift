// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

/// The Mac's menus, and an iPad's with a keyboard (APP-5).
struct Menus: Commands {
    let model: AppModel

    var body: some Commands {
        let ready = model.core != nil && model.session != .none
        let note = model.note.flatMap { model.state?.rows.note(id: $0) }
        let live = note != nil && note?.trashed == 0
        let item = model.line.flatMap { model.state?.rows.item(id: $0) }.flatMap { $0.deleted || !live ? nil : $0 }
        CommandGroup(replacing: .newItem) {
            Button("New Note") { model.create(.text) }.keyboardShortcut("n").disabled(!ready)
            Button("New List") { model.create(.list) }.keyboardShortcut("l").disabled(!ready)
        }
        CommandGroup(after: .textEditing) {
            Button("Search Notes") {
                model.column = .content
                model.searching = true
            }
            .keyboardShortcut("f").disabled(!ready)
        }
        CommandGroup(before: .sidebar) {
            Button("Notes") { model.go(.home) }.keyboardShortcut("1").disabled(!ready)
            Button("Reminders") { model.go(.reminders) }.keyboardShortcut("2").disabled(!ready)
            Button("Archive") { model.go(.archive) }.keyboardShortcut("3").disabled(!ready)
            Button("Trash") { model.go(.trash) }.keyboardShortcut("4").disabled(!ready)
            Divider()
            Button("Next Note") { model.step(1) }.keyboardShortcut(.downArrow, modifiers: [.command, .control]).disabled(!ready)
            Button("Previous Note") { model.step(-1) }.keyboardShortcut(.upArrow, modifiers: [.command, .control]).disabled(!ready)
            Button("Refresh") { Task { do { try await model.core?.sync.refresh() } catch { model.say(words(for: error)) } } }.keyboardShortcut("r").disabled(!ready)
            Divider()
        }
        CommandMenu("Note") {
            Group {
                if note?.kind == .list {
                    Button(model.shopping ? "Done Shopping" : "Shopping View") { model.shopping.toggle() }.keyboardShortcut("s", modifiers: [.command, .option])
                } else {
                    Button(model.editing ? "Done Editing" : "Edit") { model.editing.toggle() }.keyboardShortcut("e")
                }
                Divider()
                Button("Pin or Unpin") { note.map { model.pin($0.id) } }.keyboardShortcut("p", modifiers: [.command, .shift])
                Button("Remind Me…") { model.panel = .remind(item: "") }.keyboardShortcut("r", modifiers: [.command, .shift])
                Button("Labels…") { model.panel = .labels }.keyboardShortcut("l", modifiers: [.command, .shift])
                Button("Color…") { model.panel = .color }.keyboardShortcut("c", modifiers: [.command, .shift])
                Button("Share…") { model.panel = .share }.keyboardShortcut("s", modifiers: [.command, .shift])
                Button("Earlier Versions…") { model.panel = .versions }
                Divider()
                Button("Archive or Take Out") { note.map { model.archive($0.id) } }.keyboardShortcut("a", modifiers: [.command, .shift])
                Button("Move to the Trash") { note.map { model.trash($0.id) } }.keyboardShortcut(.delete, modifiers: [.command, .shift])
            }
            .disabled(!live)
        }
        CommandMenu("Item") {
            Group {
                Button("Check or Uncheck") { item.map(model.check) }.keyboardShortcut("d")
                Button("Edit…") { item.map { model.panel = .item($0.id) } }.keyboardShortcut("i", modifiers: [.command, .shift])
                Divider()
                Button("Move Up") { item.map { model.core?.lists.nudge(item: $0.id, down: false) } }.keyboardShortcut(.upArrow, modifiers: [.command, .option])
                Button("Move Down") { item.map { model.core?.lists.nudge(item: $0.id, down: true) } }.keyboardShortcut(.downArrow, modifiers: [.command, .option])
                Button("Indent") { item.map { model.core?.lists.indent(item: $0.id, on: true) } }.keyboardShortcut("]")
                Button("Outdent") { item.map { model.core?.lists.indent(item: $0.id, on: false) } }.keyboardShortcut("[")
                Divider()
                Button("Delete") { item.map(model.delete) }.keyboardShortcut(.delete)
            }
            .disabled(item == nil)
            Divider()
            Button("New Section…") { model.panel = .newSection }.disabled(!live || note?.kind != .list)
        }
    }
}
