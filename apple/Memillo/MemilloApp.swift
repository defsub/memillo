// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI
#if os(iOS)
import BackgroundTasks
#endif

@main
struct MemilloApp: App {
    #if os(macOS)
    @NSApplicationDelegateAdaptor private var delegate: Closing
    #endif
    @State private var model = AppModel.shared
    @Environment(\.scenePhase) private var phase

    init() { Alarms.shared.setUp() }

    var body: some Scene {
        #if os(macOS)
        // One window: what's open belongs to the app.
        Window("Memillo", id: "main") {
            RootView().environment(model).frame(minWidth: 700, minHeight: 420).task { await model.begin() }
        }
        .defaultSize(width: 1100, height: 750)
        .commands { Menus(model: model) }
        SwiftUI.Settings { SettingsView().environment(model).frame(width: 460, height: 560) }
        #else
        WindowGroup { RootView().environment(model) }
            .commands { Menus(model: model) }
            .onChange(of: phase, initial: true) { _, phase in
                if phase == .active { Task { await model.begin() } }
                if phase == .background { leave() }
            }
            .backgroundTask(.appRefresh("app.memillo.refresh")) {
                await Self.refreshLater()
                await AppModel.shared.refreshInBackground()
            }
        #endif
    }

    #if os(iOS)
    /// The system gives it some seconds to send what's unsent.
    private func leave() {
        Self.refreshLater()
        let app = UIApplication.shared
        var task = UIBackgroundTaskIdentifier.invalid
        let end = {
            app.endBackgroundTask(task)
            task = .invalid
        }
        task = app.beginBackgroundTask(expirationHandler: end)
        Task {
            await model.end()
            if task != .invalid { end() }
        }
    }

    private static func refreshLater() {
        let next = BGAppRefreshTaskRequest(identifier: "app.memillo.refresh")
        next.earliestBeginDate = .now + 30 * 60
        try? BGTaskScheduler.shared.submit(next)
    }
    #endif
}

#if os(macOS)
private final class Closing: NSObject, NSApplicationDelegate {
    func applicationShouldTerminateAfterLastWindowClosed(_ app: NSApplication) -> Bool { true }

    /// What was typed last has to be on the disk; it's sent now, or the next time.
    func applicationShouldTerminate(_ app: NSApplication) -> NSApplication.TerminateReply {
        Task {
            let work = Task { await AppModel.shared.end() }
            // Without a connection, don't hold up a shutdown.
            Task {
                try? await Task.sleep(for: .seconds(3))
                app.reply(toApplicationShouldTerminate: true)
            }
            await work.value
            app.reply(toApplicationShouldTerminate: true)
        }
        return .terminateLater
    }
}
#endif

struct RootView: View {
    @Environment(AppModel.self) private var model
    @Environment(\.undoManager) private var undoManager

    var body: some View {
        Group {
            if let broken = model.broken {
                ContentUnavailableView("The notes on this device can't be opened", systemImage: "exclamationmark.triangle", description: Text(broken))
            } else if model.core == nil {
                Color.clear
            } else if model.session == .none {
                SignInView()
            } else {
                HomeView()
            }
        }
        .overlay(alignment: .bottom) { MessageBar() }
        // The app's own accent color alone isn't used everywhere on iOS.
        .tint(Color(.accent))
        .preferredColorScheme(model.settings.theme == .light ? .light : model.settings.theme == .dark ? .dark : nil)
        .onOpenURL { model.open($0) }
        .onChange(of: undoManager, initial: true) { model.undoManager = undoManager }
    }
}

private struct MessageBar: View {
    @Environment(AppModel.self) private var model

    var body: some View {
        ZStack {
            if let message = model.message {
                HStack(spacing: 16) {
                    Text(message.text).lineLimit(2)
                    if message.action != nil { Button(message.button) { model.act(on: message) }.fontWeight(.semibold).buttonStyle(.borderless) }
                }
                .font(.callout)
                .padding(.horizontal, 18)
                .padding(.vertical, 11)
                .background(.regularMaterial, in: .capsule)
                .overlay { Capsule().strokeBorder(.quaternary) }
                .shadow(color: .black.opacity(0.15), radius: 8, y: 2)
                .padding(.horizontal)
                .padding(.bottom, 64)
                .transition(.opacity.combined(with: .move(edge: .bottom)))
                .id(message.id)
                .onAppear { AccessibilityNotification.Announcement(message.text).post() }
            }
        }
        .animation(.snappy, value: model.message?.id)
    }
}
