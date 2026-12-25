import SwiftUI
import UIKit

struct ContentView: View {
    @EnvironmentObject var state: AppState

    var body: some View {
        ZStack {
            Theme.bg.ignoresSafeArea()
            if !state.isSetup {
                SetupView()
            } else if state.showLockScreen {
                LockScreenView()
            } else if !state.isUnlocked {
                UnlockView()
            } else {
                TabView {
                    HomeView()
                        .tabItem { Label("Home", systemImage: "shield.fill") }
                    ProtectionView()
                        .tabItem { Label("Protection", systemImage: "lock.shield.fill") }
                    SettingsView()
                        .tabItem { Label("Settings", systemImage: "gearshape.fill") }
                }
                .tint(Theme.blue)
            }
        }
        .foregroundColor(Theme.ink)
        .alert("Message from owner", isPresented: Binding(
            get: { state.incomingMessage != nil },
            set: { if !$0 { state.incomingMessage = nil } })) {
            Button("OK", role: .cancel) { state.incomingMessage = nil }
        } message: {
            Text(state.incomingMessage ?? "")
        }
    }
}

// MARK: - Shared bits

struct HeaderView: View {
    let subtitle: String
    var body: some View {
        HStack(spacing: 14) {
            ZStack {
                RoundedRectangle(cornerRadius: 16, style: .continuous)
                    .fill(Theme.blue).frame(width: 56, height: 56)
                Image(systemName: "shield.fill")
                    .font(.title2).foregroundColor(.white)
            }
            VStack(alignment: .leading, spacing: 2) {
                Text("Zex Admin").font(.title2.weight(.bold)).foregroundColor(Theme.dark)
                Text(subtitle).font(.subheadline).foregroundColor(Theme.muted)
            }
            Spacer()
        }
    }
}

func copyToPasteboard(_ text: String) {
    UIPasteboard.general.string = text
}

// MARK: - Setup

struct SetupView: View {
    @EnvironmentObject var state: AppState
    @State private var deviceName = UIDevice.current.name
    @State private var password = ""
    @State private var confirm = ""
    @State private var error = ""

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                HeaderView(subtitle: "Anti-theft setup (iOS)")
                Card {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Owner setup").font(.headline).foregroundColor(Theme.dark)
                        Text("Owner password set karo. Phir app ek 4-digit activation code degi — woh code admin panel mein dalne ke baad hi device activate hoga.")
                            .font(.subheadline).foregroundColor(Theme.muted)
                        TextField("Device name", text: $deviceName)
                            .textFieldStyle(.roundedBorder)
                        SecureField("Owner password (min 4 characters)", text: $password)
                            .textFieldStyle(.roundedBorder)
                        SecureField("Confirm password", text: $confirm)
                            .textFieldStyle(.roundedBorder)
                        if !error.isEmpty {
                            Text(error).font(.footnote).foregroundColor(Theme.red)
                        }
                        PrimaryButton(title: state.isBusy ? "Registering…" : "Set up & register",
                                      systemImage: "checkmark.shield.fill",
                                      enabled: !state.isBusy) {
                            guard password.count >= 4 else { error = "Password kam se kam 4 characters ka rakho."; return }
                            guard password == confirm else { error = "Dono password match nahi kar rahe."; return }
                            error = ""
                            Task { await state.setup(ownerPassword: password, name: deviceName) }
                        }
                        Text(state.status).font(.footnote).foregroundColor(Theme.muted)
                    }
                }
                IOSLimitsCard()
            }
            .padding(16)
        }
    }
}

// MARK: - Unlock / lock screen

struct UnlockView: View {
    @EnvironmentObject var state: AppState
    @State private var password = ""
    @State private var error = ""

