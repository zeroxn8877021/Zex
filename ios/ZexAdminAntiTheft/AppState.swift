import Foundation
import UIKit
import CoreLocation

@MainActor
final class AppState: ObservableObject {
    let store = Store()
    private let api = APIClient()
    let location = LocationManager()
    private let ring = RingPlayer()
    private var pollTask: Task<Void, Never>?

    @Published var isSetup: Bool
    @Published var isUnlocked = false
    @Published var activated: Bool
    @Published var registered: Bool
    @Published var activationCode: String
    @Published var deviceName: String
    @Published var status = "Not synced yet"
    @Published var lastSyncText = "—"
    @Published var isBusy = false
    @Published var isRinging = false
    @Published var incomingMessage: String?
    @Published var showLockScreen = false
    @Published var lockMessage = "This device is locked by its owner."
    @Published var wrongAttempts = 0
    @Published var mobileLast4: String

    var deviceId: String { store.deviceId }

    init() {
        isSetup = store.isSetup
        activated = store.activated
        registered = store.registered
        activationCode = store.activationCode
        deviceName = store.deviceName.isEmpty ? UIDevice.current.name : store.deviceName
        mobileLast4 = store.mobileLast4
    }

    private func markSync(_ text: String) {
        status = text
        let formatter = DateFormatter()
        formatter.timeStyle = .medium
        lastSyncText = formatter.string(from: Date())
    }

    private var batteryPercent: Int {
        let level = UIDevice.current.batteryLevel
        return level < 0 ? -1 : Int(level * 100)
    }

    // MARK: - Setup / register / activation

    /// First-time setup: owner password (hash only on device), deviceId +
    /// deviceSecret generated, 4-digit activation code generated, then
    /// registered to the server. Protection stays "waiting for activation"
    /// until the admin panel accepts that code and poll returns activated=true.
    func setup(ownerPassword: String, name: String) async {
        isBusy = true; defer { isBusy = false }
        store.setOwnerPassword(ownerPassword)
        deviceName = name.isEmpty ? UIDevice.current.name : name
        store.deviceName = deviceName
        isSetup = true
        isUnlocked = true
        await register(ownerPassword: ownerPassword)
        requestPermissions()
    }

    func register(ownerPassword: String) async {
        isBusy = true; defer { isBusy = false }
        do {
            var response: APIClient.BasicResponse
            do {
                response = try await api.register(
                    deviceId: store.deviceId,
                    deviceName: deviceName,
                    ownerPassword: ownerPassword,
                    deviceSecret: store.deviceSecret,
                    activationCode: activationCode)
            } catch let APIClient.APIError.http(code, _) where code == 409 {
                // Already registered (v2.2, Android parity): sync custom
                // activation code / name via authenticated update-device.
                response = try await api.updateDevice(
                    deviceId: store.deviceId, deviceSecret: store.deviceSecret,
                    ownerPassword: ownerPassword,
                    activationCode: activationCode, deviceName: deviceName)
            }
            if let last4 = response.mobileLast4 {
                mobileLast4 = last4
                store.mobileLast4 = last4
            }
            if let activated = response.activated {
                self.activated = activated
                store.activated = activated
            }
            registered = response.ok == true
            store.registered = registered
            markSync(activated ? "Registered and activated"
                                : "Registered — admin panel mein code \(activationCode) dalo")
            // v2.2 last collectible data: connect/register hote hi fresh
            // location + battery report, taaki website panel par lastData
            // turant dikhe (SIM iOS par available nahi, field khaali jati hai).
            if registered {
                await report(type: "location", message: "Connected — last data (iOS)", withLocation: true)
            }
        } catch {
            markSync("Register failed: \(error.localizedDescription)")
        }
    }

