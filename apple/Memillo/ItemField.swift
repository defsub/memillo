// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#if os(iOS)
import SwiftUI

/// The field to add items with. SwiftUI's own loses letters of someone who types fast, as it writes its text
/// back while the list around it is drawn anew; and it lets go of the keyboard at Enter.
struct ItemField: UIViewRepresentable {
    @MainActor
    final class Control {
        fileprivate weak var field: UITextField?
        func clear() { field?.text = "" }
        func focus() { field?.becomeFirstResponder() }
    }

    let prompt: String
    let control: Control
    let changed: (String) -> Void
    let focused: (Bool) -> Void
    /// Gets the text, which may have several lines if it was pasted, when the field is empty already.
    let enter: (String) -> Void

    final class Coordinator: NSObject, UITextFieldDelegate {
        var parent: ItemField
        init(_ parent: ItemField) { self.parent = parent }

        @objc func edited(_ field: UITextField) { parent.changed(field.text ?? "") }
        func textFieldDidBeginEditing(_ field: UITextField) { parent.focused(true) }
        func textFieldDidEndEditing(_ field: UITextField) { parent.focused(false) }

        func textFieldShouldReturn(_ field: UITextField) -> Bool {
            let text = field.text ?? ""
            field.text = ""
            parent.changed("")
            if text.isEmpty { field.resignFirstResponder() } else { parent.enter(text) }
            return false
        }

        func textField(_ field: UITextField, shouldChangeCharactersIn range: NSRange, replacementString string: String) -> Bool {
            let old = (field.text ?? "") as NSString
            guard string.trimmingCharacters(in: .whitespacesAndNewlines).contains(where: \.isNewline) else {
                return !losesWords(field, old.substring(with: range), string)
            }
            let text = old.replacingCharacters(in: range, with: string)
            field.text = ""
            parent.changed("")
            parent.enter(text)
            return false
        }
    }

    /// The system's makes one line of pasted lines before it asks the delegate.
    private final class Field: UITextField {
        override func paste(_ sender: Any?) {
            guard let text = UIPasteboard.general.string, let range = selectedTextRange,
                  text.trimmingCharacters(in: .whitespacesAndNewlines).contains(where: \.isNewline) else { return super.paste(sender) }
            let start = offset(from: beginningOfDocument, to: range.start), length = offset(from: range.start, to: range.end)
            _ = delegate?.textField?(self, shouldChangeCharactersIn: NSRange(location: start, length: length), replacementString: text)
        }
    }

    func makeCoordinator() -> Coordinator { Coordinator(self) }

    func makeUIView(context: Context) -> UITextField {
        let field = Field()
        field.placeholder = prompt
        field.accessibilityLabel = prompt
        field.font = .preferredFont(forTextStyle: .body)
        field.adjustsFontForContentSizeCategory = true
        field.returnKeyType = .next
        field.clearButtonMode = .whileEditing
        field.delegate = context.coordinator
        field.addTarget(context.coordinator, action: #selector(Coordinator.edited), for: .editingChanged)
        field.setContentCompressionResistancePriority(.defaultLow, for: .horizontal)
        field.setContentHuggingPriority(.required, for: .vertical)
        control.field = field
        return field
    }

    func updateUIView(_ field: UITextField, context: Context) { context.coordinator.parent = self }
}

/// Whether the keyboard is about to "correct" text with fewer words than it had. Right after the app itself
/// changed the text, it may still know only the start of what was typed since, and put that for all of it.
@MainActor
func losesWords(_ field: UITextInput & UIResponder, _ old: String, _ new: String) -> Bool {
    func words(_ text: String) -> Int { text.split(whereSeparator: \.isWhitespace).count }
    return !new.isEmpty && field.selectedTextRange?.isEmpty == true && field.undoManager?.isUndoing != true && field.undoManager?.isRedoing != true
        && words(new) < words(old)
}
#endif
