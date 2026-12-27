// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

// Makes the Apple apps' icon from the web page's icon.svg:
//   swift tools/apple-icon.swift
import AppKit

let root = URL(fileURLWithPath: #filePath).deletingLastPathComponent().deletingLastPathComponent()
let folder = root.appending(path: "apple/Memillo/Assets.xcassets/AppIcon.appiconset")
// Without its round corners: each platform cuts its own.
let svg = try String(contentsOf: root.appending(path: "server/internal/web/static/icon.svg"), encoding: .utf8)
    .replacingOccurrences(of: " rx=\"14\"", with: "")
let picture = NSImage(data: Data(svg.utf8))!

/// The iPhone's icon may have nothing see-through; the Mac's has its own margin, corners and shadow.
func icon(_ size: Int, mac: Bool) -> Data {
    let alpha: CGImageAlphaInfo = mac ? .premultipliedLast : .noneSkipLast
    let context = CGContext(data: nil, width: size, height: size, bitsPerComponent: 8, bytesPerRow: 0,
                            space: CGColorSpace(name: CGColorSpace.sRGB)!, bitmapInfo: alpha.rawValue)!
    let side = CGFloat(size)
    var area = CGRect(x: 0, y: 0, width: side, height: side)
    if mac {
        // Apple's template: 824 of 1024 pixels.
        area = area.insetBy(dx: side * 100 / 1024, dy: side * 100 / 1024)
        let shape = CGPath(roundedRect: area, cornerWidth: area.width * 0.225, cornerHeight: area.width * 0.225, transform: nil)
        context.setShadow(offset: CGSize(width: 0, height: -side * 10 / 1024), blur: side * 20 / 1024, color: CGColor(gray: 0, alpha: 0.3))
        context.addPath(shape)
        context.fillPath()
        context.setShadow(offset: .zero, blur: 0, color: nil)
        context.addPath(shape)
        context.clip()
    }
    NSGraphicsContext.current = NSGraphicsContext(cgContext: context, flipped: false)
    picture.draw(in: area)
    return NSBitmapImageRep(cgImage: context.makeImage()!).representation(using: .png, properties: [:])!
}

try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
try icon(1024, mac: false).write(to: folder.appending(path: "ios.png"))
var images = [["filename": "ios.png", "idiom": "universal", "platform": "ios", "size": "1024x1024"]]
for size in [16, 32, 64, 128, 256, 512, 1024] { try icon(size, mac: true).write(to: folder.appending(path: "mac-\(size).png")) }
for points in [16, 32, 128, 256, 512] {
    for scale in [1, 2] {
        images.append(["filename": "mac-\(points * scale).png", "idiom": "mac", "scale": "\(scale)x", "size": "\(points)x\(points)"])
    }
}
let contents: [String: Any] = ["images": images, "info": ["author": "xcode", "version": 1]]
try JSONSerialization.data(withJSONObject: contents, options: [.prettyPrinted, .sortedKeys]).write(to: folder.appending(path: "Contents.json"))
