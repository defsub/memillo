// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

#if os(iOS)
import AppIntents

/// The check boxes in the widget.
struct CheckItem: AppIntent {
    static let title: LocalizedStringResource = "Check an item"
    static let isDiscoverable = false

    @Parameter(title: "Item") var item: String

    init() {}
    init(item: String) { self.item = item }

    func perform() async throws -> some IntentResult {
        #if APP
        await AppModel.shared.check(fromWidget: item)
        #else
        // The app does it when it's opened.
        Handoff.leave(Handoff.Left(item: item))
        var lists = Handoff.lists()
        for i in lists.lists.indices where lists.lists[i].rows.contains(where: { $0.id == item }) {
            lists.lists[i].rows.removeAll { $0.id == item }
            lists.lists[i].open -= 1
        }
        Handoff.save(lists)
        #endif
        return .result()
    }
}

/// This has it run in the app, which then sends the change at once.
@available(iOSApplicationExtension, unavailable)
extension CheckItem: ForegroundContinuableIntent {}
#endif
