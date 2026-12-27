// Copyright 2026 defsub
// SPDX-License-Identifier: AGPL-3.0-or-later

import Foundation
import MemilloCore
import Security

/// The token in the Keychain, on this device only.
final class KeychainSecret: SecretStore {
    private let item: [CFString: Any] = [
        kSecClass: kSecClassGenericPassword,
        kSecAttrService: Bundle.main.bundleIdentifier ?? "app.memillo",
        kSecAttrAccount: "token",
        kSecUseDataProtectionKeychain: true,
    ]

    func get() -> String? {
        var query = item
        query[kSecReturnData] = true
        var found: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &found) == errSecSuccess, let data = found as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    func set(value: String?) {
        SecItemDelete(item as CFDictionary)
        guard let value else { return }
        var new = item
        new[kSecValueData] = Data(value.utf8)
        // Reminders and the widget sync while the device is locked.
        new[kSecAttrAccessible] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let status = SecItemAdd(new as CFDictionary, nil)
        if status != errSecSuccess { NSLog("The sign-in wasn't saved: %d", status) }
    }
}

#if DEBUG && os(macOS)
/// For debug builds on the Mac: each is a new app to the Keychain, which then asks for a password
/// or refuses. The token is in the app's own settings, unprotected, so use one for a test server.
final class DebugSecret: SecretStore {
    func get() -> String? { UserDefaults.standard.string(forKey: "debug_token") }
    func set(value: String?) { UserDefaults.standard.set(value, forKey: "debug_token") }
}
#endif
