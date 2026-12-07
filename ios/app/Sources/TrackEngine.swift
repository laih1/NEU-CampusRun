import Foundation
import Combine
import UIKit
import UserNotifications

struct PlaygroundSpot: Identifiable, Codable, Equatable {
    var id: String = UUID().uuidString
    var name: String
    var lat: Double
    var lng: Double
    var heading: Double = 0
    var straight: Double = 84.39
    var radius: Double = 36.8

    var perimeter: Double {
        2.0 * straight + 2.0 * .pi * radius
    }

    static let builtinNeu: [PlaygroundSpot] = [
        PlaygroundSpot(id: "neu-hunnan", name: "浑南田径场", lat: 41.651436, lng: 123.413828, heading: 3.00, straight: 84.39, radius: 36.80),
        PlaygroundSpot(id: "neu-wuwu", name: "五五", lat: 41.762865, lng: 123.408033, heading: 3.00, straight: 88.70, radius: 43.56),
        PlaygroundSpot(id: "neu-wusi", name: "五四", lat: 41.765308, lng: 123.417269, heading: 3.00, straight: 88.70, radius: 43.56)
    ]
}

struct CameraZone: Identifiable {
    let id: String
    let name: String
    let camIds: [String]
    let labels: [String]

    static let all: [CameraZone] = [
        CameraZone(id: "hunnan", name: "浑南", camIds: ["4", "5", "6", "7"], labels: ["体育场南", "体育场东", "体育场北", "体育场东北"]),
        CameraZone(id: "wusi", name: "五四", camIds: ["1", "2", "3", "8"], labels: ["田径场西", "田径场东南", "田径场东北", "田径场东"]),
        CameraZone(id: "wuwu", name: "五五", camIds: ["9", "10", "11", "12"], labels: ["五五北", "五五东北", "五五东南", "五五南"])
    ]
}

enum TrackMath {
    static let metersPerDegLat = 111320.0

    static func mod(_ a: Double, _ m: Double) -> Double {
        let r = a.truncatingRemainder(dividingBy: m)
        return r < 0 ? r + m : r
    }

    static func isCurve(spot: PlaygroundSpot, d: Double) -> Bool {
        let t = mod(d, spot.perimeter)
        let L = spot.straight
        let arc = .pi * spot.radius
        return !((t >= 0 && t < L) || (t >= L + arc && t < 2 * L + arc))
    }

    static func localAt(spot: PlaygroundSpot, d: Double) -> (Double, Double) {
        let t = mod(d, spot.perimeter)
        let L = spot.straight
        let R = spot.radius
        let arc = .pi * R
        if t < L {
            return (-L / 2.0 + t, R)
        } else if t < L + arc {
            let a = (t - L) / R
            return (L / 2.0 + R * sin(a), R * cos(a))
        } else if t < 2 * L + arc {
            let s = t - (L + arc)
            return (L / 2.0 - s, -R)
        } else {
            let a = (t - 2 * L - arc) / R
            return (-L / 2.0 - R * sin(a), -R * cos(a))
        }
    }

    static func localToGeo(spot: PlaygroundSpot, x: Double, y: Double) -> (Double, Double) {
        let h = spot.heading * .pi / 180.0
        let east = x * sin(h) + y * cos(h)
        let north = x * cos(h) - y * sin(h)
        let lat = spot.lat + north / metersPerDegLat
        var lngScale = metersPerDegLat * cos(spot.lat * .pi / 180.0)
        if abs(lngScale) < 1e-6 { lngScale = 1e-6 }
        let lng = spot.lng + east / lngScale
        return (lat, lng)
    }

    static func bearing(lat1: Double, lng1: Double, lat2: Double, lng2: Double) -> Double {
        let p1 = lat1 * .pi / 180.0
        let p2 = lat2 * .pi / 180.0
        let dl = (lng2 - lng1) * .pi / 180.0
        let y = sin(dl) * cos(p2)
        let x = cos(p1) * sin(p2) - sin(p1) * cos(p2) * cos(dl)
        let deg = atan2(y, x) * 180.0 / .pi
        return (deg + 360.0).truncatingRemainder(dividingBy: 360.0)
    }
}

final class RunStore: ObservableObject {
    @Published var spots: [PlaygroundSpot] = [] { didSet { persist() } }
    @Published var activeSpotId: String = "" { didSet { persist() } }
    @Published var paceMin: Int = 6 { didSet { persist() } }
    @Published var paceSec: Int = 20 { didSet { persist() } }
    @Published var distKm: Double = 2.0 { didSet { persist() } }
    @Published var autoJumpWeb: Bool = true { didSet { persist() } }
    @Published var webTriggerStart: Bool = true { didSet { persist() } }
    @Published var rfExclude: Set<String> = [] { didSet { persist() } }
    @Published var lastNeuRunUrl: String = "" { didSet { persist() } }
    @Published var lastNeuRunUrlWebVpn: String = "" { didSet { persist() } }
    @Published var lastNeuRunUrlCampus: String = "" { didSet { persist() } }

