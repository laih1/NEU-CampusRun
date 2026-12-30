import SwiftUI
import WebKit

struct NeuBrowserScreen: View {
    @ObservedObject var store: RunStore
    @Environment(\.dismiss) private var dismiss

    @State private var webViewRef: WKWebView? = nil
    @State private var webCanGoBack = false
    @State private var webProgress: Double = 0
    @State private var showPortalMenu = false
    @State private var floatExpanded = false
    @State private var floatBaseOffset = CGSize.zero
    @GestureState private var floatDragOffset = CGSize.zero
    @State private var showCheckInConfirm = false
    @State private var showNoUrlBanner = false
    @State private var noticeIsCampus = false

    private let urlWebVpn = "https://webvpn.neu.edu.cn/"
    private let urlDirect = "https://portal.neu.edu.cn"

    var body: some View {
        GeometryReader { geo in
            ZStack {
                VStack(spacing: 0) {
                    topBar

                    if webProgress > 0.01 && webProgress < 0.99 {
                        GeometryReader { pGeo in
                            Rectangle()
                                .fill(TrackClay.primary)
                                .frame(width: pGeo.size.width * CGFloat(webProgress), height: 2)
                        }
                        .frame(height: 2)
                    }

                    if showNoUrlBanner {
                        HStack(spacing: 8) {
                            Text(noticeIsCampus
                                 ? "首次校园网进入：登录一号通后在顶部搜索「校园乐跑」打开，之后会自动记住网址。"
                                 : "首次校外进入：登录 WebVPN → 进入「一号通门户」→ 顶部搜索「校园乐跑」打开，之后会自动记住网址。")
                                .font(.caption)
                                .foregroundColor(TrackClay.primaryDeep)
                                .fixedSize(horizontal: false, vertical: true)
                            Spacer(minLength: 4)
                            Button("知道了") {
                                withAnimation(.easeOut(duration: 0.2)) { showNoUrlBanner = false }
                            }
                            .font(.caption.bold())
                            .padding(.horizontal, 10)
                            .padding(.vertical, 5)
                            .background(TrackClay.primary)
                            .foregroundColor(.white)
                            .cornerRadius(999)
                        }
                        .padding(.horizontal, 12)
                        .padding(.vertical, 8)
                        .background(TrackClay.primaryTint)
                    }

                    NeuWebViewRepresentable(
                        store: store,
                        webViewRef: $webViewRef,
                        canGoBack: $webCanGoBack,
                        estimatedProgress: $webProgress,
                        showNoUrlBanner: $showNoUrlBanner
                    )
                }
                .background(TrackClay.surface)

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

                // 悬浮控制球（支持持久化拖拽与安全边界钳制）
                VStack {
                    Spacer()
                    HStack {
                        Spacer()
                        floatingControl
                            .offset(clampedOffset(
                                CGSize(
                                    width: floatBaseOffset.width + floatDragOffset.width,
                                    height: floatBaseOffset.height + floatDragOffset.height
                                ),
                                in: geo.size
                            ))
                            .gesture(
                                DragGesture()
                                    .updating($floatDragOffset) { value, state, _ in
                                        state = value.translation
                                    }
                                    .onEnded { value in
                                        let next = CGSize(
                                            width: floatBaseOffset.width + value.translation.width,
                                            height: floatBaseOffset.height + value.translation.height
                                        )
                                        floatBaseOffset = clampedOffset(next, in: geo.size)
                                    }
                            )
                            .padding(.trailing, 14)
                            .padding(.bottom, 24)
                    }
                }
            }
        }
        .onAppear {
            let preferCampus = store.lastRouteCampus
            let savedCampus = !store.lastNeuRunUrlCampus.isEmpty
                ? store.lastNeuRunUrlCampus
                : (!store.lastNeuRunUrl.isEmpty && !store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
            let savedVpn = !store.lastNeuRunUrlWebVpn.isEmpty
                ? store.lastNeuRunUrlWebVpn
                : (store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
            let target = preferCampus ? savedCampus : savedVpn
            if !target.isEmpty {
                loadUrl(target)
            } else {
                loadUrl(preferCampus ? urlDirect : urlWebVpn)
                noticeIsCampus = preferCampus
                showNoUrlBanner = true
            }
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

    private func clampedOffset(_ raw: CGSize, in size: CGSize) -> CGSize {
        let minX = -(size.width - 78)
        let maxX: CGFloat = 0
        let minY = -(size.height - 150)
        let maxY: CGFloat = 0
        return CGSize(
            width: min(maxX, max(minX, raw.width)),
            height: min(maxY, max(minY, raw.height))
        )
    }

    private var topBar: some View {
        HStack(spacing: 12) {
            Button(action: { dismiss() }) {
                Text("‹ 首页")
                    .font(.subheadline.bold())
                    .foregroundColor(TrackClay.primary)
            }
            .accessibilityLabel("返回首页")

            Button(action: { webViewRef?.goBack() }) {
                Image(systemName: "arrow.left")
                    .foregroundColor(webCanGoBack ? TrackClay.ink : TrackClay.border)
            }
            .disabled(!webCanGoBack)
            .accessibilityLabel("网页后退")

            Button(action: { webViewRef?.reload() }) {
                Image(systemName: "arrow.clockwise")
                    .foregroundColor(TrackClay.ink)
            }
            .accessibilityLabel("刷新网页")

            Menu {
                if !store.lastNeuRunUrl.isEmpty {
                    Button("直达上次乐跑页") { loadUrl(store.lastNeuRunUrl) }
                }
                Button("校外 WebVPN 入口") {
                    store.lastRouteCampus = false
                    loadUrl(urlWebVpn)
                }
                Button("校园网一号通入口") {
                    store.lastRouteCampus = true
                    loadUrl(urlDirect)
                }
            } label: {
                Text("入口 ▾")
                    .font(.subheadline)
                    .foregroundColor(TrackClay.sub)
            }
            .accessibilityLabel("切换东大乐跑入口")

            Spacer()

            Button(action: {
                withAnimation(.spring(response: 0.25)) { floatExpanded.toggle() }
            }) {
                Text(statusText)
                    .font(.caption.bold())
                    .padding(.horizontal, 10)
                    .padding(.vertical, 5)
                    .background(statusBg)
                    .foregroundColor(statusFg)
                    .cornerRadius(999)
            }
            .accessibilityLabel("运行状态，点击展开或收起悬浮控制")
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 10)
        .background(TrackClay.surface)
        .overlay(Rectangle().frame(height: 1).foregroundColor(TrackClay.div), alignment: .bottom)
    }

    private var floatingControl: some View {
        VStack(alignment: .trailing, spacing: 8) {
            if floatExpanded {
                VStack(spacing: 7) {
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
                            .frame(width: 112)
                            .padding(.vertical, 9)
                            .background(store.isRunning && !store.isStandby ? TrackClay.danger : TrackClay.primary)
                            .foregroundColor(.white)
                            .cornerRadius(10)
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
                            .frame(width: 112)
                            .padding(.vertical, 8)
                            .background(TrackClay.primaryTint)
                            .foregroundColor(TrackClay.primaryDeep)
                            .cornerRadius(10)
                            .overlay(RoundedRectangle(cornerRadius: 10).stroke(TrackClay.primaryBorder, lineWidth: 1))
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
                            .frame(width: 112)
                            .padding(.vertical, 8)
                            .background(store.isCheckIn ? TrackClay.danger : TrackClay.successTint)
                            .foregroundColor(store.isCheckIn ? .white : TrackClay.success)
                            .cornerRadius(10)
                    }
                    if store.isRunning {
                        Button(action: {
                            store.stopRun(reachedGoal: false, resetProgress: true)
                            withAnimation(.spring(response: 0.25)) { floatExpanded = false }
                        }) {
                            Text("停止模拟")
                                .font(.caption.bold())
                                .frame(width: 112)
                                .padding(.vertical, 8)
                                .background(TrackClay.dangerTint)
                                .foregroundColor(TrackClay.danger)
                                .cornerRadius(10)
                                .overlay(RoundedRectangle(cornerRadius: 10).stroke(TrackClay.dangerBorder, lineWidth: 1))
                        }
                    }
                }
                .padding(10)
                .background(TrackClay.surface.opacity(0.96))
                .cornerRadius(16)
                .overlay(RoundedRectangle(cornerRadius: 16).stroke(TrackClay.border, lineWidth: 1))
                .shadow(color: Color.black.opacity(0.14), radius: 14, y: 6)
            }

            Button(action: { withAnimation(.spring(response: 0.25)) { floatExpanded.toggle() } }) {
                ZStack {
                    Circle()
                        .fill(TrackClay.surface.opacity(0.96))
                        .frame(width: 50, height: 50)
                        .overlay(Circle().stroke(TrackClay.border, lineWidth: 1))
                        .shadow(color: Color.black.opacity(0.14), radius: 8, y: 3)
                    Image(systemName: floatExpanded ? "xmark" : "slider.horizontal.3")
                        .font(.system(size: 19, weight: .semibold))
                        .foregroundColor(floatExpanded ? TrackClay.ink : TrackClay.primary)
                }
            }
            .accessibilityLabel(floatExpanded ? "收起悬浮控制面板" : "展开悬浮控制面板")
        }
    }

    private var statusText: String {
        if !store.isRunning { return "控制" }
        if store.isCheckIn { return "● 打卡中" }
        if store.isGoalReached { return "● 已达标" }
        if store.isStandby { return store.distanceMeters > 0.5 ? String(format: "● 暂停 %.2f", store.distanceMeters / 1000.0) : "● 待命" }
        return String(format: "● %.2f km", store.distanceMeters / 1000.0)
    }

    private var statusBg: Color {
        if !store.isRunning { return TrackClay.input }
        if store.isCheckIn { return TrackClay.danger }
        if store.isGoalReached { return TrackClay.success }
        if store.isStandby { return TrackClay.warnTint }
        return TrackClay.primary
    }

    private var statusFg: Color {
        if !store.isRunning { return TrackClay.ink }
        if store.isStandby && !store.isGoalReached && !store.isCheckIn { return TrackClay.warn }
        return .white
    }

    private func loadUrl(_ str: String) {
        if let u = URL(string: str) {
            webViewRef?.load(URLRequest(url: u))
        }
    }
}

struct NeuWebViewRepresentable: UIViewRepresentable {
    @ObservedObject var store: RunStore
    @Binding var webViewRef: WKWebView?
    @Binding var canGoBack: Bool
    @Binding var estimatedProgress: Double
    @Binding var showNoUrlBanner: Bool

    func makeCoordinator() -> Coordinator {
        Coordinator(store: store, canGoBack: $canGoBack, estimatedProgress: $estimatedProgress, showNoUrlBanner: $showNoUrlBanner)
    }

    func makeUIView(context: Context) -> WKWebView {
        let cfg = WKWebViewConfiguration()
        cfg.allowsInlineMediaPlayback = true
        let ucc = WKUserContentController()
        ucc.add(context.coordinator, name: "crBridge")

        let safeIds = store.rfOff ? [] : store.rfExclude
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
        context.coordinator.observe(web)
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
        @Binding var canGoBack: Bool
        @Binding var estimatedProgress: Double
        @Binding var showNoUrlBanner: Bool
        private var progressObs: NSKeyValueObservation?
        private var backObs: NSKeyValueObservation?
        private var autoJumpCount = 0
        private var lastAutoJumpDate: Date = .distantPast
        private var didNetworkFallback = false

        init(store: RunStore, canGoBack: Binding<Bool>, estimatedProgress: Binding<Double>, showNoUrlBanner: Binding<Bool>) {
            self.store = store
            self._canGoBack = canGoBack
            self._estimatedProgress = estimatedProgress
            self._showNoUrlBanner = showNoUrlBanner
        }

        func webView(_ webView: WKWebView, didFailProvisionalNavigation navigation: WKNavigation!, withError error: Error) {
            guard !didNetworkFallback, let failed = webView.url?.absoluteString.lowercased() else { return }
            if !failed.contains("webvpn.neu.edu.cn") && (failed.contains("portal.neu.edu.cn") || failed.contains("tybzhtypt.neu.edu.cn")) {
                didNetworkFallback = true
                DispatchQueue.main.async {
                    self.store.lastRouteCampus = false
                    self.store.showToast("当前不在校园网 · 已自动切换校外 WebVPN")
                    let target = !self.store.lastNeuRunUrlWebVpn.isEmpty ? self.store.lastNeuRunUrlWebVpn : "https://webvpn.neu.edu.cn/"
                    if let u = URL(string: target) { webView.load(URLRequest(url: u)) }
                }
            }
        }

        func observe(_ webView: WKWebView) {
            progressObs = webView.observe(\.estimatedProgress, options: [.new]) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.estimatedProgress = wv.estimatedProgress }
            }
            backObs = webView.observe(\.canGoBack, options: [.new]) { [weak self] wv, _ in
                DispatchQueue.main.async { self?.canGoBack = wv.canGoBack }
            }
        }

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
            let dHn = pow(sp.lat - 41.651258, 2) + pow(sp.lng - 123.413925, 2)
            let d55 = pow(sp.lat - 41.762906, 2) + pow(sp.lng - 123.407957, 2)
            let d54 = pow(sp.lat - 41.765288, 2) + pow(sp.lng - 123.417234, 2)
            let best = min(dHn, min(d55, d54))
            if best > 0.001 { return "" }
            if best == dHn { return "浑南" }
            if best == d55 { return "五五" }
            return "五四"
        }

        private var lastAutoLoginDate: Date = .distantPast

        private func isNeuLoginUrl(_ url: String) -> Bool {
            let l = url.lowercased()
            return l.contains("pass.neu.edu.cn") || l.contains("authserver") || l.contains("/login") || l.contains("webvpn.neu.edu.cn/users/sign_in")
        }

        private func jsEsc(_ s: String) -> String {
            return s.replacingOccurrences(of: "\\", with: "\\\\")
                .replacingOccurrences(of: "'", with: "\\'")
                .replacingOccurrences(of: "\"", with: "\\\"")
                .replacingOccurrences(of: "\n", with: "\\n")
        }

        private func injectAutoLoginIfNeeded(_ webView: WKWebView, url: String) {
            guard store.rememberLogin, isNeuLoginUrl(url) else { return }
            var fillBlock = ""
            if let (u, p) = store.loadCredentials(), Date().timeIntervalSince(lastAutoLoginDate) > 15.0 {
                lastAutoLoginDate = Date()
                fillBlock = """
                var setVal=function(el,v){if(!el)return;var d=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value');if(d&&d.set)d.set.call(el,v);else el.value=v;el.dispatchEvent(new Event('input',{bubbles:true}));el.dispatchEvent(new Event('change',{bubbles:true}));};
                setTimeout(function(){
                  var ip=findInputs(); if(!ip[0]||!ip[1]) return;
                  setVal(ip[0],'\(jsEsc(u))'); setVal(ip[1],'\(jsEsc(p))');
                  var cap=document.querySelector('input[name*="code" i],input[id*="code" i],input[placeholder*="验证"],#captcha,.captcha');
                  if(cap&&cap.getBoundingClientRect){var r=cap.getBoundingClientRect(); if(r.width>10&&r.height>10) return;}
                  var btn=document.querySelector('#index_login_btn,button[type="submit"],input[type="submit"],.login-btn,.btn-login');
                  if(btn){try{btn.click();}catch(e){}}
                },450);
                """
            }
            let js = """
            (function(){
              var findInputs=function(){
                var p=document.querySelector('#pd,input[name="password"],input[type="password"]');
                var u=document.querySelector('#un,input[name="username"],input[name="user"],input[type="text"]');
                return [u,p];
              };
              var saveNow=function(){
                var ip=findInputs();
                if(ip[0]&&ip[1]&&ip[0].value&&ip[1].value){
                  try{window.webkit.messageHandlers.crBridge.postMessage('saveLogin:'+ip[0].value+'\\n'+ip[1].value);}catch(e){}
                }
              };
              if(!window.__CR_LOGIN_HOOK__){
                window.__CR_LOGIN_HOOK__=1;
                document.addEventListener('submit',saveNow,true);
                document.addEventListener('click',function(e){
                  var el=e.target; for(var i=0;i<4&&el;i++,el=el.parentElement){
                    var id=(el.id||'').toLowerCase(), tx=(el.innerText||el.value||'').trim();
                    if(id==='index_login_btn'||el.type==='submit'||tx==='登录'||tx==='登 录'||tx==='Sign in'){saveNow();break;}
                  }
                },true);
              }
              \(fillBlock)
            })();
            """
            webView.evaluateJavaScript(js, completionHandler: nil)
        }

        func webView(_ webView: WKWebView, didFinish navigation: WKNavigation!) {
            guard let u = webView.url, NeuWebViewRepresentable.isTrustedNeuHost(u) else { return }
            let url = u.absoluteString
            injectAutoLoginIfNeeded(webView, url: url)
            if url.contains("bdlp_h5_fitness_test") || url.contains("tybzhtypt.neu.edu.cn") {
                autoJumpCount = 0
                didNetworkFallback = false
                let isVpn = url.lowercased().contains("webvpn.neu.edu.cn")
                let isDeepSub = url.contains("#/") && !url.hasSuffix("#/") && !url.contains("#/home") && !url.contains("#/index")
                DispatchQueue.main.async {
                    self.showNoUrlBanner = false
                    self.store.lastRouteCampus = !isVpn
                    let existing = isVpn ? self.store.lastNeuRunUrlWebVpn : self.store.lastNeuRunUrlCampus
                    if existing.isEmpty || !isDeepSub {
                        self.store.lastNeuRunUrl = url
                        if isVpn {
                            self.store.lastNeuRunUrlWebVpn = url
                        } else {
                            self.store.lastNeuRunUrlCampus = url
                        }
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
                let lower = url.lowercased()
                // 1. 校园网环境下打开 WebVPN 会提示无需使用 WebVPN，自动切到校园网入口并记住偏好
                let savedCampus = !store.lastNeuRunUrlCampus.isEmpty
                    ? store.lastNeuRunUrlCampus
                    : (!store.lastNeuRunUrl.isEmpty && !store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
                let targetCampus = savedCampus.isEmpty ? "https://portal.neu.edu.cn" : savedCampus
                let js = "(function(){var t=(document.body&&document.body.innerText)||'';if(t.indexOf('无需使用WebVPN')>=0||t.indexOf('仅用于我校师生在校外登录')>=0){location.replace('\(targetCampus)');return true;}return false;})();"
                webView.evaluateJavaScript(js) { res, _ in
                    if let redirected = res as? Bool, redirected {
                        DispatchQueue.main.async {
                            self.store.lastRouteCampus = true
                            self.store.showToast(savedCampus.isEmpty ? "检测到校园网 · 已自动切换一号通门户" : "检测到校园网 · 正在直达校园乐跑")
                        }
                        return
                    }
                    // 2. WebVPN 登录完成回到门户页：若有已记住的乐跑入口且未超 2 次，自动直达
                    let savedVpn = !self.store.lastNeuRunUrlWebVpn.isEmpty
                        ? self.store.lastNeuRunUrlWebVpn
                        : (self.store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? self.store.lastNeuRunUrl : "")
                    if !savedVpn.isEmpty && self.autoJumpCount < 2
                        && (lower.contains("webvpn.neu.edu.cn/m/portal") || lower.contains("webvpn.neu.edu.cn/portal") || lower.hasSuffix("webvpn.neu.edu.cn/") || lower.hasSuffix("webvpn.neu.edu.cn"))
                        && Date().timeIntervalSince(self.lastAutoJumpDate) > 4.0 {
                        self.lastAutoJumpDate = Date()
                        self.autoJumpCount += 1
                        DispatchQueue.main.async {
                            self.store.showToast("登录成功 · 正在直达校园乐跑")
                            if let u = URL(string: savedVpn) { webView.load(URLRequest(url: u)) }
                        }
                    }
                }
            } else if url.lowercased().contains("portal.neu.edu.cn") && !isNeuLoginUrl(url) {
                // 3. 校园网一号通登录完成后：若有已记住的校园网乐跑入口，自动直达
                let savedCampus = !store.lastNeuRunUrlCampus.isEmpty
                    ? store.lastNeuRunUrlCampus
                    : (!store.lastNeuRunUrl.isEmpty && !store.lastNeuRunUrl.lowercased().contains("webvpn.neu.edu.cn") ? store.lastNeuRunUrl : "")
                if !savedCampus.isEmpty && autoJumpCount < 2 && Date().timeIntervalSince(lastAutoJumpDate) > 4.0 {
                    lastAutoJumpDate = Date()
                    autoJumpCount += 1
                    DispatchQueue.main.async {
                        self.store.showToast("登录成功 · 正在直达校园乐跑")
                        if let u = URL(string: savedCampus) { webView.load(URLRequest(url: u)) }
                    }
                }
            }
        }

        func userContentController(_ userContentController: WKUserContentController, didReceive message: WKScriptMessage) {
            guard message.name == "crBridge",
                  NeuWebViewRepresentable.isTrustedNeuHost(message.frameInfo.request.url),
                  let cmd = message.body as? String else { return }
            DispatchQueue.main.async {
                if cmd.hasPrefix("saveLogin:") {
                    let payload = String(cmd.dropFirst(10))
                    let parts = payload.split(separator: "\n", maxSplits: 1, omittingEmptySubsequences: false)
                    if parts.count == 2 {
                        self.store.saveCredentials(user: String(parts[0]), pass: String(parts[1]))
                        self.store.showToast("已在本机 Keychain 加密记住登录")
                    }
                } else if cmd.hasPrefix("realLoc:") {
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
