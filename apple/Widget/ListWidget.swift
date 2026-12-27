// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import AppIntents
import SwiftUI
import WidgetKit

@main
struct Widgets: WidgetBundle {
    var body: some Widget { ListWidget() }
}

struct ListWidget: Widget {
    var body: some WidgetConfiguration {
        AppIntentConfiguration(kind: "list", intent: ChooseList.self, provider: Provider()) { ListView(list: $0.list) }
            .configurationDisplayName("List")
            .description("Check off a list's items.")
            .supportedFamilies([.systemSmall, .systemMedium, .systemLarge, .systemExtraLarge, .accessoryRectangular])
    }
}

struct ChooseList: WidgetConfigurationIntent {
    static let title: LocalizedStringResource = "List"
    @Parameter(title: "List") var list: ListChoice?
}

struct ListChoice: AppEntity {
    static let typeDisplayRepresentation: TypeDisplayRepresentation = "List"
    static let defaultQuery = Choices()
    let id: String
    let title: String
    var displayRepresentation: DisplayRepresentation { DisplayRepresentation(title: "\(title)") }

    struct Choices: EntityQuery {
        func entities(for ids: [String]) async throws -> [ListChoice] { try await suggestedEntities().filter { ids.contains($0.id) } }
        func suggestedEntities() async throws -> [ListChoice] {
            Handoff.lists().lists.map { ListChoice(id: $0.id, title: $0.title.isEmpty ? "Untitled" : $0.title) }
        }
    }
}

struct Entry: TimelineEntry {
    let date: Date
    let list: Handoff.List?
}

struct Provider: AppIntentTimelineProvider {
    func placeholder(in context: Context) -> Entry { Entry(date: .now, list: Self.sample) }

    func snapshot(for choice: ChooseList, in context: Context) async -> Entry {
        let list = list(choice)
        return Entry(date: .now, list: list ?? (context.isPreview ? Self.sample : nil))
    }

    /// The app has it made anew when a list changes.
    func timeline(for choice: ChooseList, in context: Context) async -> Timeline<Entry> {
        Timeline(entries: [Entry(date: .now, list: list(choice))], policy: .never)
    }

    /// The first, a pinned one if there is any, until one is chosen.
    private func list(_ choice: ChooseList) -> Handoff.List? {
        let lists = Handoff.lists().lists
        guard let id = choice.list?.id else { return lists.first }
        return lists.first { $0.id == id }
    }

    static let sample = Handoff.List(
        id: "", title: "Groceries", color: "",
        rows: ["Milk", "Bread", "Eggs"].map { Handoff.Row(id: $0, text: $0, sub: false) }, open: 3)
}

struct ListView: View {
    let list: Handoff.List?
    @Environment(\.widgetFamily) private var family

    var body: some View {
        content
            .containerBackground(Tint.paper(list?.color ?? ""), for: .widget)
            .widgetURL(list.flatMap { URL(string: "memillo://note/\($0.id)") })
    }

    @ViewBuilder private var content: some View {
        if let list {
            // As many rows as fit with the size of text that's set.
            ViewThatFits(in: .vertical) {
                ForEach((1...count).reversed(), id: \.self) { rows(of: list, $0) }
            }
            .privacySensitive()
        } else {
            Text("Open Memillo and make a list. To choose one, touch and hold this widget.")
                .font(.caption).foregroundStyle(.secondary)
        }
    }

    private func rows(of list: Handoff.List, _ count: Int) -> some View {
        let small = family == .accessoryRectangular
        return VStack(alignment: .leading, spacing: small ? 1 : 7) {
            HStack {
                Text(list.title.isEmpty ? "Untitled" : list.title).font(.headline).lineLimit(1)
                Spacer()
                if !small { Text("\(list.open)").foregroundStyle(.secondary).font(.subheadline) }
            }
            .widgetAccentable()
            if list.open == 0 { Text("All done").foregroundStyle(.secondary).font(.subheadline) }
            ForEach(list.rows.prefix(count)) { row in
                if small {
                    Text(row.text).font(.caption).lineLimit(1)
                } else {
                    Button(intent: CheckItem(item: row.id)) {
                        HStack(spacing: 8) {
                            Image(systemName: "square").foregroundStyle(.secondary)
                            Text(row.text).lineLimit(1)
                            Spacer(minLength: 0)
                        }
                        .font(.subheadline)
                        .contentShape(.rect)
                    }
                    .buttonStyle(.plain)
                    .padding(.leading, row.sub ? 18 : 0)
                }
            }
            Spacer(minLength: 0)
        }
    }

    private var count: Int {
        switch family {
        case .accessoryRectangular: 2
        case .systemLarge, .systemExtraLarge: 11
        default: 4
        }
    }
}