    /// Owner-password gated: new random 4-digit code, back to waiting, re-register.
    func regenerateCode(ownerPassword: String) async -> Bool {
        guard store.verifyOwnerPassword(ownerPassword) else {
            markSync("Wrong owner password")
            return false
        }
        activationCode = store.regenerateActivationCode()
        activated = false
        await register(ownerPassword: ownerPassword)
        return true
    }

    /// v2.2 owner-password gated: apni marzi ka 4-digit code (0000-9999).
    /// Code badalte hi device waiting-for-activation ho jata hai; wahi code
    /// admin panel mein dalna hoga.
    func setCustomCode(_ code: String, ownerPassword: String) async -> Bool {
        guard store.verifyOwnerPassword(ownerPassword) else {
            markSync("Wrong owner password")
            return false
        }
        guard store.setCustomActivationCode(code) else {
            markSync("Code must be exactly 4 digits")
            return false
        }
        activationCode = code
        activated = false
        await register(ownerPassword: ownerPassword)
        return true
    }

    /// v2.2 mobile-number website login (Device ID ki jagah number).
    /// Privacy: full number phone par store nahi hota; server par sirf
    /// HMAC hash + last 4 digits rehte hain.
    func setMobileNumber(_ raw: String, ownerPassword: String) async -> Bool {
        guard store.verifyOwnerPassword(ownerPassword) else {
            markSync("Wrong owner password"); return false
        }
        guard let normalized = Store.normalizeMobile(raw) else {
            markSync("Enter a valid mobile number"); return false
        }
        isBusy = true; defer { isBusy = false }
        await register(ownerPassword: ownerPassword)  // device server par ho pehle
        do {
            let r = try await api.updateDevice(
                deviceId: store.deviceId, deviceSecret: store.deviceSecret,
                ownerPassword: ownerPassword, mobileNumber: normalized)
            if let last4 = r.mobileLast4 { mobileLast4 = last4; store.mobileLast4 = last4 }
            markSync(r.ok == true ? "Saved — website par number se login kar sakte ho"
                                  : "Mobile save failed")
            return r.ok == true
        } catch {
            markSync("Mobile save failed: \(error.localizedDescription)")
            return false
        }
    }

    func removeMobileNumber(ownerPassword: String) async -> Bool {
        guard store.verifyOwnerPassword(ownerPassword) else {
            markSync("Wrong owner password"); return false
        }
        isBusy = true; defer { isBusy = false }
        do {
            let r = try await api.removeMobile(
                deviceId: store.deviceId, deviceSecret: store.deviceSecret,
                ownerPassword: ownerPassword)
            if r.ok == true { mobileLast4 = ""; store.mobileLast4 = "" }
            markSync(r.ok == true ? "Mobile number login removed" : "Remove failed")
            return r.ok == true
        } catch {
            markSync("Remove failed: \(error.localizedDescription)")
            return false
        }
    }

    // MARK: - In-app lock (NOT the iPhone passcode)

    /// iOS normal apps cannot see wrong iPhone-passcode attempts, lock the
    /// phone, block power-off, block uninstall, or wipe the device. This
    /// gate only protects this app's own screens; 3 wrong tries are reported
    /// to the server as type "wrong_pin" (in-app attempts only).
    func unlock(ownerPassword: String) -> Bool {
        if store.verifyOwnerPassword(ownerPassword) {
            isUnlocked = true
            wrongAttempts = 0
            return true
        }
        wrongAttempts += 1
        if wrongAttempts >= 3, registered {
            Task { await report(type: "wrong_pin",
                                message: "3 wrong owner-password attempts inside Zex Admin (iOS app)") }
            wrongAttempts = 0
        }
        return false
    }

    func lockApp() { isUnlocked = false }

    func dismissLockScreen(ownerPassword: String) -> Bool {
        guard store.verifyOwnerPassword(ownerPassword) else { return false }
        showLockScreen = false
        return true
    }

    // MARK: - Permissions / report / poll

    func requestPermissions() {
        RingPlayer.requestNotificationPermission()
        location.requestWhenInUse()
    }

