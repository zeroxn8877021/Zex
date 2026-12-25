import SwiftUI

/// Material-3-style light-blue palette, matched to the Android Zex Admin app
/// (BLUE #1E6FEB, DARK #0B2A5B, BG #EAF3FF, INK #12233F, MUTED #5A6E8C).
enum Theme {
    static let blue = Color(red: Double(0x1E) / 255.0, green: Double(0x6F) / 255.0, blue: Double(0xEB) / 255.0)
    static let dark = Color(red: Double(0x0B) / 255.0, green: Double(0x2A) / 255.0, blue: Double(0x5B) / 255.0)
    static let ink = Color(red: Double(0x12) / 255.0, green: Double(0x23) / 255.0, blue: Double(0x3F) / 255.0)
    static let muted = Color(red: Double(0x5A) / 255.0, green: Double(0x6E) / 255.0, blue: Double(0x8C) / 255.0)
    static let bg = Color(red: Double(0xEA) / 255.0, green: Double(0xF3) / 255.0, blue: Double(0xFF) / 255.0)
    static let chip = Color(red: Double(0xDC) / 255.0, green: Double(0xEB) / 255.0, blue: Double(0xFF) / 255.0)
    static let green = Color(red: Double(0x17) / 255.0, green: Double(0x8A) / 255.0, blue: Double(0x4C) / 255.0)
    static let red = Color(red: Double(0xD6) / 255.0, green: Double(0x45) / 255.0, blue: Double(0x45) / 255.0)
    static let amber = Color(red: Double(0xB9) / 255.0, green: Double(0x7A) / 255.0, blue: Double(0x0B) / 255.0)
}

struct Card<Content: View>: View {
    @ViewBuilder var content: Content
    var body: some View {
        content
            .frame(maxWidth: .infinity, alignment: .leading)
            .padding(16)
            .background(Color.white)
            .clipShape(RoundedRectangle(cornerRadius: 20, style: .continuous))
            .shadow(color: Theme.dark.opacity(0.06), radius: 8, y: 2)
    }
}

struct PrimaryButton: View {
    let title: String
    var systemImage: String? = nil
    var enabled: Bool = true
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let systemImage { Image(systemName: systemImage) }
                Text(title).fontWeight(.semibold)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 13)
            .background(enabled ? Theme.blue : Theme.muted.opacity(0.5))
            .foregroundColor(.white)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
        .disabled(!enabled)
    }
}

struct SecondaryButton: View {
    let title: String
    var systemImage: String? = nil
    let action: () -> Void
    var body: some View {
        Button(action: action) {
            HStack(spacing: 8) {
                if let systemImage { Image(systemName: systemImage) }
                Text(title).fontWeight(.semibold)
            }
            .frame(maxWidth: .infinity)
            .padding(.vertical, 13)
            .background(Theme.chip)
            .foregroundColor(Theme.blue)
            .clipShape(RoundedRectangle(cornerRadius: 14, style: .continuous))
        }
    }
}

struct StatusPill: View {
    let text: String
    let ok: Bool
    var body: some View {
        Text(text)
            .font(.caption.weight(.bold))
            .padding(.horizontal, 12).padding(.vertical, 6)
            .background(ok ? Color(red: Double(0xDF) / 255.0, green: Double(0xF5) / 255.0, blue: Double(0xE7) / 255.0)
                           : Color(red: Double(0xFD) / 255.0, green: Double(0xE3) / 255.0, blue: Double(0xE3) / 255.0))
            .foregroundColor(ok ? Theme.green : Theme.red)
            .clipShape(Capsule())
    }
}