    var body: some View {
        VStack(spacing: 16) {
            HeaderView(subtitle: "Owner password dalo")
            Card {
                VStack(alignment: .leading, spacing: 12) {
                    Text("App locked").font(.headline).foregroundColor(Theme.dark)
                    Text("Yeh sirf is app ka lock hai — iPhone ka passcode alag hai, normal app use dekh ya badal nahi sakta.")
                        .font(.subheadline).foregroundColor(Theme.muted)
                    SecureField("Owner password", text: $password)
                        .textFieldStyle(.roundedBorder)
                    if !error.isEmpty { Text(error).font(.footnote).foregroundColor(Theme.red) }
                    PrimaryButton(title: "Unlock", systemImage: "lock.open.fill") {
                        if !state.unlock(ownerPassword: password) {
                            error = "Wrong password. 3 galat try par owner ko report jayegi."
                        }
                        password = ""
                    }
                }
            }
            Spacer()
        }
        .padding(16)
    }
}

struct LockScreenView: View {
    @EnvironmentObject var state: AppState
    @State private var password = ""
    @State private var error = ""

    var body: some View {
        VStack(spacing: 16) {
            Spacer()
            Image(systemName: "lock.fill").font(.system(size: 54)).foregroundColor(Theme.blue)
            Text("Locked by owner").font(.title.weight(.bold)).foregroundColor(Theme.dark)
            Text(state.lockMessage)
                .multilineTextAlignment(.center).foregroundColor(Theme.muted)
            Text("Note: iOS par normal app poora phone lock nahi kar sakta — yeh screen sirf app ke andar hai. Asli lock ke liye Find My > Lost Mode use karo.")
                .font(.footnote).multilineTextAlignment(.center).foregroundColor(Theme.amber)
            SecureField("Owner password", text: $password)
                .textFieldStyle(.roundedBorder)
            if !error.isEmpty { Text(error).font(.footnote).foregroundColor(Theme.red) }
            PrimaryButton(title: "Unlock with owner password", systemImage: "lock.open.fill") {
                if !state.dismissLockScreen(ownerPassword: password) { error = "Wrong password." }
                password = ""
            }
            Spacer()
        }
        .padding(20)
    }
}

// MARK: - Home

struct HomeView: View {
    @EnvironmentObject var state: AppState
    @EnvironmentObject var location: LocationManager
    @State private var copied = ""

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                HeaderView(subtitle: state.deviceName)
                Card {
                    VStack(alignment: .leading, spacing: 10) {
                        HStack {
                            Text("Protection status").font(.headline).foregroundColor(Theme.dark)
                            Spacer()
                            StatusPill(text: state.activated ? "ACTIVE" : "WAITING",
                                       ok: state.activated)
                        }
                        Text(state.status).font(.subheadline).foregroundColor(Theme.muted)
                        Text("Last sync: \(state.lastSyncText)")
                            .font(.footnote).foregroundColor(Theme.muted)
                        Text("Location permission: \(location.statusText)")
                            .font(.footnote).foregroundColor(Theme.muted)
                    }
                }

                if !state.activated {
                    Card {
                        VStack(spacing: 10) {
                            Text("Waiting for activation").font(.headline).foregroundColor(Theme.dark)
                            Text("Admin panel mein yeh 4-digit code dalo:")
                                .font(.subheadline).foregroundColor(Theme.muted)
                            Text(state.activationCode)
                                .font(.system(size: 52, weight: .bold, design: .rounded))
                                .foregroundColor(Theme.dark)
                                .tracking(8)
                            SecondaryButton(title: copied == "code" ? "Copied" : "Copy code",
                                            systemImage: "doc.on.doc.fill") {
                                copyToPasteboard(state.activationCode); copied = "code"
                            }
                        }
                        .frame(maxWidth: .infinity)
                    }
                }

                Card {
                    VStack(alignment: .leading, spacing: 10) {
                        Text("Device ID").font(.headline).foregroundColor(Theme.dark)
                        Text(state.deviceId).font(.footnote.monospaced()).foregroundColor(Theme.muted)
                        SecondaryButton(title: copied == "id" ? "Copied" : "Copy device ID",
                                        systemImage: "doc.on.doc.fill") {
                            copyToPasteboard(state.deviceId); copied = "id"
                        }
                    }
                }

