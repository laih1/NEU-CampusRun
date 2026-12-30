import SwiftUI

/// 暖灰极简 + 塑胶跑道陶红统一语义色板（与 Android 端保持一致）
enum TrackClay {
    static let bg = Color(hex: 0xF6F5F1)
    static let surface = Color(hex: 0xFFFFFF)
    static let input = Color(hex: 0xEFECE6)
    static let div = Color(hex: 0xE8E4DC)
    static let border = Color(hex: 0xDDD8CE)
    static let ink = Color(hex: 0x18181B)
    static let sub = Color(hex: 0x66625B)
    static let primary = Color(hex: 0xC84B31)
    static let primaryTint = Color(hex: 0xFBF0EC)
    static let primaryBorder = Color(hex: 0xE6B3A6)
    static let primaryDeep = Color(hex: 0x9F3520)
    static let success = Color(hex: 0x2A6F4E)
    static let successTint = Color(hex: 0xECF5F0)
    static let warn = Color(hex: 0x9A5B13)
    static let warnTint = Color(hex: 0xFDF4E7)
    static let danger = Color(hex: 0xC93B3B)
    static let dangerTint = Color(hex: 0xFCEFEF)
    static let dangerBorder = Color(hex: 0xE8A8A8)
    static let infield = Color(hex: 0xEDF4EE)
    static let rail = Color(hex: 0xF1D4CB)
}

struct ContentView: View {
    @StateObject private var store = RunStore()
    @AppStorage("cr_ios_app_guide_seen_v2") private var guideSeen = false
    @State private var showGuideSheet = false
    @State private var firstOpenCountdown = 3
    @State private var showSettingsPage = false
    @State private var showMapPicker = false
    @State private var showNoSpotAlert = false
    @State private var pendingDeleteSpot: PlaygroundSpot? = nil
    @State private var expandFilter = false
    @State private var expandRun = true
    @State private var selectedZoneIdx = 0

    var body: some View {
        ZStack(alignment: .bottom) {
            TrackClay.bg.ignoresSafeArea()

            VStack(spacing: 0) {
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 12) {
                        headerStatusRow
                        TrackPreviewCard(store: store)
                        spotCard
                        filterCard
                        runSettingsCard
                        Spacer().frame(height: 16)
                    }
                    .padding(.horizontal, 14)
                    .padding(.top, 10)
                }

                bottomDock
            }

            if let toast = store.toastText {
                Text(toast)
                    .font(.caption.bold())
                    .padding(.horizontal, 16)
                    .padding(.vertical, 10)
                    .background(TrackClay.surface)
                    .foregroundColor(TrackClay.ink)
                    .cornerRadius(999)
                    .overlay(Capsule().stroke(TrackClay.primaryBorder, lineWidth: 1))
                    .shadow(color: Color.black.opacity(0.08), radius: 10, y: 4)
                    .padding(.bottom, 86)
                    .transition(.opacity)
            }

