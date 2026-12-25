import Foundation

/// Same server + contract as the Android app:
///   POST /api/register {deviceId,deviceName,ownerPassword,deviceSecret,activationCode}
///   POST /api/update-device {deviceId,deviceSecret,ownerPassword,activationCode?,deviceName?,mobileNumber?}
///   POST /api/report   {deviceId,deviceSecret,type,lat,lng,accuracy,battery,sim,message,ts}
///   POST /api/poll     {deviceId,deviceSecret} -> {ok,activated,commands:[{id,type,message}]}
///   POST /api/ack      {deviceId,deviceSecret,commandId,status}
struct APIClient {
    static let base = URL(string: "https://zex-admin-antitheft.pages.dev")!

    struct CommandDTO: Decodable {
        let id: String
        let type: String
        let message: String?
    }

    struct BasicResponse: Decodable {
        let ok: Bool?
        let activated: Bool?
        let error: String?
        let mobileLast4: String?
    }

    struct PollResponse: Decodable {
        let ok: Bool?
        let activated: Bool?
        let error: String?
        let commands: [CommandDTO]?
    }

    private struct RegisterBody: Encodable {
        let deviceId: String
        let deviceName: String
        let ownerPassword: String
        let deviceSecret: String
        let activationCode: String
    }

    private struct ReportBody: Encodable {
        let deviceId: String
        let deviceSecret: String
        let type: String
        let lat: Double?
        let lng: Double?
        let accuracy: Double?
        let battery: Int
        let sim: String
        let message: String
        let ts: Int64
    }

    private struct PollBody: Encodable {
        let deviceId: String
        let deviceSecret: String
    }

    private struct UpdateDeviceBody: Encodable {
        let deviceId: String
        let deviceSecret: String
        let ownerPassword: String
        let activationCode: String?
        let deviceName: String?
        // nil = field omitted (no change). Removal uses explicit JSON null
        // via UpdateMobileBody below, matching Android JSONObject.NULL.
        let mobileNumber: String?
    }

    private struct AckBody: Encodable {
        let deviceId: String
        let deviceSecret: String
        let commandId: String
        let status: String
    }

    enum APIError: LocalizedError {
        case http(Int, String)
        var errorDescription: String? {
            switch self {
            case .http(let code, let message): return "HTTP \(code) \(message)"
            }
        }
    }

    private func post<T: Decodable, B: Encodable>(_ path: String, body: B) async throws -> T {
        var request = URLRequest(url: Self.base.appendingPathComponent(path))
        request.httpMethod = "POST"
        request.timeoutInterval = 12
        request.setValue("application/json", forHTTPHeaderField: "Content-Type")
        request.httpBody = try JSONEncoder().encode(body)
        let (data, response) = try await URLSession.shared.data(for: request)
        let code = (response as? HTTPURLResponse)?.statusCode ?? 0
        if code >= 400 {
            let decoded = try? JSONDecoder().decode(BasicResponse.self, from: data)
            throw APIError.http(code, decoded?.error ?? "")
        }
        return try JSONDecoder().decode(T.self, from: data)
    }

    func register(deviceId: String, deviceName: String, ownerPassword: String,
                  deviceSecret: String, activationCode: String) async throws -> BasicResponse {
        try await post("api/register", body: RegisterBody(
            deviceId: deviceId, deviceName: deviceName, ownerPassword: ownerPassword,
            deviceSecret: deviceSecret, activationCode: activationCode))
    }

    /// v2.2: sync custom activation code / device name, or set mobile login.
    /// Full mobile number is sent once over HTTPS; server stores only an
    /// HMAC hash + last 4 digits (same as Android).
    func updateDevice(deviceId: String, deviceSecret: String, ownerPassword: String,
                      activationCode: String? = nil, deviceName: String? = nil,
                      mobileNumber: String? = nil) async throws -> BasicResponse {
        try await post("api/update-device", body: UpdateDeviceBody(
            deviceId: deviceId, deviceSecret: deviceSecret, ownerPassword: ownerPassword,
            activationCode: activationCode, deviceName: deviceName, mobileNumber: mobileNumber))
    }

    /// Remove mobile-number login: server expects explicit "mobileNumber": null.
    func removeMobile(deviceId: String, deviceSecret: String, ownerPassword: String) async throws -> BasicResponse {
        struct Body: Encodable {
            let deviceId: String
            let deviceSecret: String
            let ownerPassword: String
            let mobileNumber: String?
            enum CodingKeys: String, CodingKey { case deviceId, deviceSecret, ownerPassword, mobileNumber }
            func encode(to encoder: Encoder) throws {
                var c = encoder.container(keyedBy: CodingKeys.self)
                try c.encode(deviceId, forKey: .deviceId)
                try c.encode(deviceSecret, forKey: .deviceSecret)
                try c.encode(ownerPassword, forKey: .ownerPassword)
                try c.encodeNil(forKey: .mobileNumber)
            }
        }
        return try await post("api/update-device", body: Body(
            deviceId: deviceId, deviceSecret: deviceSecret,
            ownerPassword: ownerPassword, mobileNumber: nil))
    }

    func report(deviceId: String, deviceSecret: String, type: String, message: String,
                lat: Double?, lng: Double?, accuracy: Double?, battery: Int) async throws -> BasicResponse {
        // iOS gives normal apps no SIM/ICCID access, so `sim` is honestly empty.
        try await post("api/report", body: ReportBody(
            deviceId: deviceId, deviceSecret: deviceSecret, type: type,
            lat: lat, lng: lng, accuracy: accuracy, battery: battery, sim: "",
            message: message, ts: Int64(Date().timeIntervalSince1970 * 1000)))
    }

    func poll(deviceId: String, deviceSecret: String) async throws -> PollResponse {
        try await post("api/poll", body: PollBody(deviceId: deviceId, deviceSecret: deviceSecret))
    }

    func ack(deviceId: String, deviceSecret: String, commandId: String, status: String) async {
        let _: BasicResponse? = try? await post("api/ack", body: AckBody(
            deviceId: deviceId, deviceSecret: deviceSecret, commandId: commandId, status: status))
    }
}