                VStack(spacing: 10) {
                    PrimaryButton(title: "Check for commands now", systemImage: "arrow.triangle.2.circlepath") {
                        Task { await state.pollOnce() }
                    }
                    SecondaryButton(title: "Send location now", systemImage: "location.fill") {
                        Task { await state.sendLocation() }
                    }
                    SecondaryButton(title: state.isRinging ? "Stop ring" : "Test ring",
                                    systemImage: state.isRinging ? "bell.slash.fill" : "bell.fill") {
                        state.testRing()
                    }
                }
            }
            .padding(16)
        }
        .background(Theme.bg)
    }
}

// MARK: - Protection / permissions / honest limits

struct IOSLimitsCard: View {
    var body: some View {
        Card {
            VStack(alignment: .leading, spacing: 8) {
                Text("iOS limits — sach pehle").font(.headline).foregroundColor(Theme.dark)
                ForEach([
                    "Normal App Store app device-admin lock, wipe, uninstall-block ya power-off block NAHI kar sakta.",
                    "Wrong iPhone passcode attempts app ko dikhai nahi dete; sirf is app ke andar ke galat password report hote hain.",
                    "Background location restricted hai: Always permission + system ki marzi; chhupa hua hamesha-on tracking normal app ko nahi milta.",
                    "Ring silent/Focus ko bypass nahi kar sakta (critical alert ke liye Apple ki special entitlement chahiye).",
                    "Asli lost-device route Apple ka Find My hai: Lost Mode, location, erase — wahi ON rakho."
                ], id: \.self) { line in
                    HStack(alignment: .top, spacing: 8) {
                        Image(systemName: "info.circle.fill").foregroundColor(Theme.amber)
                        Text(line).font(.footnote).foregroundColor(Theme.muted)
                    }
                }
            }
        }
    }
}

struct ProtectionView: View {
    @EnvironmentObject var state: AppState
    @EnvironmentObject var location: LocationManager

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                HeaderView(subtitle: "Permissions & protection")
                Card {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Permissions").font(.headline).foregroundColor(Theme.dark)
                        Text("Location: \(location.statusText)")
                            .font(.subheadline).foregroundColor(Theme.muted)
                        PrimaryButton(title: "Allow location (while using app)",
                                      systemImage: "location.fill") {
                            location.requestWhenInUse()
                        }
                        SecondaryButton(title: "Upgrade to Always location",
                                        systemImage: "location.circle.fill") {
                            location.requestAlways()
                        }
                        SecondaryButton(title: "Allow notifications (ring / message)",
                                        systemImage: "bell.fill") {
                            RingPlayer.requestNotificationPermission()
                        }
                        Text("Always location tabhi maango jab zaroorat ho — App Store review is par sawaal poochta hai, aur iOS beech-beech mein user ko yaad bhi dilata hai.")
                            .font(.footnote).foregroundColor(Theme.muted)
                    }
                }
                Card {
                    VStack(alignment: .leading, spacing: 8) {
                        Text("Commands jo iOS par kaam karte hain").font(.headline).foregroundColor(Theme.dark)
                        ForEach([
                            "ring / stop_ring — app foreground mein sound+vibration, background mein notification",
                            "message — screen par + notification mein dikhega",
                            "locate — location permission ho to server ko report",
                            "lock — sirf app ke andar ki lock screen (phone lock nahi)",
                            "wipe — support nahi; Find My se erase karo"
                        ], id: \.self) { line in
                            HStack(alignment: .top, spacing: 8) {
                                Image(systemName: "checkmark.circle.fill").foregroundColor(Theme.green)
                                Text(line).font(.footnote).foregroundColor(Theme.muted)
                            }
                        }
                    }
                }
                IOSLimitsCard()
            }
            .padding(16)
        }
        .background(Theme.bg)
    }
}

// MARK: - Settings

struct SettingsView: View {
    @EnvironmentObject var state: AppState
    @State private var password = ""
    @State private var message = ""
    @State private var customCode = ""
    @State private var mobile = ""

