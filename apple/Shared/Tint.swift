// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import SwiftUI

/// The notes' colors, as on the web page.
enum Tint {
    private static let colors: [String: (paper: (UInt32, UInt32), edge: (UInt32, UInt32))] = [
        "": ((0xFFFFFF, 0x1B2526), (0xD5DDDD, 0x334142)),
        "red": ((0xFBE3DF, 0x45272A), (0xEEC4BD, 0x64393C)),
        "orange": ((0xFCE8D5, 0x46301F), (0xEECDAC, 0x664730)),
        "yellow": ((0xFBF3CB, 0x403A1D), (0xE6DA99, 0x5E562D)),
        "green": ((0xE0F1DA, 0x263A27), (0xBCDAB2, 0x3A5639)),
        "teal": ((0xD5EFEB, 0x1A3C3A), (0xA9D6CF, 0x2A5854)),
        "blue": ((0xDCEBFA, 0x213549), (0xB4CFEA, 0x345069)),
        "purple": ((0xEBE3F8, 0x362D4B), (0xD0C0EA, 0x50436D)),
        "pink": ((0xFAE1EC, 0x452939), (0xECBFD3, 0x653D54)),
        "brown": ((0xEFE6DC, 0x3A3027), (0xD8C7B5, 0x56483B)),
        "gray": ((0xE6E9EA, 0x30383A), (0xCBD1D3, 0x485355)),
    ]

    static let ground = dynamic(0xF1F4F4, 0x12191A)
    static func paper(_ name: String) -> Color { let c = (colors[name] ?? colors[""]!).paper; return dynamic(c.0, c.1) }
    static func edge(_ name: String) -> Color { let c = (colors[name] ?? colors[""]!).edge; return dynamic(c.0, c.1) }

    private static func dynamic(_ light: UInt32, _ dark: UInt32) -> Color {
        #if os(iOS)
        Color(UIColor { UIColor(rgb: $0.userInterfaceStyle == .dark ? dark : light) })
        #else
        Color(NSColor(name: nil) { NSColor(rgb: $0.bestMatch(from: [.aqua, .darkAqua]) == .darkAqua ? dark : light) })
        #endif
    }
}

#if os(iOS)
private typealias Native = UIColor
#else
private typealias Native = NSColor
#endif

private extension Native {
    convenience init(rgb: UInt32) {
        self.init(red: CGFloat(rgb >> 16 & 255) / 255, green: CGFloat(rgb >> 8 & 255) / 255, blue: CGFloat(rgb & 255) / 255, alpha: 1)
    }
}
