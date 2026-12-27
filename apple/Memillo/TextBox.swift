// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

#if os(iOS)
private typealias NativeView = UITextView
#else
private typealias NativeView = NSTextView
#endif

/// Lets the formatting buttons change the text in a [TextBox].
@MainActor
final class TextBoxControl {
    fileprivate weak var view: NativeView?
    fileprivate var changed: () -> Void = {}

    func wrap(_ before: String, _ after: String? = nil) {
        format { Format.shared.wrap(text: $0, start: $1, end: $2, before: before, after: after ?? before) }
    }

    func prefix(_ mark: String) { format { Format.shared.prefix(text: $0, start: $1, end: $2, mark: mark) } }

    private func format(_ how: (String, Int32, Int32) -> Replacement) {
        guard let view, view.isComposed else { return }
        apply(how(view.whole, Int32(view.selection.location), Int32(NSMaxRange(view.selection))))
    }

    /// As if it was typed, so that it can be undone.
    fileprivate func apply(_ r: Replacement) {
        guard let view else { return }
        view.put(r.text, at: NSRange(location: Int(r.start), length: Int(r.end - r.start)))
        view.selection = NSRange(location: Int(r.from), length: Int(r.to - r.from))
        changed()
    }
}

/// A note's Markdown while it's edited. Others' changes come in without moving the cursor, which SwiftUI's
/// own editor can't do.
struct TextBox {
    let editor: Editor
    let state: CoreState
    let control: TextBoxControl
    let tooLong: () -> Void

    @MainActor
    final class Coordinator: NSObject {
        var parent: TextBox
        init(_ parent: TextBox) { self.parent = parent }

        func save() {
            guard let view = parent.control.view, view.isComposed else { return }
            if !parent.editor.typed(text: view.whole) { parent.tooLong() }
        }

        func enter(in view: NativeViewAlias) -> Bool {
            guard view.isComposed, view.selection.length == 0,
                  let r = Format.shared.enter(text: view.whole, at: Int32(view.selection.location)) else { return false }
            parent.control.apply(r)
            return true
        }

        func takeIn(_ view: NativeViewAlias) {
            // The core mustn't change a text that an input method is still at.
            guard view.isComposed else { return }
            let at = view.selection
            guard let new = parent.editor.incoming(state: parent.state, box: view.whole, start: Int32(at.location), end: Int32(NSMaxRange(at))) else { return }
            view.whole = new.text
            view.selection = NSRange(location: Int(new.start), length: Int(new.end - new.start))
        }
    }

    @MainActor
    func makeCoordinator() -> Coordinator { Coordinator(self) }

    @MainActor
    private func setUp(_ view: NativeView, _ coordinator: Coordinator) {
        control.view = view
        control.changed = { [weak coordinator] in coordinator?.save() }
        view.delegate = coordinator
        view.whole = editor.start
        view.setAccessibilityName("Text")
    }
}

#if os(iOS)
typealias NativeViewAlias = UITextView

extension TextBox: UIViewRepresentable {
    func makeUIView(context: Context) -> UITextView {
        let view = UITextView()
        view.font = .preferredFont(forTextStyle: .body)
        view.adjustsFontForContentSizeCategory = true
        view.backgroundColor = .clear
        view.textContainerInset = UIEdgeInsets(top: 8, left: 11, bottom: 24, right: 11)
        view.alwaysBounceVertical = true
        view.keyboardDismissMode = .interactive
        // Markdown needs its hyphens as they are.
        view.smartDashesType = .no
        view.smartQuotesType = .no
        setUp(view, context.coordinator)
        return view
    }

    func updateUIView(_ view: UITextView, context: Context) {
        context.coordinator.parent = self
        context.coordinator.takeIn(view)
    }
}

extension TextBox.Coordinator: UITextViewDelegate {
    func textViewDidChange(_ view: UITextView) { save() }
    func textViewDidEndEditing(_ view: UITextView) { save() }
    func textView(_ view: UITextView, shouldChangeTextIn range: NSRange, replacementText text: String) -> Bool {
        if text == "\n" { return !enter(in: view) }
        return !losesWords(view, (view.text as NSString).substring(with: range), text)
    }
}

private extension UITextView {
    var isComposed: Bool { markedTextRange == nil }
    var whole: String {
        get { text }
        set {
            let place = contentOffset
            text = newValue
            contentOffset = place
        }
    }
    var selection: NSRange {
        get { selectedRange }
        set { selectedRange = newValue }
    }
    func put(_ new: String, at range: NSRange) {
        guard let from = position(from: beginningOfDocument, offset: range.location), let to = position(from: from, offset: range.length),
              let there = textRange(from: from, to: to) else { return }
        replace(there, withText: new)
    }
    func setAccessibilityName(_ name: String) { accessibilityLabel = name }
}
#else
typealias NativeViewAlias = NSTextView

