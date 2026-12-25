import Foundation
import AVFoundation
import AudioToolbox
import UserNotifications

/// "Ring" the iOS-legal way. A normal app cannot force max volume, cannot
/// ring through Do Not Disturb / Focus, and cannot use critical alerts
/// without a special Apple entitlement. What it CAN do:
/// - foreground: play a repeating alert sound + vibration,
/// - background: post a local notification with the default sound.
/// Polling also only runs reliably while the app is in the foreground
/// (see README: APNs push would be the real background route).
final class RingPlayer {
    private var timer: Timer?
    private(set) var isRinging = false

    func start() {
        guard !isRinging else { return }
        isRinging = true
        try? AVAudioSession.sharedInstance().setCategory(.playback, mode: .default)
        try? AVAudioSession.sharedInstance().setActive(true)
        playOnce()
        timer = Timer.scheduledTimer(withTimeInterval: 1.4, repeats: true) { [weak self] _ in
            self?.playOnce()
        }
        postNotification(title: "Zex Admin — Ring", body: "Owner ne device ring kiya hai.")
    }

    func stop() {
        isRinging = false
        timer?.invalidate()
        timer = nil
        try? AVAudioSession.sharedInstance().setActive(false)
    }

    private func playOnce() {
        AudioServicesPlaySystemSound(1005) // system alert sound
        AudioServicesPlaySystemSound(kSystemSoundID_Vibrate)
    }

    func postNotification(title: String, body: String) {
        let content = UNMutableNotificationContent()
        content.title = title
        content.body = body
        content.sound = .default
        let request = UNNotificationRequest(
            identifier: UUID().uuidString, content: content, trigger: nil)
        UNUserNotificationCenter.current().add(request)
    }

    static func requestNotificationPermission() {
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound, .badge]) { _, _ in }
    }
}
