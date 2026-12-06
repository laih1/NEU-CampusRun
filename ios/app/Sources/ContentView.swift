import SwiftUI

struct ContentView: View {
    @StateObject private var store = RunStore()
    @AppStorage("cr_ios_app_guide_seen_v2") private var guideSeen = false
    @State private var guideStep = 0
    @State private var riskCountdown = 3
    @State private var showMapPicker = false
    @State private var showNoSpotAlert = false
    @State private var expandSpot = true
    @State private var expandFilter = false
    @State private var expandRun = true
    @State private var expandApp = false

    var body: some View {
        ZStack(alignment: .bottom) {
            Color.white.ignoresSafeArea()

            VStack(spacing: 0) {
                ScrollView(showsIndicators: false) {
                    VStack(spacing: 12) {
                        headerStatusRow
                        TrackPreviewCard(store: store)
                        spotCard
                        filterCard
                        runSettingsCard
                        appSettingsCard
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
                    .background(Color.white)
                    .foregroundColor(Color(hex: 0x1F242D))
                    .cornerRadius(999)
                    .overlay(Capsule().stroke(Color(hex: 0xEDBA37), lineWidth: 1.5))
                    .padding(.bottom, 132)
                    .transition(.opacity)
            }

            if !guideSeen {
                Color.black.opacity(0.56)
                    .ignoresSafeArea()
                if guideStep == 0 {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("检测与风控重要提示")
                            .font(.headline.bold())
                            .foregroundColor(Color(hex: 0xFE4A49))
                        Text("1. 没有任何模拟定位方案能够保证绝对不被检测。\n\n2. 目标网页代码部署在学校服务器上，随时可能热更新前端或服务端风控策略，例如检测定位与接口重写、异常配速、短时间跨校区、后续接入传感器校验等。\n\n3. 即使触发风控或环境检测，也可能以静默上报方式记录而不会在页面上弹窗报错。\n\n4. 请勿将本应用视为绝对安全的方案，务必遵守学校规章制度，一切使用后果由本人自行承担。")
                            .font(.subheadline)
                            .foregroundColor(Color(hex: 0x3F4756))
                            .fixedSize(horizontal: false, vertical: true)
                        Button(action: {
                            if riskCountdown <= 0 {
                                guideStep = 1
                            }
                        }) {
                            Text(riskCountdown > 0 ? "请仔细阅读 · \(riskCountdown) 秒后可确定" : "我已知晓风险，继续")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(riskCountdown > 0 ? Color(hex: 0xF2F5F8) : Color(hex: 0xEDBA37))
                                .foregroundColor(riskCountdown > 0 ? Color(hex: 0x7A8494) : .white)
                                .cornerRadius(12)
                        }
                        .disabled(riskCountdown > 0)
                    }
                    .padding(20)
                    .background(Color.white)
                    .cornerRadius(20)
                    .shadow(color: Color.black.opacity(0.22), radius: 22, y: 10)
                    .padding(.horizontal, 24)
                    .onAppear {
                        riskCountdown = 3
                        startRiskCountdown()
                    }
                } else {
                    VStack(alignment: .leading, spacing: 12) {
                        Text("安全提示与使用说明")
                            .font(.headline.bold())
                            .foregroundColor(Color(hex: 0x1F242D))
                        Text("1. 本应用仅限学习研究与测试用途，请遵守学校相关规章制度，合理合规使用，因违规使用造成的一切后果由本人自行承担。\n\n2. 隐私说明：本应用不会读取、记录或上传你的校园网账号与密码，网页登录态仅保存在本机浏览器容器内。\n\n3. 点位过滤：每个跑区请至少保留 2 个可用摄像头点位，否则系统会判定不在跑区内。\n\n4. 使用流程：先选好内置操场、配速、距离与点位过滤，点底部「开始乐跑」进入网页后，到第二页地图页点击「开始乐跑」才正式逆时针起跑。")
                            .font(.subheadline)
                            .foregroundColor(Color(hex: 0x3F4756))
                            .fixedSize(horizontal: false, vertical: true)
                        if let repoUrl = URL(string: "https://github.com/laih1/NEU-CampusRun/releases") {
                            Link("开源仓库与更新：github.com/laih1/NEU-CampusRun", destination: repoUrl)
                                .font(.caption.bold())
                                .foregroundColor(Color(hex: 0x0E7490))
                        }
                        Button(action: { guideSeen = true }) {
                            Text("我已知晓，开始使用")
                                .font(.subheadline.bold())
                                .frame(maxWidth: .infinity)
                                .padding(.vertical, 12)
                                .background(Color(hex: 0xEDBA37))
                                .foregroundColor(.white)
                                .cornerRadius(12)
                        }
                    }
                    .padding(20)
                    .background(Color.white)
                    .cornerRadius(20)
                    .shadow(color: Color.black.opacity(0.22), radius: 22, y: 10)
                    .padding(.horizontal, 24)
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
        .fullScreenCover(isPresented: $store.showBrowser) {
            NeuBrowserScreen(store: store)
        }
        .alert("尚未设置操场", isPresented: $showNoSpotAlert) {
            Button("前往地图选点") { showMapPicker = true }
            Button("取消", role: .cancel) {}
        } message: {
            Text("请先在操场位置中添加并选择一个操场，再开始乐跑。")
        }
    }

    private var headerStatusRow: some View {
        HStack {
            Text(store.activeSpot?.name ?? "未设置操场")
                .font(.subheadline.bold())
                .foregroundColor(Color(hex: 0x1F242D))
            Spacer()
            Text(store.isRunning ? (store.isStandby ? "起点待命" : "模拟跑动中") : "iOS 网页注入就绪")
                .font(.caption.bold())
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(store.isRunning ? Color(hex: 0xEDBA37) : Color(hex: 0xE0F9F8))
                .foregroundColor(store.isRunning ? .white : Color(hex: 0x0D7A76))
                .cornerRadius(999)
        }
    }

    private let spotCardHexes: [UInt32] = [0x4AD7D1, 0xEDBA37, 0xFE4A49]

    private var spotCard: some View {
        cardShell(title: "操场位置", subtitle: store.activeSpot?.name ?? "未设置", expanded: $expandSpot) {
            VStack(spacing: 10) {
                ForEach(Array(store.spots.enumerated()), id: \.element.id) { idx, spot in
                    let isSelected = store.activeSpotId == spot.id
                    let cardHex = spotCardHexes[idx % spotCardHexes.count]
                    HStack {
                        Button(action: { store.activeSpotId = spot.id }) {
                            HStack(spacing: 10) {
                                VStack(alignment: .leading, spacing: 3) {
                                    Text(spot.name)
                                        .foregroundColor(.white)
                                        .font(.subheadline.bold())
                                    Text("周长 \(Int(spot.perimeter.rounded()))m · 方向 \(Int(spot.heading.rounded()))°")
                                        .font(.caption)
                                        .foregroundColor(Color.white.opacity(0.88))
                                }
                                Spacer()
                                Image(systemName: isSelected ? "checkmark.circle.fill" : "circle")
                                    .font(.system(size: 20, weight: .semibold))
                                    .foregroundColor(.white)
                            }
                        }
                        if store.spots.count > 1 {
                            Button(action: {
                                store.spots.removeAll { $0.id == spot.id }
                                if store.activeSpotId == spot.id {
                                    store.activeSpotId = store.spots.first?.id ?? ""
                                }
                            }) {
                                Text("删")
                                    .font(.caption.bold())
                                    .foregroundColor(.white)
                                    .padding(.horizontal, 8)
                                    .padding(.vertical, 5)
                                    .background(Color.black.opacity(0.18))
                                    .cornerRadius(7)
                            }
                        }
                    }
                    .padding(.horizontal, 14)
                    .padding(.vertical, 12)
                    .background(Color(hex: cardHex))
                    .cornerRadius(15)
                    .overlay(
                        RoundedRectangle(cornerRadius: 15)
                            .stroke(isSelected ? Color(hex: 0x1F242D) : Color.clear, lineWidth: 2)
                    )
                }

                Button(action: { showMapPicker = true }) {
                    Text("新增操场 · 地图选点")
                        .font(.subheadline.bold())
                        .frame(maxWidth: .infinity)
                        .padding(.vertical, 10)
                        .background(Color(hex: 0xE6FAF9))
                        .foregroundColor(Color(hex: 0x0E7490))
                        .cornerRadius(12)
                }
            }
        }
    }

    private var filterCard: some View {
        cardShell(title: "点位过滤", subtitle: store.rfExclude.isEmpty ? "未屏蔽" : "已屏蔽 \(store.rfExclude.count) 个", expanded: $expandFilter) {
            VStack(alignment: .leading, spacing: 10) {
                ForEach(CameraZone.all) { zone in
                    VStack(alignment: .leading, spacing: 6) {
                        Text("\(zone.name)跑区")
                            .font(.caption.bold())
                            .foregroundColor(Color(hex: 0x7A8494))
                        LazyVGrid(columns: [GridItem(.flexible()), GridItem(.flexible())], spacing: 8) {
                            ForEach(0..<zone.camIds.count, id: \.self) { idx in
                                let cid = zone.camIds[idx]
                                let blocked = store.rfExclude.contains(cid)
                                Button(action: { store.toggleCamera(cid, in: zone) }) {
                                    Text("\(cid)号 \(zone.labels[idx])")
                                        .font(.caption.bold())
                                        .frame(maxWidth: .infinity)
                                        .padding(.vertical, 8)
                                        .background(blocked ? Color(hex: 0xFFE5E5) : Color(hex: 0xF5F7FA))
                                        .foregroundColor(blocked ? Color(hex: 0xFE4A49) : Color(hex: 0x1F242D))
                                        .cornerRadius(9)
                                        .overlay(RoundedRectangle(cornerRadius: 9).stroke(blocked ? Color(hex: 0xFE4A49) : Color(hex: 0xE6EAEF), lineWidth: 1))
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private var runSettingsCard: some View {
        cardShell(title: "跑步设置", subtitle: "\(store.paceMin)'\(String(format: "%02d", store.paceSec))\" · \(String(format: "%.1f", store.distKm)) km", expanded: $expandRun) {
            VStack(alignment: .leading, spacing: 10) {
                HStack(spacing: 8) {
                    pacePreset("慢跑 7'30\"", m: 7, s: 30)
                    pacePreset("正常 6'20\"", m: 6, s: 20)
                    pacePreset("快跑 5'15\"", m: 5, s: 15)
                }

                HStack {
                    Text("配速")
                        .font(.caption)
                        .foregroundColor(Color(hex: 0x7A8494))
                    Stepper("\(store.paceMin) 分", value: $store.paceMin, in: 3...15)
                        .labelsHidden()
                    Text("\(store.paceMin)分")
                        .font(.subheadline.bold())
                        .foregroundColor(Color(hex: 0x1F242D))
                    Stepper("\(store.paceSec) 秒", value: $store.paceSec, in: 0...55, step: 5)
                        .labelsHidden()
                    Text("\(String(format: "%02d", store.paceSec))秒")
                        .font(.subheadline.bold())
                        .foregroundColor(Color(hex: 0x1F242D))
                }

                HStack {
                    Text("目标距离")
                        .font(.caption)
                        .foregroundColor(Color(hex: 0x7A8494))
                    Slider(value: $store.distKm, in: 0.5...10.0, step: 0.1)
                        .accentColor(Color(hex: 0xEDBA37))
                    Text(String(format: "%.1f km", store.distKm))
                        .font(.subheadline.bold())
                        .foregroundColor(Color(hex: 0x1F242D))
                        .frame(width: 58, alignment: .trailing)
                }

                Text("预估用时 \(store.formattedDuration(store.estimatedTotalSeconds)) · 预计 \(store.estimatedFinishClock) 完成")
                    .font(.caption.bold())
                    .foregroundColor(Color(hex: 0xB47B00))
            }
        }
    }

    private var appSettingsCard: some View {
        cardShell(title: "应用设置", subtitle: "自动跳转 · 起跑触发", expanded: $expandApp) {
            VStack(spacing: 10) {
                Toggle("开始乐跑自动跳转网页", isOn: $store.autoJumpWeb)
                    .tint(Color(hex: 0x4AD7D1))
                    .foregroundColor(Color(hex: 0x1F242D))
                    .font(.subheadline)
                Toggle("网页开始乐跑作为起跑触发", isOn: $store.webTriggerStart)
                    .tint(Color(hex: 0x4AD7D1))
                    .foregroundColor(Color(hex: 0x1F242D))
                    .font(.subheadline)
            }
        }
    }

    private var bottomDock: some View {
        VStack(spacing: 8) {
            Button(action: {
                if store.isRunning {
                    store.stopRun(reachedGoal: false, resetProgress: false)
                } else if store.activeSpot == nil {
                    showNoSpotAlert = true
                } else {
                    store.startRun()
                }
            }) {
                Text(store.isRunning ? "停止模拟跑动" : (store.savedDistanceMeters > 0.5 ? "继续乐跑" : "开始乐跑"))
                    .font(.headline)
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 14)
                    .background(store.isRunning ? Color(hex: 0xFE4A49) : Color(hex: 0xEDBA37))
                    .foregroundColor(.white)
                    .cornerRadius(999)
            }

            Button(action: { store.showBrowser = true }) {
                Text("打开东大乐跑网页")
                    .font(.subheadline.bold())
                    .frame(maxWidth: .infinity)
                    .padding(.vertical, 12)
                    .background(Color(hex: 0x4AD7D1))
                    .foregroundColor(.white)
                    .cornerRadius(999)
            }
        }
        .padding(.horizontal, 14)
        .padding(.top, 10)
        .padding(.bottom, 12)
        .background(Color.white)
        .overlay(Rectangle().fill(Color(hex: 0xE6EAEF)).frame(height: 1), alignment: .top)
    }

    private func startRiskCountdown() {
        DispatchQueue.main.asyncAfter(deadline: .now() + 1) {
            if !guideSeen && guideStep == 0 && riskCountdown > 0 {
                riskCountdown -= 1
                if riskCountdown > 0 {
                    startRiskCountdown()
                }
            }
        }
    }

    private func pacePreset(_ title: String, m: Int, s: Int) -> some View {
        Button(action: {
            store.paceMin = m
            store.paceSec = s
        }) {
            Text(title)
                .font(.caption.bold())
                .frame(maxWidth: .infinity)
                .padding(.vertical, 8)
                .background(Color(hex: 0xF2F5F8))
                .foregroundColor(Color(hex: 0x1F242D))
                .cornerRadius(9)
        }
    }

    private func cardShell<Content: View>(title: String, subtitle: String, expanded: Binding<Bool>, @ViewBuilder content: () -> Content) -> some View {
        VStack(spacing: 0) {
            Button(action: { withAnimation(.easeInOut(duration: 0.2)) { expanded.wrappedValue.toggle() } }) {
                HStack {
                    Text(title)
                        .font(.subheadline.bold())
                        .foregroundColor(Color(hex: 0x1F242D))
                    Spacer()
                    Text(subtitle)
                        .font(.caption)
                        .foregroundColor(Color(hex: 0x7A8494))
                    Image(systemName: expanded.wrappedValue ? "chevron.up" : "chevron.down")
                        .font(.caption)
                        .foregroundColor(Color(hex: 0x7A8494))
                }
                .padding(14)
            }
            if expanded.wrappedValue {
                Divider().background(Color(hex: 0xEDF0F3))
                content()
                    .padding(14)
            }
        }
        .background(Color.white)
        .cornerRadius(18)
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color(hex: 0xE6EAEF), lineWidth: 1.5))
    }
}

struct TrackPreviewCard: View {
    @ObservedObject var store: RunStore

    var body: some View {
        VStack(spacing: 8) {
            Canvas { ctx, size in
                let w = size.width
                let h = size.height
                let r = min(h * 0.34, w * 0.18)
                let rect = CGRect(x: w * 0.16, y: h * 0.5 - r, width: w * 0.68, height: r * 2)
                let path = Path(roundedRect: rect, cornerRadius: r)
                ctx.stroke(path, with: .color(Color(hex: 0xF5E6B8)), lineWidth: 10)
                ctx.stroke(path, with: .color(Color(hex: 0xEDBA37)), lineWidth: 3)
            }
            .frame(height: 110)

            HStack {
                Text(String(format: "已跑 %.2f km", store.distanceMeters / 1000.0))
                    .font(.caption.bold())
                    .foregroundColor(Color(hex: 0x9A7209))
                Spacer()
                Text("目标 \(String(format: "%.1f", store.distKm)) km")
                    .font(.caption)
                    .foregroundColor(Color(hex: 0x7A8494))
            }
            .padding(.horizontal, 6)
        }
        .padding(12)
        .background(Color(hex: 0xFFFDF7))
        .cornerRadius(18)
        .overlay(RoundedRectangle(cornerRadius: 18).stroke(Color(hex: 0xF2E7CA), lineWidth: 1.5))
    }
}