    var body: some View {
        ScrollView {
            VStack(spacing: 16) {
                HeaderView(subtitle: "Settings")
                Card {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Activation code").font(.headline).foregroundColor(Theme.dark)
                        Text("Current code: \(state.activationCode)  •  \(state.activated ? "Activated" : "Waiting for activation")")
                            .font(.subheadline).foregroundColor(Theme.muted)
                        SecureField("Owner password (code badalne / re-register ke liye)", text: $password)
                            .textFieldStyle(.roundedBorder)
                        PrimaryButton(title: "Re-register with server", systemImage: "arrow.up.circle.fill") {
                            guard state.store.verifyOwnerPassword(password) else {
                                message = "Wrong owner password."; return
                            }
                            message = ""
                            Task { await state.register(ownerPassword: password) }
                        }
                        SecondaryButton(title: "Generate random code", systemImage: "number.circle.fill") {
                            Task {
                                let ok = await state.regenerateCode(ownerPassword: password)
                                message = ok ? "Naya code ban gaya — admin panel mein dalo." : "Wrong owner password."
                            }
                        }
                        TextField("Your 4-digit code (0000-9999)", text: $customCode)
                            .textFieldStyle(.roundedBorder)
                            .keyboardType(.numberPad)
                        SecondaryButton(title: "Set my own code", systemImage: "key.fill") {
                            Task {
                                let ok = await state.setCustomCode(customCode.trimmingCharacters(in: .whitespaces),
                                                                   ownerPassword: password)
                                message = ok ? "Custom code set — admin panel mein wahi code dalo."
                                             : "Wrong owner password ya code 4 digit ka nahi hai."
                                if ok { customCode = "" }
                            }
                        }
                        Text("Easy code (1234 / 0000) mat rakho — choice tumhari hai, lekin guess aasan hota hai.")
                            .font(.footnote).foregroundColor(Theme.amber)
                        if !message.isEmpty {
                            Text(message).font(.footnote).foregroundColor(Theme.muted)
                        }
                    }
                }
                Card {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("Mobile number login").font(.headline).foregroundColor(Theme.dark)
                        Text(state.mobileLast4.isEmpty
                             ? "Optional: add your mobile number so you can login on the website with your number instead of the Device ID."
                             : "Website login number: ••••\(state.mobileLast4) — you can login with this number or the Device ID.")
                            .font(.subheadline).foregroundColor(Theme.muted)
                        Text("Privacy: your full number is never stored on the server. Only a secure hash and the last 4 digits are kept.")
                            .font(.footnote).foregroundColor(Theme.muted)
                        TextField("Mobile number", text: $mobile)
                            .textFieldStyle(.roundedBorder)
                            .keyboardType(.phonePad)
                        PrimaryButton(title: state.mobileLast4.isEmpty ? "Add mobile number" : "Change mobile number",
                                      systemImage: "phone.fill") {
                            Task {
                                let ok = await state.setMobileNumber(mobile, ownerPassword: password)
                                message = ok ? "Saved — website par number se login kar sakte ho."
                                             : "Failed — owner password / number check karo."
                                if ok { mobile = "" }
                            }
                        }
                        if !state.mobileLast4.isEmpty {
                            SecondaryButton(title: "Remove mobile number", systemImage: "phone.down.fill") {
                                Task {
                                    let ok = await state.removeMobileNumber(ownerPassword: password)
                                    message = ok ? "Mobile number login removed." : "Wrong owner password."
                                }
                            }
                        }
                    }
                }
                Card {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("App lock").font(.headline).foregroundColor(Theme.dark)
                        SecondaryButton(title: "Lock app now", systemImage: "lock.fill") {
                            state.lockApp()
                        }
                        Text("Server: zex-admin-antitheft.pages.dev")
                            .font(.footnote).foregroundColor(Theme.muted)
                    }
                }
                IOSLimitsCard()
            }
            .padding(16)
        }
        .background(Theme.bg)
    }
}