            if !guideSeen || showGuideSheet {
                Color.black.opacity(0.48)
                    .ignoresSafeArea()
                    .onTapGesture {
                        if guideSeen { showGuideSheet = false }
                    }
                VStack(alignment: .leading, spacing: 12) {
                    Text("使用前须知与快速上手")
                        .font(.headline.bold())
                        .foregroundColor(TrackClay.ink)
                    ScrollView {
                        Text("【风控与安全】\n• 任何模拟定位或网页注入都无法保证绝对不被检测，风控策略可能随时热更新或静默上报，请合理合规使用并自行评估风险。\n• 本应用不会读取或上传校园网账号密码，登录态仅保存在本机容器内。\n\n【快速上手】\n1. 选择内置操场、配速与目标距离（点位过滤每区至少保留 2 个摄像头）。\n2. 点底部「开始乐跑」进入内置乐跑网页，到第二页地图页点绿色开始按钮才正式逆时针起跑。\n3. 跑步期间请保持前台亮屏（已自动开启防息屏）。")
                            .font(.subheadline)
                            .foregroundColor(TrackClay.sub)
                            .fixedSize(horizontal: false, vertical: true)
                    }
                    .frame(maxHeight: 280)

                    if let repoUrl = URL(string: "https://github.com/laih1/NEU-CampusRun/releases") {
                        Link("开源仓库与更新：github.com/laih1/NEU-CampusRun", destination: repoUrl)
                            .font(.caption.bold())
                            .foregroundColor(TrackClay.primaryDeep)
                    }

                    let locked = (!guideSeen && firstOpenCountdown > 0)
                    Button(action: {
                        guard !locked else { return }
                        guideSeen = true
                        showGuideSheet = false
                    }) {
                        Text(locked ? "请仔细阅读 · \(firstOpenCountdown) 秒后可继续" : "我已知晓，开始使用")
                            .font(.subheadline.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(locked ? TrackClay.input : TrackClay.primary)
                            .foregroundColor(locked ? TrackClay.sub : .white)
                            .cornerRadius(12)
                    }
                    .disabled(locked)
                }
                .padding(20)
                .background(TrackClay.surface)
                .cornerRadius(20)
                .shadow(color: Color.black.opacity(0.18), radius: 20, y: 8)
                .padding(.horizontal, 24)
                .onAppear {
                    if !guideSeen {
                        firstOpenCountdown = 3
                        tickFirstOpenCountdown()
                    }
                }
            }
        }
        .sheet(isPresented: $showMapPicker) {
            MapPickerView { newSpot in
                store.spots.insert(newSpot, at: 0)
                store.activeSpotId = newSpot.id
                store.showToast("已保存操场 · \(newSpot.name)")
            }
        }
        .sheet(isPresented: $showSettingsPage) {
            SettingsPageView(store: store, onOpenGuide: {
                showSettingsPage = false
                DispatchQueue.main.asyncAfter(deadline: .now() + 0.25) {
                    showGuideSheet = true
                }
            })
        }
        .fullScreenCover(isPresented: $store.showBrowser) {
            NeuBrowserScreen(store: store)
        }
        .alert("尚未设置操场", isPresented: $showNoSpotAlert) {
            Button("前往地图选点") { showMapPicker = true }
            Button("取消", role: .cancel) {}
        } message: {
            Text("请先在操场位置中添加并选择一个操场，再开始乐跑。")
        }
        .alert("删除操场", isPresented: Binding(
            get: { pendingDeleteSpot != nil },
            set: { if !$0 { pendingDeleteSpot = nil } }
        )) {
            Button("确定删除", role: .destructive) {
                if let target = pendingDeleteSpot {
                    store.spots.removeAll { $0.id == target.id }
                    if store.activeSpotId == target.id {
                        store.activeSpotId = store.spots.first?.id ?? ""
                    }
                    store.showToast("已删除操场 · \(target.name)")
                }
                pendingDeleteSpot = nil
            }
            Button("取消", role: .cancel) { pendingDeleteSpot = nil }
        } message: {
            Text("确定要删除「\(pendingDeleteSpot?.name ?? "")」吗？内置操场可在设置页随时恢复。")
        }
        .alert("发现新版本 v\(store.availableUpdateVersion ?? "")", isPresented: Binding(
            get: { store.availableUpdateVersion != nil && !showSettingsPage },
            set: { if !$0 { store.availableUpdateVersion = nil } }
        )) {
            if let u = URL(string: store.availableUpdateUrl) {
                Link("前往下载更新", destination: u)
            }
            Button("稍后再说", role: .cancel) {
                store.availableUpdateVersion = nil
            }
        } message: {
            Text(store.availableUpdateNotes)
        }
        .onAppear {
            store.checkForUpdate(silent: true)
        }
    }

    private var headerStatusRow: some View {
        HStack {
            Text("CampusRun")
                .font(.title3.bold())
                .foregroundColor(TrackClay.ink)
            Spacer()
            Button(action: { showSettingsPage = true }) {
                HStack(spacing: 5) {
                    Image(systemName: "gearshape")
                        .font(.caption.bold())
                    Text("设置")
                        .font(.caption.bold())
                }
                .padding(.horizontal, 13)
                .padding(.vertical, 7)
                .background(TrackClay.surface)
                .foregroundColor(TrackClay.ink)
                .cornerRadius(999)
                .overlay(Capsule().stroke(TrackClay.border, lineWidth: 1))
            }
            .accessibilityLabel("打开设置与环境检测")
        }
    }

    private var spotCard: some View {
        VStack(alignment: .leading, spacing: 10) {
            HStack {
                Text("操场位置")
                    .font(.subheadline.bold())
                    .foregroundColor(TrackClay.ink)
                Spacer()
                Button(action: { showMapPicker = true }) {
                    Text("+ 新增")
                        .font(.caption.bold())
                        .foregroundColor(TrackClay.sub)
                }
                .accessibilityLabel("新增操场")
            }

            if store.spots.count <= 4 {
                HStack(spacing: 8) {
                    ForEach(store.spots) { spot in
                        let isSelected = store.activeSpotId == spot.id
                        Button(action: { store.activeSpotId = spot.id }) {
                            Text(isSelected ? "✓ \(spot.name)" : spot.name)
                                .font(.subheadline.weight(isSelected ? .bold : .medium))
                                .lineLimit(1)
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 11)
                                .background(isSelected ? TrackClay.primaryTint : TrackClay.input)
                                .foregroundColor(isSelected ? TrackClay.primaryDeep : TrackClay.ink)
                                .cornerRadius(12)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 12)
                                        .stroke(isSelected ? TrackClay.primaryBorder : Color.clear, lineWidth: 1.2)
                                )
                        }
                        .contextMenu {
                            if store.spots.count > 1 {
                                Button(role: .destructive) {
                                    pendingDeleteSpot = spot
                                } label: {
                                    Label("删除「\(spot.name)」", systemImage: "trash")
                                }
                            }
                        }
                    }
                }
            } else {
                VStack(spacing: 8) {
                    ForEach(store.spots) { spot in
                        let isSelected = store.activeSpotId == spot.id
                        HStack(spacing: 10) {
                            Button(action: { store.activeSpotId = spot.id }) {
                                HStack {
                                    Text(spot.name)
                                        .foregroundColor(isSelected ? TrackClay.primaryDeep : TrackClay.ink)
                                        .font(.subheadline.bold())
                                    Spacer()
                                    Text(isSelected ? "已选 ✓" : "选择")
                                        .font(.caption.bold())
                                        .padding(.horizontal, 10)
                                        .padding(.vertical, 5)
                                        .background(isSelected ? TrackClay.primary : TrackClay.surface)
                                        .foregroundColor(isSelected ? .white : TrackClay.sub)
                                        .cornerRadius(999)
                                }
                            }
                            if store.spots.count > 1 {
                                Button(action: { pendingDeleteSpot = spot }) {
                                    Text("删")
                                        .font(.caption.bold())
                                        .foregroundColor(TrackClay.danger)
                                        .padding(.horizontal, 8)
                                        .padding(.vertical, 5)
                                        .background(TrackClay.dangerTint)
                                        .cornerRadius(8)
                                }
                                .accessibilityLabel("删除操场 \(spot.name)")
                            }
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 10)
                        .background(isSelected ? TrackClay.primaryTint : TrackClay.input)
                        .cornerRadius(12)
                        .overlay(
                            RoundedRectangle(cornerRadius: 12)
                                .stroke(isSelected ? TrackClay.primaryBorder : Color.clear, lineWidth: 1.2)
                        )
                    }
                }
            }
        }
        .padding(14)
        .background(TrackClay.surface)
        .cornerRadius(18)
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(TrackClay.div, lineWidth: 1))
    }

    private var filterCard: some View {
        let subtitle: String = store.rfOff
            ? "已暂停"
            : (store.rfExclude.isEmpty ? "已排除 0 个" : "已排除 \(store.rfExclude.count) 个")
        return cardShell(title: "点位过滤", subtitle: subtitle, expanded: $expandFilter) {
            VStack(alignment: .leading, spacing: 10) {
                Picker("跑区", selection: $selectedZoneIdx) {
                    ForEach(0..<CameraZone.all.count, id: \.self) { idx in
                        Text(CameraZone.all[idx].name).tag(idx)
                    }
                }
                .pickerStyle(.segmented)

                let zone = CameraZone.all[selectedZoneIdx]
                LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                    ForEach(0..<zone.camIds.count, id: \.self) { idx in
                        let cid = zone.camIds[idx]
                        let excluded = store.rfExclude.contains(cid)
                        Button(action: { store.toggleCamera(cid, in: zone) }) {
                            Text(excluded ? "✕ \(zone.labels[idx])" : zone.labels[idx])
                                .font(.caption.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(excluded ? TrackClay.dangerTint : TrackClay.input)
                                .foregroundColor(store.rfOff ? TrackClay.sub : (excluded ? TrackClay.danger : TrackClay.ink))
                                .cornerRadius(10)
                                .overlay(
                                    RoundedRectangle(cornerRadius: 10)
                                        .stroke(excluded ? TrackClay.dangerBorder : Color.clear, lineWidth: 1)
                                )
                        }
                    }
                }

                Text("点击摄像头即可排除 · 每跑区至少保留 2 个")
                    .font(.caption2)
                    .foregroundColor(TrackClay.sub)

                HStack(spacing: 8) {
                    Button(action: {
                        store.rfExclude.removeAll()
                        store.showToast("已清空排除点位")
                    }) {
                        Text("清空排除")
                            .font(.caption.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 9)
                            .background(TrackClay.input)
                            .foregroundColor(TrackClay.ink)
                            .cornerRadius(10)
                    }
                    Button(action: {
                        store.rfOff.toggle()
                        store.showToast(store.rfOff ? "已暂停点位过滤" : "已恢复点位过滤")
                    }) {
                        Text(store.rfOff ? "恢复过滤" : "暂停过滤")
                            .font(.caption.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 9)
                            .background(store.rfOff ? TrackClay.primaryTint : TrackClay.warnTint)
                            .foregroundColor(store.rfOff ? TrackClay.primaryDeep : TrackClay.warn)
                            .cornerRadius(10)
                    }
                }
            }
        }
    }

    private var runSettingsCard: some View {
        cardShell(title: "跑步设置", subtitle: "\(store.paceMin)'\(String(format: "%02d", store.paceSec))\" · \(String(format: "%.1f", store.distKm)) km", expanded: $expandRun) {
            VStack(alignment: .leading, spacing: 12) {
                HStack(spacing: 8) {
                    pacePreset("慢跑 7'30\"", m: 7, s: 30)
                    pacePreset("正常 6'20\"", m: 6, s: 20)
                    pacePreset("快跑 5'15\"", m: 5, s: 15)
                }

                HStack(spacing: 8) {
                    Text("自定义配速")
                        .font(.caption.bold())
                        .foregroundColor(TrackClay.sub)
                    Spacer()
                    Menu {
                        ForEach(3...15, id: \.self) { m in
                            Button("\(m) 分") { store.paceMin = m }
                        }
                    } label: {
                        Text("\(store.paceMin) 分 ▾")
                            .font(.subheadline.bold())
                            .foregroundColor(TrackClay.ink)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(TrackClay.input)
                            .cornerRadius(9)
                    }
                    Menu {
                        ForEach(Array(stride(from: 0, through: 55, by: 5)), id: \.self) { s in
                            Button(String(format: "%02d 秒", s)) { store.paceSec = s }
                        }
                    } label: {
                        Text(String(format: "%02d 秒 ▾", store.paceSec))
                            .font(.subheadline.bold())
                            .foregroundColor(TrackClay.ink)
                            .padding(.horizontal, 12)
                            .padding(.vertical, 7)
                            .background(TrackClay.input)
                            .cornerRadius(9)
                    }
                    Text("/km")
                        .font(.caption)
                        .foregroundColor(TrackClay.sub)
                }

                Divider().background(TrackClay.div)

                HStack {
                    Text("目标距离")
                        .font(.caption.bold())
                        .foregroundColor(TrackClay.sub)
                    Slider(value: $store.distKm, in: 0.5...10.0, step: 0.1)
                        .tint(TrackClay.primary)
                    Text(String(format: "%.1f km", store.distKm))
                        .font(.subheadline.bold())
                        .foregroundColor(TrackClay.ink)
                        .frame(width: 58, alignment: .trailing)
                }

                HStack(spacing: 8) {
                    distPreset("1km", km: 1.0)
                    distPreset("2km", km: 2.0)
                    distPreset("3km", km: 3.0)
                    distPreset("5km", km: 5.0)
                }

                Text("预估用时 \(store.formattedDuration(store.estimatedTotalSeconds)) · 预计 \(store.estimatedFinishClock) 完成")
                    .font(.caption.bold())
                    .foregroundColor(TrackClay.primaryDeep)
                    .frame(maxWidth: .infinity, alignment: .leading)
                    .padding(.horizontal, 12)
                    .padding(.vertical, 9)
                    .background(TrackClay.primaryTint)
                    .cornerRadius(10)
            }
        }
    }

    private var bottomDock: some View {
        HStack(spacing: 10) {
            Button(action: {
                if store.isRunning {
                    store.stopRun(reachedGoal: false, resetProgress: false)
                } else if store.activeSpot == nil {
                    showNoSpotAlert = true
                } else {
                    store.startRun()
                }
            }) {
                Text(store.isRunning ? "停止模拟" : (store.savedDistanceMeters > 0.5 ? "继续乐跑" : "开始乐跑"))
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 13)
                    .background(store.isRunning ? TrackClay.danger : TrackClay.primary)
                    .foregroundColor(.white)
                    .cornerRadius(999)
            }
            .frame(maxWidth: .infinity)

            Button(action: { store.showBrowser = true }) {
                Text("乐跑网页")
                    .font(.subheadline.bold())
                    .padding(.horizontal, 18)
                    .padding(.vertical, 13)
                    .background(TrackClay.input)
                    .foregroundColor(TrackClay.ink)
                    .cornerRadius(999)
                    .overlay(Capsule().stroke(TrackClay.border, lineWidth: 1))
            }
            .accessibilityLabel("打开东大乐跑网页")
        }
        .padding(.horizontal, 14)
        .padding(.top, 10)
        .padding(.bottom, 12)
        .background(TrackClay.surface)
        .overlay(Rectangle().fill(TrackClay.div).frame(height: 1), alignment: .top)
    }

    private func tickFirstOpenCountdown() {
        DispatchQueue.main.asyncAfter(deadline: .now() + 1.0) {
            if !guideSeen && firstOpenCountdown > 0 {
                firstOpenCountdown -= 1
                if firstOpenCountdown > 0 {
                    tickFirstOpenCountdown()
                }
            }
        }
    }

    private func distPreset(_ title: String, km: Double) -> some View {
        let selected = abs(store.distKm - km) < 0.05
        return Button(action: { store.distKm = km }) {
            Text(title)
                .font(.caption.bold())
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(selected ? TrackClay.primaryTint : TrackClay.input)
                .foregroundColor(selected ? TrackClay.primaryDeep : TrackClay.ink)
                .cornerRadius(10)
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(selected ? TrackClay.primaryBorder : Color.clear, lineWidth: 1.2)
                )
        }
    }

    private func pacePreset(_ title: String, m: Int, s: Int) -> some View {
        let selected = (store.paceMin == m && store.paceSec == s)
        return Button(action: {
            store.paceMin = m
            store.paceSec = s
        }) {
            Text(title)
                .font(.caption.bold())
                .frame(maxWidth: .infinity)
                .padding(.vertical, 9)
                .background(selected ? TrackClay.primaryTint : TrackClay.input)
                .foregroundColor(selected ? TrackClay.primaryDeep : TrackClay.ink)
                .cornerRadius(10)
                .overlay(
                    RoundedRectangle(cornerRadius: 10)
                        .stroke(selected ? TrackClay.primaryBorder : Color.clear, lineWidth: 1.2)
                )
        }
    }

    private func cardShell<Content: View>(title: String, subtitle: String, expanded: Binding<Bool>, @ViewBuilder content: () -> Content) -> some View {
        VStack(spacing: 0) {
            Button(action: { withAnimation(.easeInOut(duration: 0.2)) { expanded.wrappedValue.toggle() } }) {
                HStack {
                    Text(title)
                        .font(.subheadline.bold())
                        .foregroundColor(TrackClay.ink)
                    Spacer()
                    Text(subtitle)
                        .font(.caption)
                        .foregroundColor(TrackClay.sub)
                    Image(systemName: expanded.wrappedValue ? "chevron.up" : "chevron.down")
                        .font(.caption)
                        .foregroundColor(TrackClay.sub)
                }
                .padding(14)
            }
            if expanded.wrappedValue {
                Divider().background(TrackClay.div)
                content()
                    .padding(14)
            }
        }
        .background(TrackClay.surface)
        .cornerRadius(18)
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(TrackClay.div, lineWidth: 1))
    }
}

