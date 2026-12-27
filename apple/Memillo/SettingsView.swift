// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

struct SettingsView: View {
    @Environment(AppModel.self) private var model
    @State private var devices: [Device] = []
    @State private var problem = ""
    @State private var asking = false
    @State private var ending: Device?

    var body: some View {
        let unsent = Int(model.state?.unsent ?? 0)
        Form {
            Section("Look") {
                Picker("Theme", selection: Binding { model.settings.theme } set: { theme in model.change { $0.doCopy(theme: theme, grid: $0.grid, hideChecked: $0.hideChecked) } }) {
                    Text("As the system").tag(Theme.system)
                    Text("Light").tag(Theme.light)
                    Text("Dark").tag(Theme.dark)
                }
            }
            if let account = model.core?.account, model.session != .none {
                Section("Account") {
                    LabeledContent("Signed in as", value: account.user?.name ?? "")
                    LabeledContent("Server", value: account.server)
                    LabeledContent("Unsent changes", value: "\(unsent)")
                    if model.status?.offline == true, let problem = model.status?.problem { Text(words(for: problem)).foregroundStyle(.secondary) }
                    if let url = URL(string: account.server) { Link("Import and export, on the web page", destination: url) }
                    Button("Sign out…", role: .destructive) { asking = true }
                        .confirmationDialog("Sign out?", isPresented: $asking, titleVisibility: .visible) {
                            Button(unsent == 0 ? "Sign out" : "Sign out, and lose them", role: .destructive) { Task { await model.signOut() } }
                        } message: {
                            Text(unsent == 0 ? "Your notes stay on the server, and are deleted from this device." : "\(plural(unsent, "change")) on this device haven't reached the server, and would be lost.")
                        }
                }
                Section("Devices") {
                    if !problem.isEmpty { Text(problem).foregroundStyle(.secondary) }
                    ForEach(devices, id: \.id) { device in
                        HStack {
                            VStack(alignment: .leading) {
                                Text(device.name.isEmpty ? "Unnamed" : device.name)
                                Text(device.current ? "This device" : "\(device.kind == "token" ? "API token, used" : "Used") \(Date(core: device.seen > 0 ? device.seen : device.created).words)").font(.footnote).foregroundStyle(.secondary)
                            }
                            Spacer()
                            if !device.current { Button("Sign out") { ending = device }.buttonStyle(.borderless) }
                        }
                    }
                }
            }
            Section {
                LabeledContent("Memillo", value: Bundle.main.object(forInfoDictionaryKey: "CFBundleShortVersionString") as? String ?? "")
            } footer: { Text("Free software under the GNU AGPL, version 3 or later.") }
        }
        .formStyle(.grouped)
        .task(id: model.session) { await load() }
        .confirmationDialog("Sign out “\(ending?.name ?? "")”?", isPresented: Binding { ending != nil } set: { if !$0 { ending = nil } }, titleVisibility: .visible, presenting: ending) { device in
            Button("Sign out", role: .destructive) {
                Task {
                    do { try await model.core?.account.signOut(device: device) } catch { model.say(words(for: error)) }
                    await load()
                }
            }
        } message: { _ in Text("It won't be able to use your notes anymore.") }
    }

    private func load() async {
        guard model.session == .open, let core = model.core else { return }
        do {
            devices = try await core.account.devices()
            problem = ""
        } catch {
            problem = words(for: error)
        }
    }
}
