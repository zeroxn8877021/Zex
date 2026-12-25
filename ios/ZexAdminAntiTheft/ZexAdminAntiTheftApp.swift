import SwiftUI
import UIKit

@main
struct ZexAdminAntiTheftApp: App {
    @StateObject private var state = AppState()

    init() {
        UIDevice.current.isBatteryMonitoringEnabled = true
    }

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(state)
                .environmentObject(state.location)
                .onAppear { state.startPolling() }
        }
    }
}
