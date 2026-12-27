// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import MemilloCore
import SwiftUI

struct SignInView: View {
    /// When it's a sheet, for signing in again.
    var done: () -> Void = {}
    @Environment(AppModel.self) private var model
    @Environment(\.openURL) private var openURL
    @State private var server = ""
    @State private var user = ""
    @State private var password = ""
    @State private var passcode = ""
    @State private var needsPasscode = false
    @State private var code: LinkCode?
    @State private var busy = false
    @State private var error = ""
    @State private var lose: SignedInWouldLose?
    @FocusState private var focus: Field?
    private enum Field { case server, user, password, passcode }

    var body: some View {
        Form {
            Section {
                TextField("Server", text: $server, prompt: Text("notes.example.org"))
                    .focused($focus, equals: .server)
                    .submitLabel(.next)
                    .onSubmit { focus = .user }
                    #if os(iOS)
                    .keyboardType(.URL)
                    #endif
            } header: {
                VStack(spacing: 6) {
                    Text("Memillo").font(.largeTitle.bold()).foregroundStyle(Color.primary)
                    Text("Your notes and lists, on your own server").font(.callout).foregroundStyle(Color.secondary)
                }
                .textCase(nil)
                .frame(maxWidth: .infinity)
                .padding(.vertical, 24)
            }
            .plainText()
            if let code { linking(code) } else { typing }
            if !error.isEmpty { Text(error).foregroundStyle(.red) }
        }
        .formStyle(.grouped)
        .scrollContentBackground(.hidden)
        .frame(maxWidth: 480)
        .frame(maxWidth: .infinity)
        .background(Tint.ground)
        .onAppear {
            server = model.core?.account.server ?? ""
            user = model.core?.account.user?.name ?? ""
            focus = server.isEmpty ? .server : .password
        }
        .onDisappear { code?.cancel() }
        .confirmationDialog("Lose unsent changes?", isPresented: Binding { lose != nil } set: { if !$0 { lose = nil } }, titleVisibility: .visible, presenting: lose) { _ in
            Button("Sign in, and lose them", role: .destructive) { run { try await $0.account.replace(); finished() } }
            Button("Cancel", role: .cancel) { model.core?.account.keep() }
        } message: {
            Text("This device has \(plural(Int($0.unsent), "change")) by \($0.user) that the server doesn't have yet.")
        }
    }

    @ViewBuilder private var typing: some View {
        Section {
            TextField("User name", text: $user)
                .focused($focus, equals: .user)
                .textContentType(.username)
                .submitLabel(.next)
                .onSubmit { focus = .password }
            SecureField("Password", text: $password)
                .focused($focus, equals: .password)
                .textContentType(.password)
                .onSubmit(signIn)
            if needsPasscode {
                TextField("Two-factor code", text: $passcode)
                    .focused($focus, equals: .passcode)
                    .textContentType(.oneTimeCode)
                    .onSubmit(signIn)
                    #if os(iOS)
                    .keyboardType(.numberPad)
                    #endif
            }
            Button(action: signIn) {
                HStack {
                    Text("Sign in").fontWeight(.semibold)
                    if busy { ProgressView().controlSize(.small) }
                }
                .frame(maxWidth: .infinity)
            }
            .disabled(busy || server.isEmpty || user.isEmpty || password.isEmpty)
        }
        .plainText()
        Section {
            Button("Sign in with another device or the browser") {
                run { code = try await $0.account.doNewCode(server: server, device: deviceName); wait() }
            }
            .disabled(busy || server.isEmpty)
        }
    }

    private func linking(_ code: LinkCode) -> some View {
        Section {
            Text(code.code).font(.system(.largeTitle, design: .monospaced).bold()).textSelection(.enabled).frame(maxWidth: .infinity).padding(.vertical, 8)
            if let url = URL(string: code.url) { Button("Open the page here") { openURL(url) } }
            Button("Use a password instead", role: .cancel) {
                code.cancel()
                self.code = nil
            }
        } footer: {
            Text("Where you're already signed in, open \(code.server)/link and enter this code.")
        }
    }

    private func signIn() {
        if busy || password.isEmpty { return }
        run {
            took(try await $0.account.signIn(server: server, user: user, password: password, passcode: passcode, device: deviceName))
        }
    }

    private func wait() {
        guard let core = model.core, let waiting = code else { return }
        Task {
            do {
                let result = try await core.account.signIn(code: waiting)
                if code === waiting { code = nil }
                took(result)
            } catch {
                if code !== waiting { return }
                code = nil
                self.error = error.core is MemilloException.Refused ? "The code is too old. Get a new one." : words(for: error)
            }
        }
    }

    private func took(_ result: SignedIn) {
        switch result {
        case is SignedInNeedsPasscode:
            needsPasscode = true
            focus = .passcode
        case let result as SignedInWouldLose: lose = result
        default: finished()
        }
    }

    private func finished() {
        password = ""
        Task { await model.begin() }
        done()
    }

    private func run(_ work: @escaping (Core) async throws -> Void) {
        guard let core = model.core else { return }
        busy = true
        error = ""
        Task {
            do {
                try await work(core)
            } catch {
                self.error = error.core is MemilloException.NotAllowed ? "The user name, password or code is wrong." : words(for: error)
            }
            busy = false
        }
    }

    private var deviceName: String {
        #if os(iOS)
        UIDevice.current.model
        #else
        Host.current().localizedName ?? "Mac"
        #endif
    }
}

extension View {
    /// For names and addresses: nothing is corrected.
    func plainText() -> some View {
        autocorrectionDisabled()
            #if os(iOS)
            .textInputAutocapitalization(.never)
            #endif
    }
}
