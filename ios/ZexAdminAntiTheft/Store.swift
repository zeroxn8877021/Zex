import Foundation
import Security
import CryptoKit

/// Minimal Keychain wrapper for secrets (device secret, owner-password hash).
/// Secrets never go into UserDefaults or plain files.
enum KeychainStore {
    private static let service = "com.paras.zex.admin.antitheft"

    static func set(_ value: String, for key: String) {
        let data = Data(value.utf8)
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
        ]
        SecItemDelete(query as CFDictionary)
        var add = query
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlock
        SecItemAdd(add as CFDictionary, nil)
    }

    static func get(_ key: String) -> String? {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key,
            kSecReturnData as String: true,
            kSecMatchLimit as String: kSecMatchLimitOne
        ]
        var item: CFTypeRef?
        guard SecItemCopyMatching(query as CFDictionary, &item) == errSecSuccess,
              let data = item as? Data else { return nil }
        return String(data: data, encoding: .utf8)
    }

    static func delete(_ key: String) {
        let query: [String: Any] = [
            kSecClass as String: kSecClassGenericPassword,
            kSecAttrService as String: service,
            kSecAttrAccount as String: key
        ]
        SecItemDelete(query as CFDictionary)
    }
}

enum Crypto {
    static func sha256Hex(_ text: String) -> String {
        SHA256.hash(data: Data(text.utf8)).map { String(format: "%02x", $0) }.joined()
    }

    static func randomHex(bytes: Int = 16) -> String {
        var raw = [UInt8](repeating: 0, count: bytes)
        _ = SecRandomCopyBytes(kSecRandomDefault, bytes, &raw)
        return raw.map { String(format: "%02x", $0) }.joined()
    }

    /// Exactly 4 digits, e.g. "0427" (leading zero allowed, server regex is ^\d{4}$).
    static func activationCode() -> String {
        String(format: "%04d", Int.random(in: 0...9999))
    }
}

/// Non-secret state in UserDefaults; secrets in Keychain.
struct Store {
    private let defaults = UserDefaults.standard

    var deviceId: String {
        if let existing = defaults.string(forKey: "deviceId"), !existing.isEmpty { return existing }
        let id = "ios-" + UUID().uuidString.lowercased()
        defaults.set(id, forKey: "deviceId")
        return id
    }

    var deviceSecret: String {
        if let existing = KeychainStore.get("deviceSecret"), !existing.isEmpty { return existing }
        let secret = Crypto.randomHex(bytes: 24)
        KeychainStore.set(secret, forKey: "deviceSecret")
        return secret
    }

    var activationCode: String {
        if let existing = defaults.string(forKey: "activationCode"),
           existing.range(of: #"^\d{4}$"#, options: .regularExpression) != nil { return existing }
        let code = Crypto.activationCode()
        defaults.set(code, forKey: "activationCode")
        defaults.set(false, forKey: "activated")
        return code
    }

    func regenerateActivationCode() -> String {
        let code = Crypto.activationCode()
        defaults.set(code, forKey: "activationCode")
        defaults.set(false, forKey: "activated")
        return code
    }

    /// v2.2: user apni marzi ka 4-digit code set kar sakta hai (0000-9999).
    static func isValidActivationCode(_ code: String) -> Bool {
        code.range(of: #"^\d{4}$"#, options: .regularExpression) != nil
    }

    @discardableResult
    func setCustomActivationCode(_ code: String) -> Bool {
        guard Self.isValidActivationCode(code) else { return false }
        defaults.set(code, forKey: "activationCode")
        defaults.set(false, forKey: "activated")
        return true
    }

    /// Only last 4 digits kept on phone for masked display; full number never stored.
    var mobileLast4: String {
        get { defaults.string(forKey: "mobileLast4") ?? "" }
        nonmutating set { defaults.set(newValue, forKey: "mobileLast4") }
    }

    /// Normalize: strip spaces/-/( ), 00->+, bare 10-digit -> +91. nil if invalid.
    static func normalizeMobile(_ raw: String) -> String? {
        var v = raw.replacingOccurrences(of: #"[\s\-()]"#, with: "", options: .regularExpression)
        if v.hasPrefix("00") { v = "+" + String(v.dropFirst(2)) }
        if v.range(of: #"^\d{10}$"#, options: .regularExpression) != nil { v = "+91" + v }
        if v.range(of: #"^91\d{10}$"#, options: .regularExpression) != nil { v = "+" + v }
        return v.range(of: #"^\+\d{7,15}$"#, options: .regularExpression) != nil ? v : nil
    }

    var deviceName: String {
        get { defaults.string(forKey: "deviceName") ?? "" }
        nonmutating set { defaults.set(newValue, forKey: "deviceName") }
    }

    var activated: Bool {
        get { defaults.bool(forKey: "activated") }
        nonmutating set { defaults.set(newValue, forKey: "activated") }
    }

    var registered: Bool {
        get { defaults.bool(forKey: "registered") }
        nonmutating set { defaults.set(newValue, forKey: "registered") }
    }

    var isSetup: Bool { KeychainStore.get("ownerPasswordHash") != nil }

    /// Store only a salted SHA-256 hash of the owner password, never the password.
    func setOwnerPassword(_ password: String) {
        let salt = Crypto.randomHex(bytes: 8)
        KeychainStore.set(salt, forKey: "ownerPasswordSalt")
        KeychainStore.set(Crypto.sha256Hex(salt + ":" + password), forKey: "ownerPasswordHash")
    }

    func verifyOwnerPassword(_ password: String) -> Bool {
        guard let salt = KeychainStore.get("ownerPasswordSalt"),
              let hash = KeychainStore.get("ownerPasswordHash") else { return false }
        return Crypto.sha256Hex(salt + ":" + password) == hash
    }
}