/// 独立「设置」页面：合并环境检测弹窗 + 运行偏好 + 帮助与关于
struct SettingsPageView: View {
    @ObservedObject var store: RunStore
    @Environment(\.dismiss) private var dismiss
    var onOpenGuide: () -> Void
    @State private var showEnvCheckDialog = false

    var body: some View {
        NavigationView {
            ScrollView {
                VStack(spacing: 12) {
                    // 1. 环境检测（单独弹窗）
                    Button(action: { showEnvCheckDialog = true }) {
                        HStack {
                            VStack(alignment: .leading, spacing: 3) {
                                Text("环境检测")
                                    .font(.subheadline.bold())
                                    .foregroundColor(TrackClay.ink)
                                Text("前台防息屏、通知权限与内置操场检查")
                                    .font(.caption)
                                    .foregroundColor(TrackClay.sub)
                            }
                            Spacer()
                            Text("● 就绪")
                                .font(.caption.bold())
                                .padding(.horizontal, 10)
                                .padding(.vertical, 5)
                                .background(TrackClay.successTint)
                                .foregroundColor(TrackClay.success)
                                .cornerRadius(999)
                            Image(systemName: "chevron.right")
                                .font(.caption)
                                .foregroundColor(TrackClay.sub)
                        }
                        .padding(14)
                        .background(TrackClay.surface)
                        .cornerRadius(16)
                        .overlay(RoundedRectangle(cornerRadius: 16).stroke(TrackClay.div, lineWidth: 1))
                    }

                    // 2. 运行偏好
                    VStack(alignment: .leading, spacing: 12) {
                        Text("运行偏好")
                            .font(.subheadline.bold())
                            .foregroundColor(TrackClay.ink)
                        Toggle("开始乐跑自动跳转网页", isOn: $store.autoJumpWeb)
                            .tint(TrackClay.primary)
                            .foregroundColor(TrackClay.ink)
                            .font(.subheadline)
                        Divider().background(TrackClay.div)
                        Toggle("网页开始乐跑作为起跑触发", isOn: $store.webTriggerStart)
                            .tint(TrackClay.primary)
                            .foregroundColor(TrackClay.ink)
                            .font(.subheadline)
                        Divider().background(TrackClay.div)
                        Toggle("记住登录状态（本机 Keychain 加密）", isOn: $store.rememberLogin)
                            .tint(TrackClay.primary)
                            .foregroundColor(TrackClay.ink)
                            .font(.subheadline)
                        Button(action: {
                            store.clearCredentials()
                            store.showToast("已清除本机保存的登录信息")
                        }) {
                            Text("清除已保存登录")
                                .font(.caption.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 10)
                                .background(TrackClay.input)
                                .foregroundColor(TrackClay.sub)
                                .cornerRadius(10)
                        }
                    }
                    .padding(14)
                    .background(TrackClay.surface)
                    .cornerRadius(16)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(TrackClay.div, lineWidth: 1))

                    // 3. 帮助与关于
                    VStack(alignment: .leading, spacing: 8) {
                        Text("帮助与关于")
                            .font(.subheadline.bold())
                            .foregroundColor(TrackClay.ink)
                            .padding(.bottom, 2)

                        Button(action: {
                            if let v = store.latestFoundVersion {
                                store.availableUpdateVersion = v
                            } else {
                                store.showToast("正在检查新版本…")
                                store.checkForUpdate(silent: false)
                            }
                        }) {
                            HStack {
                                if let v = store.latestFoundVersion {
                                    Text("发现新版本 v\(v) · 点击前往更新")
                                        .font(.subheadline.bold())
                                        .foregroundColor(TrackClay.primaryDeep)
                                } else {
                                    Text("检查自动更新 · 当前 v\(RunStore.currentAppVersion)")
                                        .font(.subheadline)
                                        .foregroundColor(TrackClay.ink)
                                }
                                Spacer()
                            }
                            .padding(12)
                            .background(store.latestFoundVersion != nil ? TrackClay.primaryTint : TrackClay.input)
                            .cornerRadius(10)
                            .overlay(
                                RoundedRectangle(cornerRadius: 10)
                                    .stroke(store.latestFoundVersion != nil ? TrackClay.primaryBorder : Color.clear, lineWidth: 1)
                            )
                        }

                        Button(action: onOpenGuide) {
                            HStack {
                                Text("使用须知与教程")
                                    .font(.subheadline)
                                    .foregroundColor(TrackClay.ink)
                                Spacer()
                            }
                            .padding(12)
                            .background(TrackClay.input)
                            .cornerRadius(10)
                        }

                        Button(action: { store.restoreBuiltinSpots() }) {
                            HStack {
                                Text("恢复内置东大操场")
                                    .font(.subheadline)
                                    .foregroundColor(TrackClay.ink)
                                Spacer()
                            }
                            .padding(12)
                            .background(TrackClay.input)
                            .cornerRadius(10)
                        }

                        if let repoUrl = URL(string: "https://github.com/laih1/NEU-CampusRun/releases") {
                            Link(destination: repoUrl) {
                                HStack {
                                    Text("开源仓库 · GitHub Releases")
                                        .font(.subheadline)
                                        .foregroundColor(TrackClay.sub)
                                    Spacer()
                                }
                                .padding(12)
                                .background(TrackClay.input)
                                .cornerRadius(10)
                            }
                        }
                    }
                    .padding(14)
                    .background(TrackClay.surface)
                    .cornerRadius(16)
                    .overlay(RoundedRectangle(cornerRadius: 16).stroke(TrackClay.div, lineWidth: 1))
                }
                .padding(14)
            }
            .background(TrackClay.bg.ignoresSafeArea())
            .navigationTitle("设置")
            .navigationBarTitleDisplayMode(.inline)
            .toolbar {
                ToolbarItem(placement: .confirmationAction) {
                    Button("完成") { dismiss() }
                        .foregroundColor(TrackClay.primary)
                }
            }
            .alert("环境检测", isPresented: $showEnvCheckDialog) {
                Button("恢复内置操场") { store.restoreBuiltinSpots() }
                Button("我知道了", role: .cancel) {}
            } message: {
                Text("• 前台防息屏：跑步时自动保持屏幕常亮\n• 内置操场：当前已配置 \(store.spots.count) 个操场\n• 提醒：iOS 切后台会冻结网页，跑步时请保持 App 在前台")
            }
            .alert("发现新版本 v\(store.availableUpdateVersion ?? "")", isPresented: Binding(
                get: { store.availableUpdateVersion != nil },
                set: { if !$0 { store.availableUpdateVersion = nil } }
            )) {
                if let u = URL(string: store.availableUpdateUrl) {
                    Link("前往下载更新", destination: u)
                }
                Button("稍后再说", role: .cancel) {
                    store.availableUpdateVersion = nil
                }
            } message: {
                Text(store.availableUpdateNotes)
            }
        }
    }
}