extension TextBox: NSViewRepresentable {
    func makeNSView(context: Context) -> NSScrollView {
        let scroller = NSTextView.scrollableTextView()
        scroller.drawsBackground = false
        let view = scroller.documentView as! NSTextView
        view.drawsBackground = false
        view.isRichText = false
        view.allowsUndo = true
        view.font = .systemFont(ofSize: 14)
        view.textColor = .textColor
        view.textContainerInset = NSSize(width: 11, height: 8)
        view.isAutomaticDashSubstitutionEnabled = false
        view.isAutomaticQuoteSubstitutionEnabled = false
        setUp(view, context.coordinator)
        return scroller
    }

    func updateNSView(_ scroller: NSScrollView, context: Context) {
        context.coordinator.parent = self
        if let view = control.view { context.coordinator.takeIn(view) }
    }
}

extension TextBox.Coordinator: NSTextViewDelegate {
    func textDidChange(_ notification: Notification) { save() }
    func textDidEndEditing(_ notification: Notification) { save() }
    func textView(_ view: NSTextView, doCommandBy command: Selector) -> Bool {
        if command == #selector(NSResponder.insertNewline) { return enter(in: view) }
        if command == #selector(NSResponder.cancelOperation) {
            AppModel.shared.editing = false
            return true
        }
        return false
    }
}

private extension NSTextView {
    var isComposed: Bool { !hasMarkedText() }
    var whole: String {
        get { string }
        set { string = newValue }
    }
    var selection: NSRange {
        get { selectedRange() }
        set {
            setSelectedRange(newValue)
            scrollRangeToVisible(newValue)
        }
    }
    func put(_ new: String, at range: NSRange) { insertText(new, replacementRange: range) }
    func setAccessibilityName(_ name: String) { setAccessibilityLabel(name) }
}
#endif

extension TextBoxControl {
    func focus() {
        // Once it's in the window.
        Task {
            #if os(iOS)
            view?.becomeFirstResponder()
            #else
            if let view { view.window?.makeFirstResponder(view) }
            #endif
        }
    }
}

/// The text with its formatting bar (NOTE-3): over the keyboard on iOS, at the top on the Mac.
struct TextEditing: View {
    let id: String
    let focused: Bool
    /// The cursor goes here when this changes.
    let focus: Int
    @Environment(AppModel.self) private var model
    @State private var editor: Editor
    @State private var control = TextBoxControl()

    init(id: String, core: Core, focused: Bool, focus: Int = 0) {
        self.id = id
        self.focused = focused
        self.focus = focus
        _editor = SwiftUI.State(initialValue: core.notes.editor(id: id, field: .text))
    }

    var body: some View {
        if let state = model.state {
            let box = TextBox(editor: editor, state: state, control: control) { model.say("This text is too long to save. The end isn't saved.") }
            Group {
                #if os(iOS)
                box.safeAreaInset(edge: .bottom, spacing: 0) { bar.background(.bar) }.onAppear { if focused { control.focus() } }
                #else
                VStack(spacing: 0) {
                    bar
                    Divider()
                    box
                }
                .onAppear { if focused { control.focus() } }
                #endif
            }
            .onChange(of: focus) { control.focus() }
        }
    }

    private var bar: some View {
        ScrollView(.horizontal) {
            HStack(spacing: 2) {
                tool("Bold", "bold", key: "b") { control.wrap("**") }
                tool("Italic", "italic", key: "i") { control.wrap("*") }
                tool("Heading", "textformat.size") { control.prefix("## ") }
                tool("List", "list.bullet") { control.prefix("- ") }
                tool("Checkbox", "checklist") { control.prefix("- [ ] ") }
                tool("Quote", "text.quote") { control.prefix("> ") }
                tool("Code", "chevron.left.forwardslash.chevron.right") { control.wrap("`") }
                tool("Link", "link", key: "k") { control.wrap("[", "](https://)") }
            }
            .padding(.horizontal, 8)
        }
        .scrollIndicators(.hidden)
        .scrollBounceBehavior(.basedOnSize, axes: .horizontal)
    }

    @ViewBuilder private func tool(_ name: String, _ icon: String, key: KeyEquivalent? = nil, action: @escaping () -> Void) -> some View {
        let button = Button(action: action) { Image(systemName: icon).frame(width: 38, height: 38).contentShape(.rect) }
            .buttonStyle(.borderless).accessibilityLabel(name).help(name)
        if let key { button.keyboardShortcut(key) } else { button }
    }
}
