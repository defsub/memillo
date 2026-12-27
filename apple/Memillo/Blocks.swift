// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

#if os(macOS)
private let textSize: CGFloat = 14
#else
private let textSize: CGFloat = 17
#endif

/// A note's text as it reads. `tick` is called for its check boxes, with their line.
struct BlocksView: View {
    let blocks: [any Block]
    var tick: ((BlockCheckbox) -> Void)?

    var body: some View {
        VStack(alignment: .leading, spacing: 11) {
            ForEach(blocks.indices, id: \.self) { BlockView(block: blocks[$0], tick: tick) }
        }
    }
}

private struct BlockView: View {
    let block: any Block
    let tick: ((BlockCheckbox) -> Void)?
    @ScaledMetric(relativeTo: .body) private var size = textSize

    var body: some View {
        // Kotlin's sealed types are classes here: a new kind of block has to be added by hand.
        switch block {
        case let b as BlockParagraph: Rich(text: b.text)
        case let b as BlockHeading: Rich(text: b.text, scale: [1.6, 1.35, 1.15][safe: Int(b.level) - 1] ?? 1, bold: true).accessibilityAddTraits(.isHeader)
        case let b as BlockQuote:
            AnyView(BlocksView(blocks: b.blocks, tick: tick)).foregroundStyle(.secondary).padding(.leading, 15)
                .overlay(alignment: .leading) { Rectangle().fill(.quaternary).frame(width: 3) }
        case let b as BlockCode:
            VStack(alignment: .leading, spacing: 4) {
                if !b.info.isEmpty { Text(b.info).font(.caption).foregroundStyle(.secondary) }
                Sideways { Text(b.text).font(.system(size: size * 0.88, design: .monospaced)).fixedSize() }
            }
            .padding(10)
            .frame(maxWidth: .infinity, alignment: .leading)
            .background(.fill.tertiary, in: .rect(cornerRadius: 8))
        case is BlockRule: Divider()
        case let b as BlockBullets: items(b.items) { _ in "\u{2022}" }
        case let b as BlockNumbers: items(b.items) { "\(Int(b.start) + $0)." }
        case let b as BlockTable: TableView(table: b)
        default: EmptyView()
        }
    }

    private func items(_ items: [BlockEntry], mark: @escaping (Int) -> String) -> some View {
        VStack(alignment: .leading, spacing: 5) {
            ForEach(items.indices, id: \.self) { i in
                HStack(alignment: .firstTextBaseline, spacing: 8) {
                    if let box = items[i].checkbox {
                        Button { tick?(box) } label: { Image(systemName: box.checked ? "checkmark.square.fill" : "square").font(.system(size: size)) }
                            .buttonStyle(.borderless)
                            .disabled(tick == nil)
                            .accessibilityLabel(box.checked ? "Checked" : "Not checked")
                    } else {
                        Text(mark(i)).font(.system(size: size)).monospacedDigit().frame(minWidth: 14, alignment: .trailing)
                    }
                    AnyView(BlocksView(blocks: items[i].blocks, tick: tick))
                }
            }
        }
    }
}

/// Scrolls sideways if it's too wide for the page.
private struct Sideways<Wide: View>: View {
    @ViewBuilder let wide: Wide
    var body: some View {
        ViewThatFits(in: .horizontal) {
            wide
            ScrollView(.horizontal) { wide }
        }
    }
}

private struct TableView: View {
    let table: BlockTable

    var body: some View {
        let columns = max(table.head.count, table.rows.map(\.count).max() ?? 0)
        Sideways {
            Grid(alignment: .leading, horizontalSpacing: 0, verticalSpacing: 0) {
                row(table.head, columns, bold: true)
                ForEach(table.rows.indices, id: \.self) { row(table.rows[$0], columns, bold: false) }
            }
            .overlay { Rectangle().strokeBorder(.quaternary) }
        }
    }

    private func row(_ cells: [RichText], _ columns: Int, bold: Bool) -> some View {
        GridRow {
            ForEach(0..<columns, id: \.self) { i in
                Rich(text: cells[safe: i] ?? RichText(text: "", marks: []), bold: bold)
                    .frame(maxWidth: 280)
                    .fixedSize(horizontal: true, vertical: false)
                    .padding(.horizontal, 9)
                    .padding(.vertical, 6)
                    .gridColumnAlignment(alignment(i))
                    .frame(maxHeight: .infinity)
                    .overlay(alignment: .trailing) { Rectangle().fill(.quaternary).frame(width: 1) }
                    .overlay(alignment: .bottom) { Rectangle().fill(.quaternary).frame(height: 1) }
            }
        }
    }

    private func alignment(_ i: Int) -> HorizontalAlignment {
        switch table.align[safe: i] {
        case .center?: .center
        case .end?: .trailing
        default: .leading
        }
    }
}

struct Rich: View {
    let text: RichText
    var scale: CGFloat = 1
    var bold = false
    @ScaledMetric(relativeTo: .body) private var size = textSize

    var body: some View {
        Text(words).lineSpacing(size * scale * 0.15).multilineTextAlignment(.leading).fixedSize(horizontal: false, vertical: true)
    }

    /// Marks may overlap, so the text is cut wherever one starts or ends. They count in UTF-16, as
    /// Kotlin and `NSString` do.
    private var words: AttributedString {
        let whole = text.text as NSString
        let cuts = Set([0, whole.length] + text.marks.flatMap { [Int($0.start), Int($0.end)] }).sorted()
        var out = AttributedString()
        for (start, end) in zip(cuts, cuts.dropFirst()) {
            var run = AttributedString(whole.substring(with: NSRange(location: start, length: end - start)))
            var (bold, italic, code) = (bold, false, false)
            for mark in text.marks where Int(mark.start) <= start && Int(mark.end) >= end {
                switch mark.style {
                case .strong: bold = true
                case .emphasis: italic = true
                case .strikethrough: run.strikethroughStyle = .single
                case .code:
                    code = true
                    run.backgroundColor = .gray.opacity(0.18)
                case .link:
                    run.link = URL(string: mark.link)
                    run.underlineStyle = .single
                default: run.foregroundColor = .secondary // a picture that isn't here
                }
            }
            let font = Font.system(size: size * scale, weight: bold ? .bold : .regular, design: code ? .monospaced : .default)
            run.font = italic ? font.italic() : font
            out += run
        }
        return out
    }
}

extension Array {
    subscript(safe i: Int) -> Element? { indices.contains(i) ? self[i] : nil }
}