struct TrackPreviewCard: View {
    @ObservedObject var store: RunStore

    var body: some View {
        VStack(spacing: 8) {
            Canvas { ctx, size in
                let spot = store.activeSpot ?? PlaygroundSpot.builtinNeu[0]
                let P = max(100.0, spot.perimeter)
                let N = 160
                var pts: [CGPoint] = []
                pts.reserveCapacity(N)
                var minX = Double.greatestFiniteMagnitude
                var maxX = -Double.greatestFiniteMagnitude
                var minY = Double.greatestFiniteMagnitude
                var maxY = -Double.greatestFiniteMagnitude
                for i in 0..<N {
                    let loc = TrackMath.localAt(spot: spot, d: P * Double(i) / Double(N))
                    minX = min(minX, loc.0); maxX = max(maxX, loc.0)
                    minY = min(minY, loc.1); maxY = max(maxY, loc.1)
                    pts.append(CGPoint(x: loc.0, y: loc.1))
                }
                let spanX = max(1.0, maxX - minX)
                let spanY = max(1.0, maxY - minY)
                let pad: CGFloat = 18
                let scale = min((size.width - pad * 2) / CGFloat(spanX), (size.height - pad * 2) / CGFloat(spanY))
                let ox = size.width / 2 - CGFloat(minX + maxX) / 2 * scale
                let oy = size.height / 2 - CGFloat(minY + maxY) / 2 * scale

                var path = Path()
                for (idx, p) in pts.enumerated() {
                    let mapped = CGPoint(x: ox + p.x * scale, y: oy + p.y * scale)
                    if idx == 0 { path.move(to: mapped) } else { path.addLine(to: mapped) }
                }
                path.closeSubpath()

                ctx.fill(path, with: .color(TrackClay.infield))
                ctx.stroke(path, with: .color(TrackClay.rail), style: StrokeStyle(lineWidth: 13, lineJoin: .round))
                ctx.stroke(path, with: .color(TrackClay.primary), style: StrokeStyle(lineWidth: 8.5, lineJoin: .round))
                ctx.stroke(path, with: .color(Color.white.opacity(0.8)), style: StrokeStyle(lineWidth: 1.1, dash: [4, 5]))

                // 起终点线
                let a = TrackMath.localAt(spot: spot, d: 0)
                let b = TrackMath.localAt(spot: spot, d: 0.5)
                let ax = ox + CGFloat(a.0) * scale, ay = oy + CGFloat(a.1) * scale
                let dx = CGFloat(b.0 - a.0), dy = CGFloat(b.1 - a.1)
                let len = max(0.001, hypot(dx, dy))
                let nx = -dy / len, ny = dx / len
                var startLine = Path()
                startLine.move(to: CGPoint(x: ax - nx * 7, y: ay - ny * 7))
                startLine.addLine(to: CGPoint(x: ax + nx * 7, y: ay + ny * 7))
                ctx.stroke(startLine, with: .color(TrackClay.ink), lineWidth: 2.4)

                // 当前跑动位置点
                let curLoc = TrackMath.localAt(spot: spot, d: store.distanceMeters)
                let cx = ox + CGFloat(curLoc.0) * scale
                let cy = oy + CGFloat(curLoc.1) * scale
                let ringRect = CGRect(x: cx - 10, y: cy - 10, width: 20, height: 20)
                ctx.stroke(Path(ellipseIn: ringRect), with: .color(TrackClay.primary.opacity(0.35)), lineWidth: 2)
                let dotRect = CGRect(x: cx - 5.5, y: cy - 5.5, width: 11, height: 11)
                ctx.fill(Path(ellipseIn: dotRect), with: .color(TrackClay.ink))
                let innerRect = CGRect(x: cx - 2, y: cy - 2, width: 4, height: 4)
                ctx.fill(Path(ellipseIn: innerRect), with: .color(.white))
            }
            .frame(height: 122)

            HStack {
                Text(store.isRunning
                     ? String(format: "已跑 %.2f km", store.distanceMeters / 1000.0)
                     : "\(store.activeSpot?.name ?? "操场") · \(store.paceMin)'\(String(format: "%02d", store.paceSec))\"/km")
                    .font(.caption.bold())
                    .foregroundColor(store.isRunning ? TrackClay.primaryDeep : TrackClay.ink)
                Spacer()
                Text("目标 \(String(format: "%.1f", store.distKm)) km")
                    .font(.caption)
                    .foregroundColor(TrackClay.sub)
            }
            .padding(.horizontal, 10)
            .padding(.vertical, 7)
            .background(store.isRunning ? TrackClay.primaryTint : TrackClay.input)
            .cornerRadius(10)
        }
        .padding(12)
        .background(TrackClay.surface)
        .cornerRadius(18)
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(TrackClay.div, lineWidth: 1))
        .accessibilityElement(children: .combine)
    }
}
