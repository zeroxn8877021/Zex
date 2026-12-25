import Foundation
import CoreLocation

/// Location, iOS-legal route only:
/// - "When In Use" is the default ask. "Always" is a separate, second ask and
///   iOS may still downgrade/pause background updates (the blue location
///   indicator shows, and the system throttles a normal App Store app).
/// - There is no silent, guaranteed background tracking for a normal app.
///   For true lost-device tracking Apple ka route Find My hai.
final class LocationManager: NSObject, ObservableObject, CLLocationManagerDelegate {
    private let manager = CLLocationManager()
    private var oneShot: ((CLLocation?) -> Void)?

    @Published var authorization: CLAuthorizationStatus
    @Published var lastLocation: CLLocation?

    override init() {
        authorization = manager.authorizationStatus
        super.init()
        manager.delegate = self
        manager.desiredAccuracy = kCLLocationAccuracyHundredMeters
        manager.distanceFilter = 50
        // Background location needs the "location" UIBackgroundMode (in
        // Info.plist) AND Always authorization; without both, iOS stops it.
        manager.allowsBackgroundLocationUpdates = true
        manager.pausesLocationUpdatesAutomatically = true
    }

    var statusText: String {
        switch authorization {
        case .authorizedAlways: return "Always allowed"
        case .authorizedWhenInUse: return "While using app"
        case .denied: return "Denied — Settings se ON karo"
        case .restricted: return "Restricted"
        case .notDetermined: return "Not asked yet"
        @unknown default: return "Unknown"
        }
    }

    func requestWhenInUse() { manager.requestWhenInUseAuthorization() }

    /// Only call after When-In-Use is granted; iOS shows its own upgrade prompt.
    func requestAlways() { manager.requestAlwaysAuthorization() }

    func startUpdating() {
        guard authorization == .authorizedWhenInUse || authorization == .authorizedAlways else { return }
        manager.startUpdatingLocation()
    }

    func requestOneShot(completion: @escaping (CLLocation?) -> Void) {
        if let last = lastLocation, Date().timeIntervalSince(last.timestamp) < 120 {
            completion(last); return
        }
        oneShot = completion
        manager.requestLocation()
    }

    func locationManagerDidChangeAuthorization(_ manager: CLLocationManager) {
        DispatchQueue.main.async {
            self.authorization = manager.authorizationStatus
            if self.authorization == .authorizedWhenInUse || self.authorization == .authorizedAlways {
                self.startUpdating()
            }
        }
    }

    func locationManager(_ manager: CLLocationManager, didUpdateLocations locations: [CLLocation]) {
        guard let location = locations.last else { return }
        DispatchQueue.main.async {
            self.lastLocation = location
            self.oneShot?(location)
            self.oneShot = nil
        }
    }

    func locationManager(_ manager: CLLocationManager, didFailWithError error: Error) {
        DispatchQueue.main.async {
            self.oneShot?(self.lastLocation)
            self.oneShot = nil
        }
    }
}