    func report(type: String, message: String, withLocation: Bool = false) async {
        guard registered else { markSync("Pehle register karo"); return }
        var lat: Double?, lng: Double?, accuracy: Double?
        if withLocation {
            let fix = await withCheckedContinuation { continuation in
                location.requestOneShot { continuation.resume(returning: $0) }
            }
            lat = fix?.coordinate.latitude
            lng = fix?.coordinate.longitude
            accuracy = fix?.horizontalAccuracy
        } else if let last = location.lastLocation {
            lat = last.coordinate.latitude
            lng = last.coordinate.longitude
            accuracy = last.horizontalAccuracy
        }
        do {
            let response = try await api.report(
                deviceId: store.deviceId, deviceSecret: store.deviceSecret,
                type: type, message: message, lat: lat, lng: lng,
                accuracy: accuracy, battery: batteryPercent)
            if let activated = response.activated {
                self.activated = activated
                store.activated = activated
            }
            markSync(response.ok == true ? "Report sent (\(type))" : "Report failed (\(type))")
        } catch {
            markSync("Report failed (\(type)): \(error.localizedDescription)")
        }
    }

    func sendLocation() async { await report(type: "location", message: "Location from iOS app", withLocation: true) }

    /// Foreground polling every 15s. iOS suspends a normal app in the
    /// background, so commands are picked up when the app is opened / active
    /// (or during brief background-location wakes). Real instant background
    /// delivery needs APNs push — see README.
    func startPolling() {
        guard pollTask == nil else { return }
        pollTask = Task { [weak self] in
            while !Task.isCancelled {
                await self?.pollOnce()
                try? await Task.sleep(nanoseconds: 15_000_000_000)
            }
        }
    }

    func pollOnce() async {
        guard registered else { return }
        do {
            let response = try await api.poll(deviceId: store.deviceId, deviceSecret: store.deviceSecret)
            if let activated = response.activated {
                self.activated = activated
                store.activated = activated
            }
            guard response.ok == true else {
                markSync("Poll failed: \(response.error ?? "unknown")")
                return
            }
            markSync(activated ? "Connected — checked for commands"
                                : "Waiting for activation — code \(activationCode)")
            for command in response.commands ?? [] {
                await handle(command)
            }
        } catch {
            markSync("Poll failed: \(error.localizedDescription)")
        }
    }

    private func handle(_ command: APIClient.CommandDTO) async {
        var ackStatus = "done"
        switch command.type {
        case "ring":
            ring.start()
            isRinging = true
        case "stop_ring":
            ring.stop()
            isRinging = false
        case "message":
            incomingMessage = command.message ?? ""
            ring.postNotification(title: "Zex Admin message", body: command.message ?? "")
        case "locate":
            await report(type: "location", message: "Locate command (iOS)", withLocation: true)
        case "lock":
            // Honest iOS limit: only an in-app lock screen, NOT a device lock.
            lockMessage = command.message ?? "This device is locked by its owner. (In-app screen only — iOS normal app phone lock nahi kar sakta.)"
            showLockScreen = true
            ackStatus = "in_app_lock_screen_only_ios"
        case "wipe":
            // Honest iOS limit: a normal app cannot wipe the iPhone.
            // Apple route: Find My > Erase iPhone, ya MDM (supervised device).
            ackStatus = "unsupported_ios_cannot_wipe"
            await report(type: "event", message: "Wipe command received — iOS normal app cannot wipe. Use Find My erase.")
        default:
            ackStatus = "unknown_command"
        }
        await api.ack(deviceId: store.deviceId, deviceSecret: store.deviceSecret,
                      commandId: command.id, status: ackStatus)
    }

    func testRing() {
        if isRinging { ring.stop(); isRinging = false }
        else { ring.start(); isRinging = true }
    }

    func stopRing() {
        ring.stop()
        isRinging = false
    }
}
