// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import SwiftUI
import UniformTypeIdentifiers

#if os(iOS)
typealias Controller = UIViewController
#else
typealias Controller = NSViewController
#endif

/// Leaves what's shared for the app, which has it as soon as it's opened.
final class ShareController: Controller {
    private let shared = Shared()

    #if os(iOS)
    override func viewDidLoad() {
        super.viewDidLoad()
        let host = UIHostingController(rootView: form)
        addChild(host)
        host.view.frame = view.bounds
        host.view.autoresizingMask = [.flexibleWidth, .flexibleHeight]
        view.addSubview(host.view)
        host.didMove(toParent: self)
        Task { await shared.load(extensionContext) }
    }
    #else
    override func loadView() {
        view = NSHostingView(rootView: form.frame(width: 400, height: 320))
        Task { await shared.load(extensionContext) }
    }
    #endif

    private var form: ShareForm {
        ShareForm(shared: shared) { [weak self] in
            self?.extensionContext?.completeRequest(returningItems: nil)
        } cancel: { [weak self] in
            self?.extensionContext?.cancelRequest(withError: CocoaError(.userCancelled))
        }
    }
}

@MainActor @Observable
final class Shared {
    var title = ""
    var text = ""
    var loaded = false

    func load(_ context: NSExtensionContext?) async {
        var texts: [String] = []
        for case let item as NSExtensionItem in context?.inputItems ?? [] {
            title = item.attributedTitle?.string ?? title
            for provider in item.attachments ?? [] {
                // A file has a URL too, but only one on this device.
                if provider.hasItemConformingToTypeIdentifier(UTType.url.identifier), let url = await load(URL.self, provider), !url.isFileURL {
                    texts.append(url.absoluteString)
                } else if provider.hasItemConformingToTypeIdentifier(UTType.text.identifier), let text = await load(String.self, provider) {
                    texts.append(text)
                }
            }
            // A page's name, or the text that was selected.
            if let said = item.attributedContentText?.string.trimmingCharacters(in: .whitespacesAndNewlines), !said.isEmpty, !texts.contains(where: { $0.contains(said) }) {
                if title.isEmpty && !said.contains(where: \.isNewline) && said.count <= 200 { title = said } else { texts.insert(said, at: 0) }
            }
        }
        text = texts.joined(separator: "\n")
        loaded = true
    }

    /// An item has no title: it goes in front of the text, on the same line if there's one.
    func joinTitle() {
        let title = title.trimmingCharacters(in: .whitespacesAndNewlines)
        if title.isEmpty { return }
        text = text.isEmpty ? title : title + (text.contains(where: \.isNewline) ? "\n" : " ") + text
        self.title = ""
    }

    private func load<T: _ObjectiveCBridgeable>(_ type: T.Type, _ provider: NSItemProvider) async -> T? where T._ObjectiveCType: NSItemProviderReading {
        await withCheckedContinuation { done in
            _ = provider.loadObject(ofClass: type) { value, _ in done.resume(returning: value) }
        }
    }
}

struct ShareForm: View {
    @Bindable var shared: Shared
    let done: () -> Void
    let cancel: () -> Void
    @State private var list = ""
    @State private var failed = false
    private let lists = Handoff.lists().lists

    var body: some View {
        NavigationStack {
            Form {
                Picker("Save to", selection: $list) {
                    Text("A new note").tag("")
                    ForEach(lists) { Text($0.title.isEmpty ? "Untitled" : $0.title).tag($0.id) }
                }
                .onChange(of: list) { if !list.isEmpty { shared.joinTitle() } }
                if list.isEmpty { TextField("Title", text: $shared.title) }
                Section {
                    TextField("Text", text: $shared.text, axis: .vertical).lineLimit(4...12)
                } footer: {
                    if failed { Text("It couldn't be saved.").foregroundStyle(.red) }
                    else if !list.isEmpty { Text("Each line becomes an item.") }
                }
            }
            .formStyle(.grouped)
            .navigationTitle("Memillo")
            #if os(iOS)
            .navigationBarTitleDisplayMode(.inline)
            #endif
            .toolbar {
                ToolbarItem(placement: .cancellationAction) { Button("Cancel", action: cancel) }
                ToolbarItem(placement: .confirmationAction) {
                    Button("Save") {
                        let left = Handoff.Left(list: list.isEmpty ? nil : list, title: list.isEmpty ? shared.title : "", text: shared.text)
                        if Handoff.leave(left) { done() } else { failed = true }
                    }
                    .disabled(!shared.loaded || (shared.text + shared.title).trimmingCharacters(in: .whitespacesAndNewlines).isEmpty)
                }
            }
        }
    }
}
