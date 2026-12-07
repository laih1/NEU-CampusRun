import SwiftUI
import WebKit

struct NeuBrowserScreen: View {
    @ObservedObject var store: RunStore
    @Environment(\.dismiss) private var dismiss

    @State private var webViewRef: WKWebView? = nil
    @State private var showPortalMenu = false
    @State private var floatExpanded = false
    @State private var floatOffset = CGSize.zero
    @State private var showNetworkChoice = true
    @State private var showCheckInConfirm = false
    @State private var showNoUrlNotice = false
    @State private var noticeIsCampus = false
    @State private var noticeCountdown = 3

    private let urlWebVpn = "https://webvpn.neu.edu.cn/"
    private let urlDirect = "https://portal.neu.edu.cn"

    var body: some View {
        ZStack {
            VStack(spacing: 0) {
                topBar
                NeuWebViewRepresentable(store: store, webViewRef: $webViewRef)
            }
            .background(Color.white)

            // 悬浮面板展开时点空白区域自动收起
            if floatExpanded {
                Color.black.opacity(0.001)
                    .ignoresSafeArea()
                    .onTapGesture {
                        withAnimation(.spring(response: 0.25)) {
                            floatExpanded = false
                        }
                    }
            }

            // 悬浮控制球
            VStack {
                Spacer()
                HStack {
                    Spacer()
                    floatingControl
                        .offset(floatOffset)
                        .gesture(
                            DragGesture()
                                .onChanged { value in
                                    floatOffset = value.translation
                                }
                        )
                        .padding(.trailing, 14)
                        .padding(.bottom, 24)
                }
            }

            // 标红 3 秒不可取消提醒弹窗：提示用户手动进入校园乐跑网址
            if showNoUrlNotice {
                Color.black.opacity(0.56)
                    .ignoresSafeArea()
                VStack(alignment: .leading, spacing: 12) {
                    Text(noticeIsCampus ? "校园网进入提示 · 请手动打开乐跑" : "校外网进入提示 · 请手动打开乐跑")
                        .font(.headline.bold())
                        .foregroundColor(Color(hex: 0xFE4A49))
                    Text(noticeIsCampus
                         ? "1. 请先登录东北大学一号通门户。\n\n2. 登录进入主页后，直接在页面顶部搜索框输入「校园乐跑」，在搜索结果中点击打开校园乐跑网页。\n\n3. 软件不会自动帮您点击跳转，进入校园乐跑页面后系统会自动接管定位与点位过滤。"
                         : "1. 请先登录东北大学 WebVPN 门户。\n\n2. 登录后在资源列表中找到并点击进入「一号通门户」。\n\n3. 进入一号通主页后，在页面顶部搜索框输入「校园乐跑」，点击打开校园乐跑网页即可，进入后系统会自动接管定位与点位过滤。")
                        .font(.subheadline)
                        .foregroundColor(Color(hex: 0xFE4A49))
                        .fixedSize(horizontal: false, vertical: true)
                    Button(action: {
                        if noticeCountdown <= 0 {
                            showNoUrlNotice = false
                        }
                    }) {
                        Text(noticeCountdown > 0 ? "请仔细阅读 · \(noticeCountdown) 秒后可确定" : "我知道了")
                            .font(.subheadline.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(noticeCountdown > 0 ? Color(hex: 0xF2F5F8) : Color(hex: 0xEDBA37))
                            .foregroundColor(noticeCountdown > 0 ? Color(hex: 0x7A8494) : .white)
                            .cornerRadius(12)
                    }
                    .disabled(noticeCountdown > 0)
                }
                .padding(18)
                .background(Color.white)
                .cornerRadius(18)
                .shadow(color: Color.black.opacity(0.2), radius: 20, y: 8)
                .padding(.horizontal, 24)
            }
            // 进入网页先询问当前是否使用校园网，直接打开对应入口
            if showNetworkChoice {
                Color.black.opacity(0.52)
                    .ignoresSafeArea()
                VStack(alignment: .leading, spacing: 12) {
                    Text("选择当前网络环境")
                        .font(.headline.bold())
                        .foregroundColor(Color(hex: 0x1F242D))
                    Text("请选择你当前是否连接校园网，应用将直接打开对应入口。首次进入门户登录后，点击一号通内校园乐跑即可。")
                        .font(.subheadline)
                        .foregroundColor(Color(hex: 0x3F4756))
                        .fixedSize(horizontal: false, vertical: true)
                    Button(action: {
                        showNetworkChoice = false
                        let savedVpn = !store.lastNeuRunUrlWebVpn.isEmpty
                            ? store.lastNeuRunUrlWebVpn
                            : (store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
                        if !savedVpn.isEmpty {
                            store.showToast("正在自动进入校园乐跑")
                            loadUrl(savedVpn)
                        } else {
                            loadUrl(urlWebVpn)
                            noticeIsCampus = false
                            showNoUrlNotice = true
                            noticeCountdown = 3
                            startNoticeCountdown()
                        }
                    }) {
                        Text("校外网 · WebVPN · 推荐")
                            .font(.subheadline.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(Color(hex: 0xEDBA37))
                            .foregroundColor(.white)
                            .cornerRadius(12)
                    }
                    Button(action: {
                        showNetworkChoice = false
                        let savedCampus = !store.lastNeuRunUrlCampus.isEmpty
                            ? store.lastNeuRunUrlCampus
                            : (!store.lastNeuRunUrl.isEmpty && !store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
                        if !savedCampus.isEmpty {
                            store.showToast("正在自动进入校园乐跑")
                            loadUrl(savedCampus)
                        } else {
                            loadUrl(urlDirect)
                            noticeIsCampus = true
                            showNoUrlNotice = true
                            noticeCountdown = 3
                            startNoticeCountdown()
                        }
                    }) {
                        Text("校园网 · 一号通")
                            .font(.subheadline.bold())
                            .frame(maxWidth: .infinity)
                            .padding(.vertical, 12)
                            .background(Color(hex: 0x4AD7D1))
                            .foregroundColor(.white)
                            .cornerRadius(12)
                    }
                }
                .padding(20)
                .background(Color.white)
                .cornerRadius(20)
                .shadow(color: Color.black.opacity(0.2), radius: 22, y: 10)
                .padding(.horizontal, 24)
            }
        }
        .onAppear {
            showNetworkChoice = true
        }
        .alert("扫脸打卡提示", isPresented: $showCheckInConfirm) {
            Button("取消", role: .cancel) {}
            Button("开启") {
                store.startCheckIn()
            }
        } message: {
            Text("请确保自己在操场内，开启后将临时切换为真实定位用于扫脸打卡，打卡完成后请点击结束打卡继续跑动。")
        }
    }

    private var topBar: some View {
        HStack(spacing: 12) {
            Button(action: { dismiss() }) {
                Text("返回首页")
                    .font(.subheadline.bold())
                    .foregroundColor(Color(hex: 0x0E7490))
            }
            Button(action: { webViewRef?.goBack() }) {
                Image(systemName: "arrow.left")
                    .foregroundColor(Color(hex: 0x1F242D))
            }
            Button(action: { webViewRef?.reload() }) {
                Image(systemName: "arrow.clockwise")
                    .foregroundColor(Color(hex: 0x1F242D))
            }
            Menu {
                Button("WebVPN 入口") { loadUrl(urlWebVpn) }
                Button("校园网直连入口") { loadUrl(urlDirect) }
                if !store.lastNeuRunUrl.isEmpty {
                    Button("上次乐跑页面") { loadUrl(store.lastNeuRunUrl) }
                }
            } label: {
                Text("入口 ▾")
                    .font(.subheadline)
                    .foregroundColor(Color(hex: 0x7A8494))
            }

            Spacer()

            Text(statusText)
                .font(.caption.bold())
                .padding(.horizontal, 10)
                .padding(.vertical, 5)
                .background(statusBg)
                .foregroundColor(statusFg)
                .cornerRadius(999)
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(Color.white)
        .overlay(Rectangle().frame(height: 1).foregroundColor(Color(hex: 0xEDF0F3)), alignment: .bottom)
    }

    private var floatingControl: some View {
        VStack(alignment: .trailing, spacing: 8) {
            if floatExpanded {
                VStack(spacing: 8) {
                    Button(action: {
                        if store.isRunning {
                            if store.isStandby {
                                store.beginMove()
                            } else {
                                store.pauseRun()
                            }
                        } else {
                            store.startRun()
                        }
                    }) {
                        Text(!store.isRunning
                             ? (store.savedDistanceMeters > 0.5 ? "继续乐跑" : "开始乐跑")
                             : (store.isStandby ? (store.distanceMeters > 0.5 ? "继续跑动" : "立即起跑") : "暂停模拟"))
                            .font(.caption.bold())
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(store.isRunning && !store.isStandby ? Color(hex: 0xFE4A49) : Color(hex: 0xEDBA37))
                            .foregroundColor(.white)
                            .cornerRadius(12)
                    }
                    Button(action: {
                        store.addDistance(meters: 500)
                        if store.isGoalReached {
                            store.isGoalReached = false
                            store.isStandby = false
                        }
                    }) {
                        Text("+500m")
                            .font(.caption.bold())
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(Color.white.opacity(0.95))
                            .foregroundColor(Color(hex: 0x0E7490))
                            .cornerRadius(12)
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(hex: 0x4AD7D1), lineWidth: 1))
                    }
                    Button(action: {
                        if store.isCheckIn {
                            store.endCheckIn()
                        } else if !store.isRunning {
                            store.showToast("请先开始乐跑后再使用扫脸打卡")
                        } else {
                            showCheckInConfirm = true
                        }
                    }) {
                        Text(store.isCheckIn ? "结束打卡" : "扫脸打卡")
                            .font(.caption.bold())
                            .padding(.horizontal, 12)
                            .padding(.vertical, 8)
                            .background(store.isCheckIn ? Color(hex: 0xFE4A49) : Color(hex: 0xE6FAF9))
                            .foregroundColor(store.isCheckIn ? .white : Color(hex: 0x0E7490))
                            .cornerRadius(12)
                            .overlay(RoundedRectangle(cornerRadius: 12).stroke(store.isCheckIn ? Color(hex: 0xFE4A49) : Color(hex: 0x4AD7D1), lineWidth: 1))
                    }
                    if store.isRunning {
                        Button(action: {
                            store.stopRun(reachedGoal: false, resetProgress: true)
                            withAnimation(.spring(response: 0.25)) { floatExpanded = false }
                        }) {
                            Text("停止模拟")
                                .font(.caption.bold())
                                .padding(.horizontal, 12)
                                .padding(.vertical, 8)
                                .background(Color.white.opacity(0.95))
                                .foregroundColor(Color(hex: 0xFE4A49))
                                .cornerRadius(12)
                                .overlay(RoundedRectangle(cornerRadius: 12).stroke(Color(hex: 0xFFE5E5), lineWidth: 1))
                        }
                    }
                }
            }

            Button(action: { withAnimation(.spring(response: 0.25)) { floatExpanded.toggle() } }) {
                ZStack {
                    Circle()
                        .fill(LinearGradient(colors: [Color(hex: 0xEDBA37), Color(hex: 0x4AD7D1)], startPoint: .topLeading, endPoint: .bottomTrailing))
                        .frame(width: 50, height: 50)
                        .shadow(color: Color(hex: 0xEDBA37).opacity(0.45), radius: 8, y: 4)
                    Image(systemName: floatExpanded ? "xmark" : "slider.horizontal.3")
                        .font(.system(size: 20, weight: .bold))
                        .foregroundColor(.white)
                }
            }
        }
    }

    private var statusText: String {
        if !store.isRunning { return "未启动" }
        if store.isCheckIn { return "● 打卡中" }
        if store.isGoalReached { return "● 已达标" }
        if store.isStandby { return store.distanceMeters > 0.5 ? String(format: "● 暂停 %.2f", store.distanceMeters / 1000.0) : "● 待命" }
        return String(format: "● %.2f km", store.distanceMeters / 1000.0)
    }

    private var statusBg: Color {
        if !store.isRunning { return Color(hex: 0xF2F5F8) }
        if store.isCheckIn { return Color(hex: 0xFFE5E5) }
        if store.isStandby && !store.isGoalReached { return Color(hex: 0xE6FAF9) }
        return Color(hex: 0xFFF5D6)
    }

    private var statusFg: Color {
        if !store.isRunning { return Color(hex: 0x7A8494) }
        if store.isCheckIn { return Color(hex: 0xFE4A49) }
        if store.isStandby && !store.isGoalReached { return Color(hex: 0x0E7490) }
        return Color(hex: 0xB47B00)
    }

    private func loadUrl(_ str: String) {
        if let u = URL(string: str) {
            webViewRef?.load(URLRequest(url: u))
        }
    }

    private func startNoticeCountdown() {
        Timer.scheduledTimer(withTimeInterval: 1.0, repeats: true) { t in
            if noticeCountdown > 0 {
                noticeCountdown -= 1
            } else {
                t.invalidate()
            }
        }
    }
}

struct NeuWebViewRepresentable: UIViewRepresentable {
    @ObservedObject var store: RunStore
    @Binding var webViewRef: WKWebView?

    func makeCoordinator() -> Coordinator {
        Coordinator(store: store)
    }

    func makeUIView(context: Context) -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        let ucc = WKUserContentController()
        ucc.add(context.coordinator, name: "crBridge")

        let safeIds = store.rfExclude
            .filter { $0.allSatisfy { $0.isNumber } && !$0.isEmpty }
            .sorted()
        let excludeCsv = safeIds.isEmpty ? "0" : safeIds.joined(separator: ",")
        let bootstrapJS = Self.makeBootstrapScript(excludeCsv: excludeCsv)
        ucc.addUserScript(WKUserScript(source: bootstrapJS, injectionTime: .atDocumentStart, forMainFrameOnly: false))
        cfg.userContentController = ucc

        let web = WKWebView(frame: .zero, configuration: cfg)
        web.navigationDelegate = context.coordinator
        web.allowsBackForwardNavigationGestures = true
        web.isOpaque = false
        web.backgroundColor = UIColor.white
        DispatchQueue.main.async { self.webViewRef = web }
        return web
    }

    func updateUIView(_ web: WKWebView, context: Context) {
        let js = String(
            format: "window.__CR_PUSH__&&window.__CR_PUSH__(%@,%.7f,%.7f,%.2f,%.2f,%@,%@);",
            store.isRunning ? "true" : "false",
            store.currentLat,
            store.currentLng,
            store.currentHeading,
            store.currentSpeed,
            store.isStandby ? "true" : "false",
            store.isCheckIn ? "true" : "false"
        )
        web.evaluateJavaScript(js, completionHandler: nil)
    }

    static func isTrustedNeuHost(_ url: URL?) -> Bool {
        guard let url = url,
              url.scheme?.lowercased() == "https",
              let host = url.host?.lowercased() else { return false }
        return host == "neu.edu.cn" || host.hasSuffix(".neu.edu.cn")
    }

    final class Coordinator: NSObject, WKNavigationDelegate, WKScriptMessageHandler {
        let store: RunStore
        init(store: RunStore) { self.store = store }

        func webView(_ webView: WKWebView,
                     decidePolicyFor navigationAction: WKNavigationAction,
                     decisionHandler: @escaping (WKNavigationActionPolicy) -> Void) {
            guard let scheme = navigationAction.request.url?.scheme?.lowercased(),
                  scheme == "https" else {
                decisionHandler(.cancel)
                return
            }
            decisionHandler(.allow)
        }

        private func targetZoneKeyword() -> String {
            guard let sp = store.activeSpot else { return "" }
            if sp.name.contains("浑南") { return "浑南" }
            if sp.name.contains("五五") { return "五五" }
            if sp.name.contains("五四") { return "五四" }
            let dHn = pow(sp.lat - 41.651436, 2) + pow(sp.lng - 123.413828, 2)
            let d55 = pow(sp.lat - 41.762865, 2) + pow(sp.lng - 123.408033, 2)
            let d54 = pow(sp.lat - 41.765308, 2) + pow(sp.lng - 123.417269, 2)
            let best = min(dHn, min(d55, d54))
            if best > 0.001 { return "" }
            if best == dHn { return "浑南" }
            if best == d55 { return "五五" }
            return "五四"
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard let u = webView.url, NeuWebViewRepresentable.isTrustedNeuHost(u) else { return }
            let url = u.absoluteString
            if url.contains("bdlp_h5_fitness_test") || url.contains("tybzhtypt.neu.edu.cn") {
                DispatchQueue.main.async {
                    self.store.lastNeuRunUrl = url
                    if url.lowercased().contains("webvpn.neu.edu.cn") {
                        self.store.lastNeuRunUrlWebVpn = url
                    } else {
                        self.store.lastNeuRunUrlCampus = url
                    }
                }
                let kw = targetZoneKeyword()
                if !kw.isEmpty {
                    let syncJs = """
                    (function(kw){
                      if(!kw||window.__CR_ZONE_DONE__===kw) return;
                      function isVis(el){if(!el||!el.getBoundingClientRect)return false;var r=el.getBoundingClientRect();return r.width>=8&&r.height>=8;}
                      function tap(el){if(!el)return;try{el.dispatchEvent(new MouseEvent('click',{bubbles:true,cancelable:true,view:window}));}catch(e){}try{el.click();}catch(e){}}
                      var tries=0;
                      function run(){
                        if(window.__CR_ZONE_DONE__===kw) return;
                        tries++;
                        var bt=(document.body&&document.body.innerText)||'';
                        if(bt.indexOf('平均配速')>=0&&(bt.indexOf('公里数')>=0||bt.indexOf('累计里程')>=0)) return;
                        var lbl=null, lLen=999, els=document.querySelectorAll('div,li,a,section,p,span');
                        for(var i=0;i<els.length;i++){
                          var el=els[i]; if(!isVis(el)) continue;
                          var tx=(el.innerText||'').replace(/\\s+/g,'');
                          if(tx.indexOf('当前跑区')>=0&&tx.length<lLen){lbl=el;lLen=tx.length;}
                        }
                        if(!lbl){if(tries<20)setTimeout(run,600);return;}
                        var row=lbl;
                        for(var up=0;up<4&&row.parentElement;up++){
                          var ct0=(row.innerText||'').replace(/\\s+/g,'');
                          if(ct0.length>6&&ct0.length<48) break;
                          var pt0=(row.parentElement.innerText||'').replace(/\\s+/g,'');
                          if(pt0.length>=48) break;
                          row=row.parentElement;
                        }
                        var rtx=(row.innerText||'').replace(/\\s+/g,'');
                        if(rtx.indexOf(kw)>=0){window.__CR_ZONE_DONE__=kw;return;}
                        window.__CR_ZONE_DONE__=kw;
                        tap(row); if(row!==lbl) tap(lbl);
                        var pTries=0;
                        function pick(){
                          pTries++;
                          var best=null, bestLen=999, list=document.querySelectorAll('div,li,span,button,p,label,a');
                          for(var j=0;j<list.length;j++){
                            var c=list[j]; if(!isVis(c)) continue;
                            if(row.contains&&row.contains(c)) continue;
                            var ct=(c.innerText||'').replace(/\\s+/g,'');
                            if(!ct||ct.length>26||ct.indexOf('当前跑区')>=0) continue;
                            if(ct.indexOf(kw)>=0&&ct.length<=bestLen){best=c;bestLen=ct.length;}
                          }
                          if(best){
                            tap(best); if(best.parentElement) tap(best.parentElement);
                            var doOk=function(){
                              var bs=document.querySelectorAll('button,div,span,a');
                              for(var k=0;k<bs.length;k++){
                                var b=bs[k]; if(!isVis(b)) continue;
                                var bt2=(b.innerText||'').replace(/\\s+/g,'');
                                if(bt2==='确定'||bt2==='确认'||bt2==='完成'||bt2==='保存'){tap(b);return true;}
                              }
                              return false;
                            };
                            setTimeout(function(){if(!doOk())setTimeout(doOk,350);},250);
                            return;
                          }
                          if(pTries<14) setTimeout(pick,280);
                        }
                        setTimeout(pick,320);
                      }
                      setTimeout(run,650);
                    })('\(kw)');
                    """
                    webView.evaluateJavaScript(syncJs, completionHandler: nil)
                }
            } else if url.lowercased().contains("webvpn.neu.edu.cn") {
                // 校园网环境下打开 WebVPN 会提示无需使用 WebVPN，自动切到校园网一号通门户
                let js = "(function(){var t=(document.body&&document.body.innerText)||'';if(t.indexOf('无需使用WebVPN')>=0||t.indexOf('仅用于我校师生在校外登录')>=0){location.replace('https://portal.neu.edu.cn');return true;}return false;})();"
                webView.evaluateJavaScript(js) { res, _ in
                    if let redirected = res as? Bool, redirected {
                        DispatchQueue.main.async {
                            self.store.showToast("检测到校园网 · 已自动切换一号通门户")
                        }
                    }
                }
            }
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "crBridge",
                  NeuWebViewRepresentable.isTrustedNeuHost(message.frameInfo.request.url),
                  let cmd = message.body as? String else { return }
            DispatchQueue.main.async {
                if cmd.hasPrefix("realLoc:") {
                    let parts = cmd.dropFirst(8).split(separator: ",")
                    if parts.count == 2, let lat = Double(parts[0]), let lng = Double(parts[1]) {
                        self.store.recordRealLocation(lat: lat, lng: lng)
                    }
                } else if cmd == "beginMove" && self.store.webTriggerStart {
                    self.store.beginMove()
                } else if cmd == "pauseRun" && self.store.webTriggerStart {
                    self.store.pauseRun()
                } else if cmd == "stopRun" && self.store.webTriggerStart {
                    self.store.pauseRun()
                    self.store.showToast("已锁定在结束位置 · 手动点停止模拟才释放定位")
                }
            }
        }
    }

    private static func makeBootstrapScript(excludeCsv: String) -> String {
        return """
        (function(){
          if(window.__CR_NATIVE_HOOK__) return;
          window.__CR_NATIVE_HOOK__ = 1;
          var st = { running:false, lat:41.65245, lng:123.42655, heading:0, speed:0, standby:false };
          var watchers = {}, nextId = 1000;
          function mkPos(){
            return {
              coords:{
                latitude:st.lat, longitude:st.lng, altitude:42.0,
                accuracy:st.standby?3.2:(3.5+Math.random()*2.5),
                altitudeAccuracy:4.0, heading:st.heading, speed:st.standby?0:st.speed
              },
              timestamp:Date.now()
            };
          }
          var realWatchId = null;
          window.__CR_PUSH__ = function(running, lat, lng, heading, speed, standby, checkIn){
            var prevCheckIn = !!st.checkIn;
            st.running=running; st.lat=lat; st.lng=lng; st.heading=heading; st.speed=speed; st.standby=standby; st.checkIn=!!checkIn;
            if(st.checkIn && !prevCheckIn && g){
              var onReal = function(p){
                if(!st.checkIn || !p || !p.coords) return;
                try{ window.webkit.messageHandlers.crBridge.postMessage('realLoc:' + p.coords.latitude + ',' + p.coords.longitude); }catch(e){}
                Object.keys(watchers).forEach(function(k){ try{ watchers[k] && watchers[k](p); }catch(e){} });
              };
              try{ oGet(onReal, function(){}, {enableHighAccuracy:true, timeout:5000}); }catch(e){}
              try{ realWatchId = oWatch(onReal, function(){}, {enableHighAccuracy:true}); }catch(e){}
              return;
            }
            if(!st.checkIn && prevCheckIn && realWatchId != null && g){
              try{ oClear(realWatchId); }catch(e){}
              realWatchId = null;
            }
            if(!running || st.checkIn) return;
            var pos = mkPos();
            Object.keys(watchers).forEach(function(k){
              try{ watchers[k] && watchers[k](pos); }catch(e){}
            });
          };
          var g = navigator.geolocation;
          if(g){
            var oGet = g.getCurrentPosition.bind(g);
            var oWatch = g.watchPosition.bind(g);
            var oClear = g.clearWatch.bind(g);
            g.getCurrentPosition = function(ok, err, opt){
              if(st.running && !st.checkIn){ setTimeout(function(){ ok && ok(mkPos()); }, 20); return; }
              return oGet(ok, err, opt);
            };
            g.watchPosition = function(ok, err, opt){
              var id = nextId++;
              watchers[id] = ok;
              if(st.running && !st.checkIn){ setTimeout(function(){ ok && ok(mkPos()); }, 20); return id; }
              return oWatch(function(p){ if(!st.running || st.checkIn) ok && ok(p); }, err, opt);
            };
            g.clearWatch = function(id){
              if(watchers[id]){ delete watchers[id]; return; }
              return oClear(id);
            };
          }
          try {
            localStorage.setItem('runfilter.exclude', '\(excludeCsv)');
            localStorage.setItem('runfilter.off', '0');
          } catch(e){}
          var EX = '\(excludeCsv)' === '0' ? [] : '\(excludeCsv)'.split(',');
          if(EX.length){
            var JP = JSON.parse;
            function deep(o, d){
              if(!o || typeof o !== 'object' || d > 7) return o;
              if(Array.isArray(o)){
                for(var i=o.length-1;i>=0;i--){
                  var it = o[i];
                  if(it && it.vena_point_id != null && EX.indexOf(String(Number(it.vena_point_id))) >= 0){
                    o.splice(i, 1); continue;
                  }
                  deep(it, d+1);
                }
                return o;
              }
              for(var k in o){
                if(k==='__ob__') continue;
                try{ if(o[k] && typeof o[k]==='object') deep(o[k], d+1); }catch(e){}
              }
              return o;
            }
            JSON.parse = function(t, r){
              var res = JP.apply(this, arguments);
              if(!r && typeof t === 'string' && t.indexOf('vena_point_id') >= 0){
                try{ deep(res, 0); }catch(e){}
              }
              return res;
            };
          }
          document.addEventListener('click', function(ev){
            var bodyTxt = (document.body && document.body.innerText) || '';
            var isPage2 = (bodyTxt.indexOf('平均配速')>=0 && (bodyTxt.indexOf('公里数')>=0 || bodyTxt.indexOf('用时')>=0)) || bodyTxt.indexOf('定向打卡')>=0 || !!document.querySelector('.amap-container,.amap-maps');
            if(!isPage2) return;
            var el = ev.target;
            for(var i=0;i<4&&el;i++,el=el.parentElement){
              var txt = (el.innerText || el.textContent || '').replace(/\\s+/g,'');
              if(!txt || txt.length > 16) continue;
              if(txt.indexOf('开始乐跑')>=0 || txt.indexOf('开始跑步')>=0 || txt==='继续' || txt.indexOf('继续跑步')>=0 || txt.indexOf('继续乐跑')>=0){
                try{ window.webkit.messageHandlers.crBridge.postMessage('beginMove'); }catch(e){}
                return;
              }
              if(txt==='暂停' || txt.indexOf('暂停跑步')>=0 || txt.indexOf('暂停乐跑')>=0){
                try{ window.webkit.messageHandlers.crBridge.postMessage('pauseRun'); }catch(e){}
                return;
              }
              if(txt.indexOf('结束跑步')>=0 || txt.indexOf('结束乐跑')>=0){
                try{ window.webkit.messageHandlers.crBridge.postMessage('stopRun'); }catch(e){}
                return;
              }
            }
          }, true);
        })();
        """
    }
}