    @Published var isRunning: Bool = false
    @Published var isStandby: Bool = false
    @Published var isGoalReached: Bool = false
    @Published var isCheckIn: Bool = false
    @Published var distanceMeters: Double = 0
    @Published var elapsedSeconds: Double = 0
    @Published var savedDistanceMeters: Double = 0
    private var savedElapsedSeconds: Double = 0
    private var savedSpotId: String = ""
    @Published var currentLat: Double = 41.651436
    @Published var currentLng: Double = 123.413828
    @Published var currentHeading: Double = 0
    @Published var currentSpeed: Double = 0
    @Published var showBrowser: Bool = false
    @Published var toastText: String? = nil

    private var timer: Timer?
    private var lastTick: Date = Date()
    private var drift: Double = 0
    private var startOffset: Double = 0
    private var laneOffset: Double = 0
    private var pacePhase: Double = 0
    private var paceWaveLen: Double = 260.0
    private var paceBias: Double = 1.0
    private var blendActive: Bool = false
    private var blendFromLat: Double = 0
    private var blendFromLng: Double = 0
    private var blendStartD: Double = 0
    private var lastRealLat: Double = 0
    private var lastRealLng: Double = 0
    private var hasRealLoc: Bool = false
    private var loading = false

    private let ud = UserDefaults.standard

    init() {
        load()
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    var activeSpot: PlaygroundSpot? {
        spots.first(where: { $0.id == activeSpotId }) ?? spots.first
    }

    var targetMeters: Double {
        max(100.0, distKm * 1000.0)
    }

    var paceSpeedMs: Double {
        let sec = max(120, paceMin * 60 + paceSec)
        return 1000.0 / Double(sec)
    }

    var estimatedTotalSeconds: Double {
        targetMeters / paceSpeedMs
    }

    var estimatedFinishClock: String {
        let end = Date().addingTimeInterval(estimatedTotalSeconds)
        let f = DateFormatter()
        f.dateFormat = "HH:mm"
        return f.string(from: end)
    }

    func formattedDuration(_ sec: Double) -> String {
        let s = max(0, Int(sec.rounded()))
        return "\(s / 60)分\(String(format: "%02d", s % 60))秒"
    }

    func showToast(_ msg: String) {
        DispatchQueue.main.async {
            self.toastText = msg
            DispatchQueue.main.asyncAfter(deadline: .now() + 2.6) {
                if self.toastText == msg { self.toastText = nil }
            }
        }
    }

    func toggleCamera(_ camId: String, in zone: CameraZone) {
        if rfExclude.contains(camId) {
            rfExclude.remove(camId)
        } else {
            let blockedCount = zone.camIds.filter { rfExclude.contains($0) }.count
            if zone.camIds.count - (blockedCount + 1) < 2 {
                showToast("\(zone.name)跑区至少保留 2 个点位")
                return
            }
            rfExclude.insert(camId)
        }
    }

    func startRun() {
        guard let spot = activeSpot else {
            showToast("请先设置操场位置")
            return
        }
        let canResume = savedDistanceMeters > 0.5 && savedSpotId == spot.id && savedDistanceMeters < targetMeters - 1.0
        isRunning = true
        distanceMeters = canResume ? savedDistanceMeters : 0
        elapsedSeconds = canResume ? savedElapsedSeconds : 0
        if !canResume {
            laneOffset = Double.random(in: -0.5...0.9)
            var eff = spot
            eff.radius += laneOffset
            startOffset = Double.random(in: 0.0..<eff.perimeter)
            pacePhase = Double.random(in: 0.0..<(2.0 * .pi))
            paceWaveLen = Double.random(in: 210.0...330.0)
            paceBias = Double.random(in: 0.975...1.025)
        }
        isStandby = !canResume && webTriggerStart
        drift = 0
        lastTick = Date()
        updateCoords(spot: spot, d: distanceMeters, withJitter: false)
        UIApplication.shared.isIdleTimerDisabled = true

        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { [weak self] _ in
            self?.step()
        }
        if autoJumpWeb {
            showBrowser = true
        }
        if canResume {
            showToast(String(format: "已从暂停位置继续 · %.2f km", distanceMeters / 1000.0))
        } else {
            showToast(isStandby ? "已在操场起点待命 · 点击网页开始乐跑即起跑" : "已开始模拟跑动")
        }
    }

    func pauseRun() {
        guard isRunning, !isStandby, let spot = activeSpot else { return }
        isStandby = true
        currentSpeed = 0
        savedDistanceMeters = distanceMeters
        savedElapsedSeconds = elapsedSeconds
        savedSpotId = spot.id
        updateCoords(spot: spot, d: distanceMeters, withJitter: false)
        showToast("已原地暂停 · 再次开启将从当前位置继续")
    }

    func addDistance(meters: Double) {
        distKm = ((distKm + meters / 1000.0) * 10.0).rounded() / 10.0
        showToast(String(format: "已加跑 %.0fm · 新目标 %.1f km", meters, distKm))
    }

    func beginMove() {
        guard isRunning, isStandby else { return }
        let resumed = distanceMeters > 0.5
        isStandby = false
        lastTick = Date()
        showToast(resumed ? "已从暂停位置继续跑动" : "已触发起跑 · 正在沿操场逆时针跑动")
    }

    func stopRun(reachedGoal: Bool = false, resetProgress: Bool = false) {
        if reachedGoal || resetProgress {
            savedDistanceMeters = 0
            savedElapsedSeconds = 0
            savedSpotId = ""
        } else if distanceMeters > 0.5, let spot = activeSpot {
            savedDistanceMeters = distanceMeters
            savedElapsedSeconds = elapsedSeconds
            savedSpotId = spot.id
        }
        isRunning = false
        isStandby = false
        isGoalReached = false
        isCheckIn = false
        blendActive = false
        currentSpeed = 0
        timer?.invalidate()
        timer = nil
        UIApplication.shared.isIdleTimerDisabled = false
        if reachedGoal {
            notifyGoalReached()
            showToast("已达到目标距离 · 请在网页点击结束跑步")
        } else if resetProgress {
            showToast("已结束模拟跑动")
        } else {
            showToast("已停止模拟跑动 · 下次将从当前位置继续")
        }
    }

    func startCheckIn() {
        guard isRunning else {
            showToast("请先开始乐跑后再使用扫脸打卡")
            return
        }
        isCheckIn = true
        isStandby = true
        currentSpeed = 0
        hasRealLoc = false
        savedDistanceMeters = distanceMeters
        savedElapsedSeconds = elapsedSeconds
        savedSpotId = activeSpot?.id ?? ""
        showToast("已切换真实定位 · 扫脸完成后请点结束打卡")
    }

    func recordRealLocation(lat: Double, lng: Double) {
        guard abs(lat) > 1.0 else { return }
        lastRealLat = lat
        lastRealLng = lng
        hasRealLoc = true
    }

    func endCheckIn() {
        guard isCheckIn, let spot = activeSpot else { return }
        isCheckIn = false
        isGoalReached = false
        if hasRealLoc {
            var effSpot = spot
            effSpot.radius += laneOffset
            let P = effSpot.perimeter
            var bestS: Double = 0
            var bestD2 = Double.greatestFiniteMagnitude
            let N = 120
            for i in 0..<N {
                let s = P * Double(i) / Double(N)
                let loc = TrackMath.localAt(spot: effSpot, d: s)
                let g = TrackMath.localToGeo(spot: spot, x: loc.0, y: loc.1)
                let d2 = pow(g.0 - lastRealLat, 2) + pow(g.1 - lastRealLng, 2)
                if d2 < bestD2 { bestD2 = d2; bestS = s }
            }
            if bestD2 < 0.000025 {
                var off = (bestS - distanceMeters).truncatingRemainder(dividingBy: P)
                if off < 0 { off += P }
                startOffset = off
                blendActive = true
                blendFromLat = lastRealLat
                blendFromLng = lastRealLng
                blendStartD = distanceMeters
            }
        }
        isStandby = false
        lastTick = Date()
        updateCoords(spot: spot, d: distanceMeters, withJitter: false)
        showToast("已结束打卡 · 从真实位置继续跑动")
    }

    private func step() {
        guard isRunning, let spot = activeSpot else { return }
        let now = Date()
        let dt = min(2.5, max(0.1, now.timeIntervalSince(lastTick)))
        lastTick = now

        if isCheckIn {
            currentSpeed = 0
            return
        }

        if isStandby {
            currentSpeed = 0
            updateCoords(spot: spot, d: distanceMeters, withJitter: false)
            return
        }

        var effSpot = spot
        effSpot.radius += laneOffset
        let curveFactor = TrackMath.isCurve(spot: effSpot, d: distanceMeters + startOffset) ? 0.94 : 1.0
        let cyc = 2.0 * .pi * distanceMeters / paceWaveLen + pacePhase
        let wave = 1.0 + 0.06 * sin(cyc) + Double.random(in: -0.025...0.025)
        let v = paceSpeedMs * paceBias * curveFactor * wave
        currentSpeed = v
        distanceMeters += v * dt
        elapsedSeconds += dt

        if distanceMeters >= targetMeters {
            distanceMeters = targetMeters
            isGoalReached = true
            isStandby = true
            currentSpeed = 0
            updateCoords(spot: spot, d: distanceMeters, withJitter: false)
            notifyGoalReached()
            showToast("已达到目标距离 · 已锁定在终点位置，请在网页点击结束跑步")
            return
        }
        updateCoords(spot: spot, d: distanceMeters, withJitter: true)
    }

    private func updateCoords(spot: PlaygroundSpot, d: Double, withJitter: Bool) {
        var effSpot = spot
        effSpot.radius += laneOffset
        let posD = d + startOffset
        let loc = TrackMath.localAt(spot: effSpot, d: posD)
        let ahead = TrackMath.localAt(spot: effSpot, d: posD + 1.5)
        var nx = loc.0
        var ny = loc.1
        if withJitter {
            drift = max(-0.45, min(0.45, drift * 0.85 + Double.random(in: -0.11...0.11)))
            let tx = ahead.0 - loc.0
            let ty = ahead.1 - loc.1
            let tl = max(0.001, hypot(tx, ty))
            nx += (-ty / tl) * drift
            ny += (tx / tl) * drift
        }
        let g1 = TrackMath.localToGeo(spot: spot, x: nx, y: ny)
        let g2 = TrackMath.localToGeo(spot: spot, x: ahead.0, y: ahead.1)
        var lat = g1.0
        var lng = g1.1
        if blendActive {
            let prog = (d - blendStartD) / 25.0
            if prog >= 1.0 {
                blendActive = false
            } else {
                let t = max(0.0, prog)
                lat = blendFromLat + (lat - blendFromLat) * t
                lng = blendFromLng + (lng - blendFromLng) * t
            }
        }
        currentLat = lat
        currentLng = lng
        currentHeading = TrackMath.bearing(lat1: lat, lng1: lng, lat2: g2.0, lng2: g2.1)
    }

    private func notifyGoalReached() {
        let c = UNMutableNotificationContent()
        c.title = "模拟乐跑已达标"
        c.body = String(format: "已完成 %.2f km，请及时在网页点击结束跑步", distKm)
        c.sound = .default
        let req = UNNotificationRequest(identifier: "cr_done", content: c, trigger: nil)
        UNUserNotificationCenter.current().add(req)
    }

    private func load() {
        loading = true
        defer { loading = false }
        if let data = ud.data(forKey: "cr_spots"),
           let decoded = try? JSONDecoder().decode([PlaygroundSpot].self, from: data),
           !decoded.isEmpty {
            spots = decoded
        } else {
            spots = PlaygroundSpot.builtinNeu
        }
        activeSpotId = ud.string(forKey: "cr_active_spot") ?? (spots.first?.id ?? "")
        if ud.object(forKey: "cr_pace_min") != nil { paceMin = ud.integer(forKey: "cr_pace_min") }
        if ud.object(forKey: "cr_pace_sec") != nil { paceSec = ud.integer(forKey: "cr_pace_sec") }
        if ud.object(forKey: "cr_dist_km") != nil { distKm = ud.double(forKey: "cr_dist_km") }
        if ud.object(forKey: "cr_auto_jump") != nil { autoJumpWeb = ud.bool(forKey: "cr_auto_jump") }
        if ud.object(forKey: "cr_web_trigger") != nil { webTriggerStart = ud.bool(forKey: "cr_web_trigger") }
        if let arr = ud.stringArray(forKey: "cr_rf_exclude") { rfExclude = Set(arr) }
        lastNeuRunUrl = ud.string(forKey: "cr_last_neu_url") ?? ""
        lastNeuRunUrlWebVpn = ud.string(forKey: "cr_last_neu_url_webvpn") ?? ""
        lastNeuRunUrlCampus = ud.string(forKey: "cr_last_neu_url_campus") ?? ""
    }

    private func persist() {
        guard !loading else { return }
        if let data = try? JSONEncoder().encode(spots) {
            ud.set(data, forKey: "cr_spots")
        }
        ud.set(activeSpotId, forKey: "cr_active_spot")
        ud.set(paceMin, forKey: "cr_pace_min")
        ud.set(paceSec, forKey: "cr_pace_sec")
        ud.set(distKm, forKey: "cr_dist_km")
        ud.set(autoJumpWeb, forKey: "cr_auto_jump")
        ud.set(webTriggerStart, forKey: "cr_web_trigger")
        ud.set(Array(rfExclude), forKey: "cr_rf_exclude")
        ud.set(lastNeuRunUrl, forKey: "cr_last_neu_url")
        ud.set(lastNeuRunUrlWebVpn, forKey: "cr_last_neu_url_webvpn")
        ud.set(lastNeuRunUrlCampus, forKey: "cr_last_neu_url_campus")
    }
}
