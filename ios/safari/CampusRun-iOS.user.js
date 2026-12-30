// ==UserScript==
// @name         校园乐跑助手 iOS Safari 版
// @namespace    com.yg.campusrun.ios.safari
// @version      1.1.0
// @description  iOS Safari 专用：逆时针操场轨迹模拟定位 + 摄像头点位过滤 + 配速距离控制
// @author       CampusRun
// @homepageURL  https://github.com/laih1/NEU-CampusRun
// @updateURL    https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/ios/safari/CampusRun-iOS.user.js
// @downloadURL  https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/ios/safari/CampusRun-iOS.user.js
// @match        https://webvpn.neu.edu.cn/https/*/bdlp_h5_fitness_test/*
// @match        https://webvpn.neu.edu.cn/*
// @match        https://tybzhtypt.neu.edu.cn/bdlp_h5_fitness_test/*
// @run-at       document-start
// @inject-into  page
// @grant        none
// @noframes
// ==/UserScript==

(function () {
  'use strict';
  if (window.__CR_IOS_BOOT__) return;
  window.__CR_IOS_BOOT__ = 1;

  var HERE = String(location.href || '');
  var IS_RUN_PAGE = HERE.indexOf('bdlp_h5_fitness_test') >= 0 || HERE.indexOf('tybzhtypt') >= 0;
  var IS_PORTAL = HERE.indexOf('webvpn.neu.edu.cn') >= 0 && !IS_RUN_PAGE;
  if (!IS_RUN_PAGE && !IS_PORTAL) return;

  // iOS Safari 扩展隔离环境兼容：确保核心代码注入到页面主上下文执行，网页才能读到 Hook 后的 geolocation 与 JSON.parse
  function bootInPage() {
    if (document.documentElement && document.documentElement.getAttribute('data-cr-ios') === 'on') return true;
    var src = '(' + crPageMain.toString() + ')();';
    try {
      var s = document.createElement('script');
      s.textContent = src;
      (document.head || document.documentElement || document.body).appendChild(s);
      if (s.parentNode) s.parentNode.removeChild(s);
    } catch (e) {}
    if (document.documentElement && document.documentElement.getAttribute('data-cr-ios') === 'on') return true;
    try { crPageMain(); } catch (e) {}
    return true;
  }
  bootInPage();

  function crPageMain() {
    if (window.__CR_IOS_PAGE_ON__) return;
    window.__CR_IOS_PAGE_ON__ = 1;
    try { if (document.documentElement) document.documentElement.setAttribute('data-cr-ios', 'on'); } catch (e) {}
    var HERE = String(location.href || '');
    var IS_RUN_PAGE = HERE.indexOf('bdlp_h5_fitness_test') >= 0 || HERE.indexOf('tybzhtypt') >= 0;

  // ==================== 配置存储与双页面状态 ====================
  var CFG_KEY = 'cr_ios_cfg_v24';
  var SETUP_KEY = 'cr_ios_setup_ready_v26';
  var HOME_URL_KEY = 'cr_ios_home_url_v26';
  var LS_EX = 'runfilter.exclude';
  var LS_OFF = 'runfilter.off';

  function isPage2RunMap() {
    var txt = (document.body && document.body.innerText) ? document.body.innerText : '';
    if (txt.indexOf('平均配速') >= 0 && (txt.indexOf('公里数') >= 0 || txt.indexOf('用时') >= 0)) return true;
    if (txt.indexOf('定向打卡') >= 0) return true;
    if (document.querySelector && document.querySelector('.amap-container, .amap-maps')) return true;
    return false;
  }

  function isPage1Home() {
    if (isPage2RunMap()) return false;
    var txt = (document.body && document.body.innerText) ? document.body.innerText : '';
    if (txt.indexOf('本学期有效次数') >= 0 || txt.indexOf('乐跑排行') >= 0 || txt.indexOf('乐跑记录') >= 0) return true;
    return false;
  }

  function isSetupReady() {
    try { return sessionStorage.getItem(SETUP_KEY) === '1'; } catch (e) { return false; }
  }

  function setSetupReady(v) {
    try {
      if (v) sessionStorage.setItem(SETUP_KEY, '1');
      else sessionStorage.removeItem(SETUP_KEY);
    } catch (e) {}
  }

  function getHomeUrl() {
    try {
      var u = sessionStorage.getItem(HOME_URL_KEY) || localStorage.getItem(HOME_URL_KEY);
      if (u && u.indexOf('http') === 0) return u;
    } catch (e) {}
    var m = String(location.href || '').match(/^(https?:\/\/[^#?]*bdlp_h5_fitness_test\/)/i);
    return m ? m[1] : 'https://tybzhtypt.neu.edu.cn/bdlp_h5_fitness_test/';
  }

  function rememberHomeUrlIfPage1() {
    if (!isPage1Home()) return;
    try {
      sessionStorage.setItem(HOME_URL_KEY, location.href);
      localStorage.setItem(HOME_URL_KEY, location.href);
    } catch (e) {}
  }

  var initialRedirectChecked = false;
  var autoStandbyDone = false;

  // 仅在页面初次打开时检查一次：若直接打开第二页且未完成设置，跳转回第一页；后续不再触发任何自动跳转
  function checkInitialPageRedirect() {
    if (!IS_RUN_PAGE || initialRedirectChecked) return;
    initialRedirectChecked = true;
    if (isPage1Home()) {
      rememberHomeUrlIfPage1();
      return;
    }
    if (isPage2RunMap()) {
      if (!isSetupReady()) {
        toast('请先在第一页完成设置后再进入跑步页');
        setTimeout(function () {
          var target = getHomeUrl();
          if (target && target !== location.href) {
            location.replace(target);
          } else if (history.length > 1) {
            history.back();
          }
        }, 350);
        return;
      }
      if (!state.running) {
        autoStandbyDone = true;
        startRun(true);
      }
    }
  }

  // SPA 路由监听：只做首页 URL 记录与第二页自动待命，永不触发回跳
  function watchSpaRoute() {
    if (!IS_RUN_PAGE) return;
    if (isPage1Home()) {
      rememberHomeUrlIfPage1();
      autoStandbyDone = false;
      return;
    }
    if (isPage2RunMap()) {
      if (isSetupReady() && !state.running && !autoStandbyDone) {
        autoStandbyDone = true;
        startRun(true);
      }
    }
  }

  var ZONES = [
    { name: '浑南', ids: ['4', '5', '6', '7'], labels: ['体育场南', '体育场东', '体育场北', '体育场东北'] },
    { name: '五四', ids: ['1', '2', '3', '8'], labels: ['田径场西', '田径场东南', '田径场东北', '田径场东'] },
    { name: '五五', ids: ['9', '10', '11', '12'], labels: ['五五北', '五五东北', '五五东南', '五五南'] }
  ];

  // 固定内置东大三操场卫星精校 WGS-84 坐标，禁止被真实定位覆盖
  var BUILTIN_SPOTS = [
    { id: 'hunnan', name: '浑南田径场', lat: 41.651258, lng: 123.413925, heading: 0.20, straight: 85.00, radius: 41.00 },
    { id: 'wuwu', name: '五五', lat: 41.762906, lng: 123.407957, heading: 3.57, straight: 86.00, radius: 40.50 },
    { id: 'wusi', name: '五四', lat: 41.765288, lng: 123.417234, heading: 3.72, straight: 87.50, radius: 40.80 }
  ];

  function loadCfg() {
    var def = {
      activeSpotId: 'hunnan',
      paceMin: 6,
      paceSec: 20,
      distKm: 2.0,
      webTrigger: true,
      rfOff: false,
      rfExclude: []
    };
    try {
      var raw = localStorage.getItem(CFG_KEY);
      if (!raw) return def;
      var parsed = JSON.parse(raw);
      if (parsed && typeof parsed === 'object') {
        if (parsed.activeSpotId) def.activeSpotId = String(parsed.activeSpotId);
        if (typeof parsed.paceMin === 'number') def.paceMin = parsed.paceMin;
        if (typeof parsed.paceSec === 'number') def.paceSec = parsed.paceSec;
        if (typeof parsed.distKm === 'number') def.distKm = parsed.distKm;
        if (typeof parsed.webTrigger === 'boolean') def.webTrigger = parsed.webTrigger;
        if (typeof parsed.rfOff === 'boolean') def.rfOff = parsed.rfOff;
        if (Array.isArray(parsed.rfExclude)) def.rfExclude = parsed.rfExclude.map(String);
      }
    } catch (e) {}
    return def;
  }

  var cfg = loadCfg();

  function saveCfg() {
    try {
      localStorage.setItem(CFG_KEY, JSON.stringify(cfg));
      localStorage.setItem(LS_EX, cfg.rfExclude.length ? cfg.rfExclude.join(',') : '0');
      localStorage.setItem(LS_OFF, cfg.rfOff ? '1' : '0');
    } catch (e) {}
  }
  saveCfg();

  function activeSpot() {
    for (var i = 0; i < BUILTIN_SPOTS.length; i++) {
      if (BUILTIN_SPOTS[i].id === cfg.activeSpotId) return BUILTIN_SPOTS[i];
    }
    return BUILTIN_SPOTS[0];
  }

  // ==================== 逆时针田径场轨迹数学 ====================
  var M_PER_DEG_LAT = 111320.0;
  function mod(a, m) { var r = a % m; return r < 0 ? r + m : r; }
  function perimeter(sp) { return 2 * sp.straight + 2 * Math.PI * sp.radius; }
  function curveFactor(sp, d) {
    var t = mod(d, perimeter(sp));
    var L = sp.straight, arc = Math.PI * sp.radius;
    if (t >= L && t < L + arc) return Math.sin(Math.PI * (t - L) / arc);
    if (t >= 2 * L + arc) return Math.sin(Math.PI * (t - 2 * L - arc) / arc);
    return 0;
  }
  function isCurve(sp, d) { return curveFactor(sp, d) > 0.15; }
  function gaussian() {
    var u1 = Math.max(1e-7, Math.random());
    var u2 = Math.random();
    return Math.sqrt(-2 * Math.log(u1)) * Math.cos(2 * Math.PI * u2);
  }
  function localAt(sp, d) {
    var P = perimeter(sp), t = mod(d, P), L = sp.straight, R = sp.radius, arc = Math.PI * R;
    if (t < L) return [-L / 2 + t, R];
    if (t < L + arc) { var a = (t - L) / R; return [L / 2 + R * Math.sin(a), R * Math.cos(a)]; }
    if (t < 2 * L + arc) { var s = t - (L + arc); return [L / 2 - s, -R]; }
    var a2 = (t - 2 * L - arc) / R;
    return [-L / 2 - R * Math.sin(a2), -R * Math.cos(a2)];
  }
  function localToGeo(sp, x, y) {
    var h = sp.heading * Math.PI / 180;
    var east = x * Math.sin(h) + y * Math.cos(h);
    var north = x * Math.cos(h) - y * Math.sin(h);
    var lat = sp.lat + north / M_PER_DEG_LAT;
    var lngScale = M_PER_DEG_LAT * Math.cos(sp.lat * Math.PI / 180);
    if (Math.abs(lngScale) < 1e-6) lngScale = 1e-6;
    var lng = sp.lng + east / lngScale;
    return [lat, lng];
  }
  function bearing(lat1, lng1, lat2, lng2) {
    var p1 = lat1 * Math.PI / 180, p2 = lat2 * Math.PI / 180;
    var dl = (lng2 - lng1) * Math.PI / 180;
    var y = Math.sin(dl) * Math.cos(p2);
    var x = Math.cos(p1) * Math.sin(p2) - Math.sin(p1) * Math.cos(p2) * Math.cos(dl);
    return ((Math.atan2(y, x) * 180 / Math.PI) + 360) % 360;
  }

  // ==================== 模拟跑步状态引擎 ====================
  var state = {
    running: false,
    standby: false,
    distance: 0,
    targetDist: 2000,
    elapsedMs: 0,
    lat: 0,
    lng: 0,
    heading: 0,
    speed: 0,
    drift: 0,
    longDrift: 0,
    paceWalk: 0,
    multipathOffset: 0,
    multipathTicksLeft: 0,
    swayPhase: 0,
    apexCutDepth: 0.65,
    goalReached: false,
    checkIn: false,
    realLat: 0,
    realLng: 0,
    hasRealLoc: false,
    checkInWatchId: null,
    blendActive: false,
    blendFromLat: 0,
    blendFromLng: 0,
    blendStartD: 0,
    lastTick: 0,
    timer: null,
    watchers: {},
    nextWatchId: 1000,
    savedDist: 0,
    savedElapsedMs: 0,
    savedSpotId: '',
    startOffset: 0,
    laneOffset: 0,
    pacePhase: 0,
    paceWaveLen: 260,
    paceBias: 1.0
  };

  function paceToSpeedMs() {
    var totalSec = Math.max(120, (cfg.paceMin || 6) * 60 + (cfg.paceSec || 0));
    return 1000 / totalSec;
  }

  function makeGeoPos() {
    var acc = state.standby ? 3.2 : (3.5 + Math.random() * 2.5);
    return {
      coords: {
        latitude: state.lat,
        longitude: state.lng,
        altitude: 42.0 + (Math.random() - 0.5) * 0.6,
        accuracy: acc,
        altitudeAccuracy: 4.0,
        heading: state.heading,
        speed: state.standby ? 0 : state.speed
      },
      timestamp: Date.now()
    };
  }

  function notifyWatchers() {
    if (!state.running) return;
    var pos = makeGeoPos();
    var keys = Object.keys(state.watchers);
    for (var i = 0; i < keys.length; i++) {
      var w = state.watchers[keys[i]];
      if (w && typeof w.ok === 'function') {
        try { w.ok(pos); } catch (e) {}
      }
    }
  }

  function effectiveSpot() {
    var base = activeSpot();
    return {
      id: base.id,
      name: base.name,
      lat: base.lat,
      lng: base.lng,
      heading: base.heading,
      straight: base.straight,
      radius: base.radius + (state.laneOffset || 0)
    };
  }

  function updateCoordsAt(d, withJitter) {
    var sp = effectiveSpot();
    var posD = d + (state.startOffset || 0);
    var longNoise = 0;
    if (withJitter) {
      state.longDrift = Math.max(-1.05, Math.min(1.05, state.longDrift * 0.72 + gaussian() * 0.42));
      longNoise = Math.max(-1.25, Math.min(1.25, state.longDrift + gaussian() * 0.28));
    }
    var renderD = posD + longNoise;
    var loc = localAt(sp, renderD);
    var ahead = localAt(sp, renderD + 1.2);
    var nx = loc[0], ny = loc[1];
    var tx = ahead[0] - loc[0], ty = ahead[1] - loc[1];
    var tl = Math.hypot(tx, ty) || 1;
    var normX = -ty / tl, normY = tx / tl;
    var latOff = 0;
    if (withJitter) {
      state.drift = Math.max(-1.35, Math.min(1.35, state.drift * 0.86 + gaussian() * 0.34));
      var sway = 0.26 * Math.sin(2 * Math.PI * d / 23.0 + (state.swayPhase || 0))
        + 0.18 * Math.sin(2 * Math.PI * d / 47.0 + (state.swayPhase || 0) * 1.7);
      var apexCut = -(state.apexCutDepth || 0.65) * curveFactor(sp, posD);
      if (state.multipathTicksLeft > 0) {
        state.multipathTicksLeft--;
        if (state.multipathTicksLeft === 0) state.multipathOffset *= 0.4;
      } else {
        state.multipathOffset *= 0.6;
        if (Math.random() < 0.035) {
          state.multipathTicksLeft = 2 + Math.floor(Math.random() * 3);
          state.multipathOffset = (Math.random() < 0.5 ? 1 : -1) * (0.9 + Math.random() * 0.9);
        }
      }
      var meas = gaussian() * 0.55;
      latOff = Math.max(-2.4, Math.min(2.4, state.drift + sway + apexCut + state.multipathOffset + meas));
      nx += normX * latOff;
      ny += normY * latOff;
    }
    var g1 = localToGeo(sp, nx, ny);
    var g2 = localToGeo(sp, ahead[0] + normX * (latOff * 0.5), ahead[1] + normY * (latOff * 0.5));
    var lat = g1[0], lng = g1[1];
    if (state.blendActive) {
      var prog = (d - state.blendStartD) / 25.0;
      if (prog >= 1.0) {
        state.blendActive = false;
      } else {
        if (prog < 0) prog = 0;
        lat = state.blendFromLat + (lat - state.blendFromLat) * prog;
        lng = state.blendFromLng + (lng - state.blendFromLng) * prog;
      }
    }
    state.lat = lat;
    state.lng = lng;
    var hdg = bearing(lat, lng, g2[0], g2[1]);
    if (withJitter) hdg = (hdg + gaussian() * 2.6 + 360) % 360;
    state.heading = hdg;
  }

  function findNearestTrackDist(lat, lng) {
    var sp = effectiveSpot();
    var P = perimeter(sp);
    var N = 120, bestS = 0, bestD2 = Infinity;
    for (var i = 0; i < N; i++) {
      var s = P * i / N;
      var loc = localAt(sp, s);
      var g = localToGeo(sp, loc[0], loc[1]);
      var d2 = Math.pow(g[0] - lat, 2) + Math.pow(g[1] - lng, 2);
      if (d2 < bestD2) { bestD2 = d2; bestS = s; }
    }
    return [bestS, bestD2];
  }

  function startCheckIn() {
    if (!state.running) {
      toast('请先开始乐跑后再使用扫脸打卡');
      return;
    }
    state.checkIn = true;
    state.standby = true;
    state.speed = 0;
    state.hasRealLoc = false;
    var onReal = function (p) {
      if (!state.checkIn || !p || !p.coords) return;
      state.realLat = p.coords.latitude;
      state.realLng = p.coords.longitude;
      state.hasRealLoc = true;
      Object.keys(state.watchers).forEach(function (k) {
        var w = state.watchers[k];
        if (w && typeof w.ok === 'function') {
          try { w.ok(p); } catch (e) {}
        }
      });
    };
    if (origGetPos) {
      try { origGetPos(onReal, function () {}, { enableHighAccuracy: true, timeout: 5000 }); } catch (e) {}
    }
    if (origWatchPos) {
      if (state.checkInWatchId != null && origClearWatch) {
        try { origClearWatch(state.checkInWatchId); } catch (e) {}
      }
      try { state.checkInWatchId = origWatchPos(onReal, function () {}, { enableHighAccuracy: true }); } catch (e) {}
    }
    refreshPanel();
    toast('已切换真实定位 · 扫脸完成后请点结束打卡');
  }

  function endCheckIn() {
    if (!state.checkIn) return;
    if (state.checkInWatchId != null && origClearWatch) {
      try { origClearWatch(state.checkInWatchId); } catch (e) {}
      state.checkInWatchId = null;
    }
    state.checkIn = false;
    state.goalReached = false;
    if (state.hasRealLoc) {
      var sp = effectiveSpot();
      var P = perimeter(sp);
      var near = findNearestTrackDist(state.realLat, state.realLng);
      if (near[1] < 0.000025) {
        state.startOffset = ((near[0] - state.distance) % P + P) % P;
        state.blendActive = true;
        state.blendFromLat = state.realLat;
        state.blendFromLng = state.realLng;
        state.blendStartD = state.distance;
      }
    }
    state.standby = false;
    state.lastTick = Date.now();
    updateCoordsAt(state.distance, false);
    notifyWatchers();
    refreshPanel();
    toast('已结束打卡 · 从真实位置继续跑动');
  }

  function scheduleNextTick() {
    if (state.timer) clearTimeout(state.timer);
    if (!state.running) return;
    var delay = (state.standby || state.checkIn) ? 1200 : (850 + Math.floor(Math.random() * 470));
    state.timer = setTimeout(function () {
      stepRun();
      scheduleNextTick();
    }, delay);
  }

  function stepRun() {
    if (!state.running) return;
    var now = Date.now();
    var dt = Math.min(2.5, Math.max(0.1, (now - state.lastTick) / 1000));
    state.lastTick = now;

    if (state.checkIn) {
      state.speed = 0;
      refreshPanel();
      return;
    }

    if (state.standby) {
      state.speed = 0;
      updateCoordsAt(state.distance, false);
      notifyWatchers();
      refreshPanel();
      return;
    }

    var sp = effectiveSpot();
    var baseV = paceToSpeedMs() * (state.paceBias || 1.0);
    var cf = curveFactor(sp, state.distance + (state.startOffset || 0));
    var curveMult = 1 - 0.055 * cf;
    var cyc = 2 * Math.PI * state.distance / (state.paceWaveLen || 260) + (state.pacePhase || 0);
    var wave = 1 + 0.075 * Math.sin(cyc) + 0.032 * Math.sin(2.4 * cyc + 1.1);
    state.paceWalk = Math.max(-0.11, Math.min(0.11, state.paceWalk * 0.88 + gaussian() * 0.028));
    var noise = 1 + (Math.random() - 0.5) * 0.07;
    var warm = state.distance < 35 ? (0.68 + 0.32 * (state.distance / 35)) : 1.0;
    var v = Math.max(0.55, Math.min(8.5, baseV * (wave + state.paceWalk) * noise * curveMult * warm));
    state.speed = v;
    state.distance += v * dt;
    state.elapsedMs += dt * 1000;

    if (state.targetDist > 0 && state.distance >= state.targetDist) {
      state.distance = state.targetDist;
      state.goalReached = true;
      state.standby = true;
      state.speed = 0;
      updateCoordsAt(state.distance, false);
      notifyWatchers();
      refreshPanel();
      toast('已达到目标距离 · 已锁定在终点位置，请在网页点击结束跑步');
      return;
    }

    updateCoordsAt(state.distance, true);
    notifyWatchers();
    refreshPanel();
  }

  function startRun(silent) {
    var sp = activeSpot();
    if (!sp) return;
    setSetupReady(true);
    state.running = true;
    state.targetDist = Math.max(0.1, Number(cfg.distKm) || 2.0) * 1000;
    var canResume = state.savedDist > 0.5 && state.savedSpotId === sp.id && state.savedDist < state.targetDist - 1;
    state.distance = canResume ? state.savedDist : 0;
    state.elapsedMs = canResume ? state.savedElapsedMs : 0;
    if (!canResume) {
      state.laneOffset = (Math.random() - 0.5) * 4.0;
      state.startOffset = Math.random() * perimeter(effectiveSpot());
      state.pacePhase = Math.random() * 2 * Math.PI;
      state.paceWaveLen = 190 + Math.random() * 150;
      state.paceBias = 0.97 + Math.random() * 0.06;
      state.swayPhase = Math.random() * 2 * Math.PI;
      state.apexCutDepth = 0.45 + Math.random() * 0.40;
    }
    // 在第一页点击仅完成设置并锁定起点待命；真正起跑必须等第二页点击开始乐跑
    state.standby = isPage1Home() ? true : (!canResume && !!cfg.webTrigger);
    state.drift = 0;
    state.longDrift = 0;
    state.paceWalk = 0;
    state.multipathOffset = 0;
    state.multipathTicksLeft = 0;
    state.lastTick = Date.now();
    // 停止已有的真实定位监听，防止 Safari 真实 GPS 混入模拟轨迹
    Object.keys(state.watchers).forEach(function (k) {
      var w = state.watchers[k];
      if (w && w.realId != null && origClearWatch) {
        try { origClearWatch(w.realId); } catch (e) {}
        w.realId = null;
      }
    });
    updateCoordsAt(state.distance, false);
    scheduleNextTick();
    notifyWatchers();
    refreshPanel();
    if (silent) return;
    if (isPage1Home()) toast('设置已完成 · 请点网页「开始乐跑」进入跑步页');
    else if (canResume) toast('已从暂停位置继续 · ' + (state.distance / 1000).toFixed(2) + ' km');
    else toast(state.standby ? '已在起点待命 · 点击第二页「开始乐跑」即起跑' : '已开始模拟跑动');
  }

  function pauseRun() {
    if (!state.running || state.standby) return;
    state.standby = true;
    state.speed = 0;
    var sp = activeSpot();
    state.savedDist = state.distance;
    state.savedElapsedMs = state.elapsedMs;
    state.savedSpotId = sp ? sp.id : '';
    updateCoordsAt(state.distance, false);
    notifyWatchers();
    refreshPanel();
    toast('已原地暂停 · 再次开启将从当前位置继续');
  }

  function beginMove() {
    if (!state.running || !state.standby) return;
    var resumed = state.distance > 0.5;
    state.standby = false;
    state.lastTick = Date.now();
    refreshPanel();
    toast(resumed ? '已从暂停位置继续跑动' : '已触发起跑 · 正在沿操场逆时针跑动');
  }

  function stopRun(reachedGoal, resetProgress) {
    var sp = activeSpot();
    if (reachedGoal || resetProgress) {
      state.savedDist = 0;
      state.savedElapsedMs = 0;
      state.savedSpotId = '';
      autoStandbyDone = true;
      setSetupReady(false);
    } else if (state.distance > 0.5) {
      state.savedDist = state.distance;
      state.savedElapsedMs = state.elapsedMs;
      state.savedSpotId = sp ? sp.id : '';
    }
    state.running = false;
    state.standby = false;
    state.goalReached = false;
    state.checkIn = false;
    state.blendActive = false;
    if (state.checkInWatchId != null && origClearWatch) {
      try { origClearWatch(state.checkInWatchId); } catch (e) {}
      state.checkInWatchId = null;
    }
    state.speed = 0;
    if (state.timer) { clearInterval(state.timer); state.timer = null; }
    refreshPanel();
    if (reachedGoal) {
      toast('已达到目标距离 · 请在网页点击结束跑步');
    } else if (resetProgress) {
      toast('已结束模拟跑动');
    } else {
      toast('已停止模拟跑动 · 下次将从当前位置继续');
    }
  }

  // ==================== Hook navigator.geolocation ====================
  var origGeo = navigator.geolocation;
  var origGetPos = origGeo && origGeo.getCurrentPosition ? origGeo.getCurrentPosition.bind(origGeo) : null;
  var origWatchPos = origGeo && origGeo.watchPosition ? origGeo.watchPosition.bind(origGeo) : null;
  var origClearWatch = origGeo && origGeo.clearWatch ? origGeo.clearWatch.bind(origGeo) : null;

  if (origGeo && IS_RUN_PAGE) {
    try {
      var hookedGet = function (ok, err, opt) {
        if (state.running && !state.checkIn) {
          setTimeout(function () { if (typeof ok === 'function') ok(makeGeoPos()); }, 30);
          return;
        }
        if (origGetPos) {
          return origGetPos(function (p) {
            if (state.checkIn && p && p.coords) {
              state.realLat = p.coords.latitude;
              state.realLng = p.coords.longitude;
              state.hasRealLoc = true;
            }
            if (typeof ok === 'function') ok(p);
          }, err, opt);
        }
      };
      var hookedWatch = function (ok, err, opt) {
        var id = state.nextWatchId++;
        state.watchers[id] = { ok: ok, err: err, realId: null };
        if (state.running && !state.checkIn) {
          setTimeout(function () { if (typeof ok === 'function') ok(makeGeoPos()); }, 30);
        } else if (origWatchPos) {
          state.watchers[id].realId = origWatchPos(function (p) {
            if ((!state.running || state.checkIn) && typeof ok === 'function') ok(p);
          }, err, opt);
        }
        return id;
      };
      var hookedClear = function (id) {
        var w = state.watchers[id];
        if (w) {
          if (w.realId != null && origClearWatch) origClearWatch(w.realId);
          delete state.watchers[id];
        } else if (origClearWatch) {
          origClearWatch(id);
        }
      };
      Object.defineProperty(origGeo, 'getCurrentPosition', { value: hookedGet, configurable: true, writable: true });
      Object.defineProperty(origGeo, 'watchPosition', { value: hookedWatch, configurable: true, writable: true });
      Object.defineProperty(origGeo, 'clearWatch', { value: hookedClear, configurable: true, writable: true });
      var geoProto = Object.getPrototypeOf(origGeo);
      if (geoProto && geoProto !== Object.prototype) {
        try {
          Object.defineProperty(geoProto, 'getCurrentPosition', { value: hookedGet, configurable: true, writable: true });
          Object.defineProperty(geoProto, 'watchPosition', { value: hookedWatch, configurable: true, writable: true });
          Object.defineProperty(geoProto, 'clearWatch', { value: hookedClear, configurable: true, writable: true });
        } catch (e2) {}
      }
    } catch (e) {}
  }

  // ==================== 内置 RunFilter 核心 ====================
  if (IS_RUN_PAGE) {
    var RF = window.RF = {
      EX: cfg.rfOff ? [] : cfg.rfExclude.slice(),
      off: !!cfg.rfOff,
      MAX_DEPTH: 7,
      BUDGET: 1200,
      budget: 0,
      cut: 0
    };
    function isBad(it) {
      if (!it || typeof it !== 'object') return false;
      var v = it.vena_point_id;
      if (v === undefined || v === null || v === '') return false;
      var n = Number(v);
      return RF.EX.indexOf(isNaN(n) ? String(v) : String(n)) >= 0;
    }
    function deepFilter(o, d) {
      if (!o || typeof o !== 'object' || d > RF.MAX_DEPTH || RF.budget++ > RF.BUDGET) return o;
      if (Array.isArray(o)) {
        for (var i = o.length - 1; i >= 0; i--) {
          if (isBad(o[i])) { o.splice(i, 1); RF.cut++; continue; }
          deepFilter(o[i], d + 1);
        }
        return o;
      }
      for (var k in o) {
        if (k === '__ob__') continue;
        var v;
        try { v = o[k]; } catch (e) { continue; }
        if (v && typeof v === 'object') deepFilter(v, d + 1);
        else if (typeof v === 'string' && v.length > 40 && v.indexOf('vena_point_id') >= 0) {
          try { var sub = JSON.parse(v); deepFilter(sub, d + 1); o[k] = JSON.stringify(sub); } catch (e) {}
        }
      }
      return o;
    }
    var origParse = JSON.parse;
    JSON.parse = function (text, reviver) {
      var r = origParse.apply(this, arguments);
      if (reviver || RF.off || !RF.EX.length) return r;
      if (typeof text !== 'string' || text.indexOf('vena_point_id') < 0) return r;
      RF.budget = 0;
      try { deepFilter(r, 0); } catch (e) {}
      return r;
    };
  }

  // ==================== 监听网页开始/暂停/继续/结束按钮（仅第二页触发起跑） ====================
  var guideModalEl = null;
  if (IS_RUN_PAGE) {
    document.addEventListener('click', function (ev) {
      var el = ev.target;
      if (panelEl && panelEl.contains && panelEl.contains(el)) return;
      if (guideModalEl && guideModalEl.contains && guideModalEl.contains(el)) return;
      for (var i = 0; i < 4 && el; i++, el = el.parentElement) {
        var txt = (el.innerText || el.textContent || '').replace(/\s+/g, '');
        if (!txt || txt.length > 16) continue;
        // 第一页点击「开始乐跑」：必须先在插件里完成设置才允许进入第二页；不触发起跑移动
        if (isPage1Home() && (txt.indexOf('开始乐跑') >= 0 || txt.indexOf('开始跑步') >= 0)) {
          rememberHomeUrlIfPage1();
          if (!isSetupReady()) {
            ev.preventDefault();
            ev.stopPropagation();
            if (panelEl) { panelEl.style.display = 'block'; refreshPanel(); }
            toast('请先在悬浮窗完成操场与配速设置');
          }
          return;
        }
        // 第二页（地图跑步页）点击「开始乐跑」才正式触发模拟移动
        if (isPage2RunMap()) {
          if (!cfg.webTrigger) return;
          if (txt.indexOf('开始乐跑') >= 0 || txt.indexOf('开始跑步') >= 0 || txt === '继续' || txt.indexOf('继续跑步') >= 0 || txt.indexOf('继续乐跑') >= 0) {
            if (!state.running) startRun(true);
            beginMove();
            return;
          }
          if (state.running && !state.standby && (txt === '暂停' || txt.indexOf('暂停跑步') >= 0 || txt.indexOf('暂停乐跑') >= 0)) {
            pauseRun();
            return;
          }
          if (txt.indexOf('结束跑步') >= 0 || txt.indexOf('结束乐跑') >= 0) {
            if (state.running) {
              pauseRun();
              toast('已锁定在结束位置 · 手动点停止模拟才释放定位');
            }
            return;
          }
        }
      }
    }, true);
  }

  function targetZoneKw() {
    var sp = activeSpot();
    if (!sp) return '';
    var n = String(sp.name || '');
    if (n.indexOf('浑南') >= 0) return '浑南';
    if (n.indexOf('五五') >= 0) return '五五';
    if (n.indexOf('五四') >= 0) return '五四';
    var dHn = Math.pow(sp.lat - 41.651436, 2) + Math.pow(sp.lng - 123.413828, 2);
    var d55 = Math.pow(sp.lat - 41.762865, 2) + Math.pow(sp.lng - 123.408033, 2);
    var d54 = Math.pow(sp.lat - 41.765308, 2) + Math.pow(sp.lng - 123.417269, 2);
    var best = Math.min(dHn, d55, d54);
    if (best > 0.001) return '';
    return best === dHn ? '浑南' : (best === d55 ? '五五' : '五四');
  }

  var lastSyncedZoneKw = '';
  function autoSyncRunZone(kw, force) {
    if (!IS_RUN_PAGE || !kw || isPage2RunMap() || !document.querySelectorAll) return;
    if (!force && lastSyncedZoneKw === kw) return;
    function isOwn(el) {
      return (panelEl && panelEl.contains && panelEl.contains(el))
        || (miniEl && miniEl.contains && miniEl.contains(el))
        || (guideModalEl && guideModalEl.contains && guideModalEl.contains(el));
    }
    function isVis(el) {
      if (!el || !el.getBoundingClientRect) return false;
      var r = el.getBoundingClientRect();
      return r.width >= 8 && r.height >= 8;
    }
    function tapEl(el) {
      if (!el) return;
      try { el.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true, view: window })); } catch (e) {}
      try { el.click(); } catch (e) {}
    }
    var tries = 0;
    function run() {
      if (isPage2RunMap()) return;
      tries++;
      var labelEl = null, labelLen = 999;
      var els = document.querySelectorAll('div,li,a,section,p,span');
      for (var i = 0; i < els.length; i++) {
        var el = els[i];
        if (isOwn(el) || !isVis(el)) continue;
        var tx = (el.innerText || '').replace(/\s+/g, '');
        if (tx.indexOf('当前跑区') >= 0 && tx.length < labelLen) {
          labelEl = el; labelLen = tx.length;
        }
      }
      if (!labelEl) { if (tries < 6) setTimeout(run, 500); return; }
      // 向上找到包含完整「当前跑区 + 跑区名」的那一整行容器
      var row = labelEl;
      for (var up = 0; up < 4 && row.parentElement; up++) {
        var curT = (row.innerText || '').replace(/\s+/g, '');
        if (curT.length > 6 && curT.length < 48) break;
        var pT = (row.parentElement.innerText || '').replace(/\s+/g, '');
        if (pT.length >= 48) break;
        row = row.parentElement;
      }
      var rtx = (row.innerText || '').replace(/\s+/g, '');
      if (rtx.indexOf(kw) >= 0) { lastSyncedZoneKw = kw; return; }
      lastSyncedZoneKw = kw;
      tapEl(row);
      if (row !== labelEl) tapEl(labelEl);
      var pTries = 0;
      function pick() {
        pTries++;
        var best = null, bestLen = 999;
        var list = document.querySelectorAll('div,li,span,button,p,label,a');
        for (var j = 0; j < list.length; j++) {
          var c = list[j];
          if (isOwn(c) || !isVis(c)) continue;
          if (row.contains && row.contains(c)) continue;
          var ct = (c.innerText || '').replace(/\s+/g, '');
          if (!ct || ct.length > 26 || ct.indexOf('当前跑区') >= 0) continue;
          if (ct.indexOf(kw) >= 0 && ct.length <= bestLen) { best = c; bestLen = ct.length; }
        }
        if (best) {
          tapEl(best);
          if (best.parentElement) tapEl(best.parentElement);
          var clickConfirm = function () {
            var bs = document.querySelectorAll('button,div,span,a');
            for (var k = 0; k < bs.length; k++) {
              var b = bs[k];
              if (isOwn(b) || !isVis(b)) continue;
              var bt = (b.innerText || '').replace(/\s+/g, '');
              if (bt === '确定' || bt === '确认' || bt === '完成' || bt === '保存') {
                tapEl(b);
                return true;
              }
            }
            return false;
          };
          setTimeout(function () { if (!clickConfirm()) setTimeout(clickConfirm, 350); }, 250);
          toast('已自动切换跑区 · ' + kw);
          return;
        }
        if (pTries < 14) setTimeout(pick, 280);
      }
      setTimeout(pick, 320);
    }
    setTimeout(run, 250);
  }

  // ==================== UI 浮窗与控制面板 ====================
  var toastEl = null, toastTimer = null;
  function toast(msg) {
    if (!document.body) return;
    if (!toastEl) {
      toastEl = document.createElement('div');
      toastEl.style.cssText = 'position:fixed;left:50%;bottom:84px;transform:translateX(-50%);z-index:2147483646;background:#FFFFFF;color:#18181B;border:1.5px solid #C84B31;border-radius:999px;padding:10px 18px;font-size:13px;font-weight:700;box-shadow:0 8px 24px rgba(15,23,42,.14);pointer-events:none;white-space:nowrap;max-width:90vw;overflow:hidden;text-overflow:ellipsis;';
      document.body.appendChild(toastEl);
    }
    toastEl.textContent = msg;
    toastEl.style.display = 'block';
    clearTimeout(toastTimer);
    toastTimer = setTimeout(function () { toastEl.style.display = 'none'; }, 2800);
  }

  var panelEl = null, miniEl = null;
  function fmtTime(sec) {
    sec = Math.max(0, Math.round(sec));
    var m = Math.floor(sec / 60), s = sec % 60;
    return m + '分' + (s < 10 ? '0' : '') + s + '秒';
  }
  function estFinishClock(sec) {
    var d = new Date(Date.now() + sec * 1000);
    var hh = String(d.getHours()).padStart(2, '0');
    var mm = String(d.getMinutes()).padStart(2, '0');
    return hh + ':' + mm;
  }

  function refreshPanel() {
    if (!panelEl) return;
    var st = panelEl.querySelector('#cr-st');
    var btn = panelEl.querySelector('#cr-go');
    var est = panelEl.querySelector('#cr-est');
    if (st) {
      if (!state.running) {
        st.textContent = state.savedDist > 0.5 ? ('已停 · ' + (state.savedDist / 1000).toFixed(2) + ' km') : '未启动';
        st.style.background = '#EFECE6';
        st.style.color = '#66625B';
      } else if (state.standby) {
        st.textContent = state.distance > 0.5 ? ('已暂停 · ' + (state.distance / 1000).toFixed(2) + ' km') : '待命中 · 起点';
        st.style.background = '#ECF5F0';
        st.style.color = '#2A6F4E';
      } else {
        st.textContent = '跑动中 · ' + (state.distance / 1000).toFixed(2) + ' km';
        st.style.background = '#FBF0EC';
        st.style.color = '#C84B31';
      }
    }
    if (btn) {
      if (state.running && !state.standby) {
        btn.textContent = '暂停模拟';
        btn.style.background = '#C93B3B';
        btn.style.color = '#FFFFFF';
      } else if (state.running && state.standby) {
        btn.textContent = isPage1Home() ? '已完成设置 · 去点网页开始乐跑' : (state.distance > 0.5 ? '继续跑动' : '立即起跑');
        btn.style.background = '#2A6F4E';
        btn.style.color = '#FFFFFF';
      } else {
        btn.textContent = isPage1Home() ? '完成设置并锁位' : (state.savedDist > 0.5 ? '继续乐跑' : '开始乐跑');
        btn.style.background = '#C84B31';
        btn.style.color = '#FFFFFF';
      }
    }
    if (est) {
      var sec = (Math.max(0.1, Number(cfg.distKm) || 2) * 1000) / paceToSpeedMs();
      est.textContent = '预估用时 ' + fmtTime(sec) + ' · 预计 ' + estFinishClock(sec) + ' 完成';
    }
    // 动态高亮当前匹配的配速预设，未匹配时全部不高亮
    if (panelEl && panelEl.querySelectorAll) {
      var preBtns = panelEl.querySelectorAll('.cr-pre');
      for (var pi = 0; pi < preBtns.length; pi++) {
        var pb = preBtns[pi];
        var activePre = parseInt(pb.getAttribute('data-m'), 10) === cfg.paceMin
          && parseInt(pb.getAttribute('data-s'), 10) === cfg.paceSec;
        pb.style.background = activePre ? '#FBF0EC' : '#EFECE6';
        pb.style.color = activePre ? '#9F3520' : '#18181B';
        pb.style.borderColor = activePre ? '#C84B31' : '#DDD8CE';
        pb.style.fontWeight = activePre ? '700' : '600';
      }
    }
    // 同步更新第二页精简悬浮窗（含总目标/已完成指示器）
    if (miniEl) {
      var mkm = miniEl.querySelector('#cr-m-km');
      var mpct = miniEl.querySelector('#cr-m-pct');
      var mbar = miniEl.querySelector('#cr-m-bar');
      var mst = miniEl.querySelector('#cr-m-st');
      var mgo = miniEl.querySelector('#cr-m-go');
      var mck = miniEl.querySelector('#cr-m-checkin');
      var doneM = state.running ? state.distance : state.savedDist;
      var targetM = state.running && state.targetDist > 0 ? state.targetDist : (Math.max(0.1, Number(cfg.distKm) || 2) * 1000);
      var pct = Math.max(0, Math.min(100, Math.round((doneM / Math.max(1, targetM)) * 100)));
      if (mkm) mkm.textContent = (doneM / 1000).toFixed(2) + ' / ' + (targetM / 1000).toFixed(2) + ' km';
      if (mpct) mpct.textContent = pct + '%';
      if (mbar) mbar.style.width = pct + '%';
      if (mst) {
        if (state.checkIn) {
          mst.textContent = '真实定位打卡中 · 扫完点结束';
          mst.style.color = '#C93B3B';
        } else if (state.goalReached) {
          mst.textContent = '已达标 · 已锁定在终点位置';
          mst.style.color = '#C84B31';
        } else if (state.running && !state.standby) {
          var pSec = state.speed > 0.2 ? Math.round(1000 / state.speed) : (cfg.paceMin * 60 + cfg.paceSec);
          var pm = Math.floor(pSec / 60), ps = pSec % 60;
          mst.textContent = '跑动中 · ' + pm + "'" + (ps < 10 ? '0' : '') + ps + '"/km';
          mst.style.color = '#C84B31';
        } else if (state.running && state.standby) {
          mst.textContent = state.distance > 0.5
            ? ('已暂停 · ' + (state.distance / 1000).toFixed(2) + ' km')
            : '待命 · 点网页开始乐跑';
          mst.style.color = '#2A6F4E';
        } else {
          mst.textContent = state.savedDist > 0.5
            ? ('已停 · ' + (state.savedDist / 1000).toFixed(2) + ' km')
            : '未启动模拟';
          mst.style.color = '#18181B';
        }
      }
      if (mck) {
        if (state.checkIn) {
          mck.textContent = '结束打卡';
          mck.style.background = '#C93B3B';
          mck.style.color = '#FFFFFF';
        } else {
          mck.textContent = '扫脸打卡';
          mck.style.background = 'rgba(236,245,240,0.96)';
          mck.style.color = '#2A6F4E';
        }
      }
      if (mgo) {
        if (state.running && !state.standby) {
          mgo.textContent = '暂停模拟';
          mgo.style.background = '#C93B3B';
          mgo.style.color = '#FFFFFF';
        } else if ((state.running && state.standby && state.distance > 0.5) || (!state.running && state.savedDist > 0.5)) {
          mgo.textContent = '继续跑动';
          mgo.style.background = '#2A6F4E';
          mgo.style.color = '#FFFFFF';
        } else {
          mgo.textContent = '立即开跑';
          mgo.style.background = '#C84B31';
          mgo.style.color = '#FFFFFF';
        }
      }
    }
  }

  function buildUI() {
    if (!document.body || document.getElementById('cr-ios-fab')) return;
    if (!IS_RUN_PAGE) {
      // 校园网环境下访问 WebVPN 会提示「校园网用户无需使用WebVPN」，自动切到校园网直连入口
      if (IS_PORTAL) {
        var checkCampus = function () {
          var t = (document.body && document.body.innerText) || '';
          if (t.indexOf('无需使用WebVPN') >= 0 || t.indexOf('仅用于我校师生在校外登录') >= 0) {
            toast('检测到校园网 · 已自动切换一号通门户');
            setTimeout(function () {
              location.replace('https://portal.neu.edu.cn');
            }, 300);
          }
        };
        setTimeout(checkCampus, 300);
      }
      return;
    }

    // 悬浮控制球（Apple Maps 极简白瓷圆钮 + Track Clay 三线滑块）
    var fab = document.createElement('div');
    fab.id = 'cr-ios-fab';
    fab.style.cssText = 'position:fixed;right:14px;bottom:110px;width:50px;height:50px;border-radius:25px;z-index:2147483645;background:rgba(255,255,255,0.96);border:1px solid #DDD8CE;box-shadow:0 4px 14px rgba(24,24,27,.14);display:flex;align-items:center;justify-content:center;cursor:pointer;touch-action:none;user-select:none;';
    fab.innerHTML = '<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke-linecap="round"><line x1="4" y1="6.5" x2="12.5" y2="6.5" stroke="#C84B31" stroke-width="2"/><line x1="16.5" y1="6.5" x2="20" y2="6.5" stroke="#C84B31" stroke-width="2"/><circle cx="14.5" cy="6.5" r="2" fill="#FFF" stroke="#C84B31" stroke-width="2"/><line x1="4" y1="12" x2="7.5" y2="12" stroke="#18181B" stroke-width="2"/><line x1="11.5" y1="12" x2="20" y2="12" stroke="#18181B" stroke-width="2"/><circle cx="9.5" cy="12" r="2" fill="#FFF" stroke="#18181B" stroke-width="2"/><line x1="4" y1="17.5" x2="11.5" y2="17.5" stroke="#C84B31" stroke-width="2"/><line x1="15.5" y1="17.5" x2="20" y2="17.5" stroke="#C84B31" stroke-width="2"/><circle cx="13.5" cy="17.5" r="2" fill="#FFF" stroke="#C84B31" stroke-width="2"/></svg>';
    document.body.appendChild(fab);

    // 拖拽支持
    var sx = 0, sy = 0, ox = 0, oy = 0, moved = false;
    fab.addEventListener('touchstart', function (e) {
      var t = e.touches[0];
      sx = t.clientX; sy = t.clientY;
      var r = fab.getBoundingClientRect();
      ox = r.left; oy = r.top; moved = false;
    }, { passive: true });
    fab.addEventListener('touchmove', function (e) {
      var t = e.touches[0];
      var dx = t.clientX - sx, dy = t.clientY - sy;
      if (Math.abs(dx) > 6 || Math.abs(dy) > 6) moved = true;
      if (!moved) return;
      var nx = Math.max(6, Math.min(window.innerWidth - 58, ox + dx));
      var ny = Math.max(44, Math.min(window.innerHeight - 58, oy + dy));
      fab.style.left = nx + 'px';
      fab.style.top = ny + 'px';
      fab.style.right = 'auto';
      fab.style.bottom = 'auto';
    }, { passive: true });
    fab.addEventListener('click', function () {
      if (moved) return;
      if (isPage2RunMap()) {
        panelEl.style.display = 'none';
        if (miniEl.style.display === 'none') {
          var r = fab.getBoundingClientRect();
          var mw = 180, mh = 186;
          var nx = Math.max(8, Math.min(window.innerWidth - mw - 8, r.left - mw + 52));
          var ny = Math.max(48, Math.min(window.innerHeight - mh - 8, r.top - mh + 52));
          miniEl.style.left = nx + 'px';
          miniEl.style.top = ny + 'px';
          miniEl.style.display = 'block';
          fab.style.display = 'none';
        } else {
          miniEl.style.display = 'none';
          fab.style.display = 'flex';
        }
      } else {
        miniEl.style.display = 'none';
        panelEl.style.display = panelEl.style.display === 'none' ? 'block' : 'none';
      }
      refreshPanel();
    });

    // 控制面板（Track Clay 暖米灰 + 陶红）
    panelEl = document.createElement('div');
    panelEl.id = 'cr-ios-panel';
    panelEl.style.cssText = 'display:none;position:fixed;left:10px;right:10px;bottom:14px;max-height:78vh;overflow-y:auto;z-index:2147483646;background:#F6F5F1;color:#18181B;border:1.5px solid #DDD8CE;border-radius:22px;padding:16px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;box-shadow:0 16px 48px rgba(24,24,27,.18);font-size:14px;';

    var spotOpts = BUILTIN_SPOTS.map(function (s) {
      return '<option value="' + s.id + '"' + (s.id === cfg.activeSpotId ? ' selected' : '') + '>' + s.name + '</option>';
    }).join('');

    var zoneHtml = ZONES.map(function (z) {
      var chips = z.ids.map(function (id, idx) {
        var on = cfg.rfExclude.indexOf(id) >= 0;
        return '<button data-cam="' + id + '" data-zone="' + z.name + '" style="margin:4px 6px 0 0;padding:6px 10px;border-radius:10px;border:1px solid ' + (on ? '#E8A8A8' : '#DDD8CE') + ';background:' + (on ? '#FCEFEF' : '#EFECE6') + ';color:' + (on ? '#C93B3B' : '#18181B') + ';font-size:12px;font-weight:600;">' + id + '号 ' + z.labels[idx] + '</button>';
      }).join('');
      return '<div style="margin-top:8px;"><div style="font-size:12px;color:#66625B;margin-bottom:4px;">' + z.name + '跑区</div><div>' + chips + '</div></div>';
    }).join('');

    panelEl.innerHTML =
      '<div style="display:flex;align-items:center;justify-content:space-between;margin-bottom:12px;">' +
        '<span id="cr-st" style="padding:4px 10px;border-radius:999px;font-size:12px;font-weight:700;">未启动</span>' +
        '<button id="cr-close" style="background:#FFFFFF;color:#18181B;border:1px solid #DDD8CE;border-radius:999px;padding:5px 12px;font-size:12px;font-weight:600;">收起</button>' +
      '</div>' +

      '<div style="background:#FFFFFF;border:1px solid #DDD8CE;border-radius:16px;padding:12px;margin-bottom:10px;">' +
        '<div style="font-weight:700;margin-bottom:8px;color:#18181B;">操场位置</div>' +
        '<select id="cr-spot" style="width:100%;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:10px;padding:9px;font-size:14px;font-weight:600;">' + spotOpts + '</select>' +
      '</div>' +

      '<div style="background:#FFFFFF;border:1px solid #DDD8CE;border-radius:16px;padding:12px;margin-bottom:10px;">' +
        '<div style="font-weight:700;margin-bottom:8px;color:#18181B;">跑步设置</div>' +
        '<div style="display:flex;gap:6px;margin-bottom:8px;">' +
          '<button class="cr-pre" data-m="7" data-s="30" style="flex:1;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:999px;padding:6px 0;font-size:12px;font-weight:600;">慢跑 7\'30"</button>' +
          '<button class="cr-pre" data-m="6" data-s="20" style="flex:1;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:999px;padding:6px 0;font-size:12px;font-weight:600;">正常 6\'20"</button>' +
          '<button class="cr-pre" data-m="5" data-s="15" style="flex:1;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:999px;padding:6px 0;font-size:12px;font-weight:600;">快跑 5\'15"</button>' +
        '</div>' +
        '<div style="display:flex;gap:8px;align-items:center;">' +
          '<span style="color:#66625B;font-size:12px;">配速</span>' +
          '<input id="cr-pmin" type="number" value="' + cfg.paceMin + '" style="width:52px;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:8px;padding:6px;text-align:center;font-weight:700;"/>' +
          '<span style="color:#66625B;font-size:12px;">分</span>' +
          '<input id="cr-psec" type="number" value="' + cfg.paceSec + '" style="width:52px;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:8px;padding:6px;text-align:center;font-weight:700;"/>' +
          '<span style="color:#66625B;font-size:12px;">秒</span>' +
          '<span style="color:#66625B;font-size:12px;margin-left:auto;">距离</span>' +
          '<input id="cr-dist" type="number" step="0.1" value="' + cfg.distKm + '" style="width:62px;background:#EFECE6;color:#18181B;border:1px solid #DDD8CE;border-radius:8px;padding:6px;text-align:center;font-weight:700;"/>' +
          '<span style="color:#66625B;font-size:12px;">km</span>' +
        '</div>' +
        '<div id="cr-est" style="margin-top:8px;font-size:12px;color:#9F3520;font-weight:700;"></div>' +
        '<label style="display:flex;align-items:center;gap:8px;margin-top:10px;font-size:13px;color:#18181B;">' +
          '<input id="cr-wt" type="checkbox"' + (cfg.webTrigger ? ' checked' : '') + '/> 网页开始乐跑作为起跑触发' +
        '</label>' +
      '</div>' +

      '<div style="background:#FFFFFF;border:1px solid #DDD8CE;border-radius:16px;padding:12px;margin-bottom:12px;">' +
        '<div style="font-weight:700;color:#18181B;">点位过滤 · 点击屏蔽故障摄像头</div>' +
        zoneHtml +
      '</div>' +

      '<div style="display:flex;gap:8px;">' +
        '<button id="cr-go" style="flex:1;padding:13px;border:none;border-radius:999px;font-size:15px;font-weight:700;background:#C84B31;color:#FFFFFF;">开始乐跑</button>' +
        '<button id="cr-add500" style="padding:13px 16px;border:1px solid #DDD8CE;border-radius:999px;font-size:14px;font-weight:700;background:#FFFFFF;color:#18181B;white-space:nowrap;">+500m</button>' +
      '</div>';

    document.body.appendChild(panelEl);

    // 第二页精简透明悬浮窗（Track Clay 陶红配色）
    miniEl = document.createElement('div');
    miniEl.id = 'cr-ios-mini';
    miniEl.style.cssText = 'display:none;position:fixed;left:12px;top:170px;width:192px;z-index:2147483646;background:transparent;border:1.5px solid rgba(200,75,49,0.72);border-radius:18px;padding:10px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;box-sizing:border-box;';
    miniEl.innerHTML =
      '<div style="background:rgba(255,255,255,0.95);border-radius:12px;padding:7px 10px;margin-bottom:6px;box-shadow:0 2px 8px rgba(0,0,0,.08);">' +
        '<div style="display:flex;justify-content:space-between;align-items:center;font-size:11.5px;font-weight:700;margin-bottom:5px;">' +
          '<span id="cr-m-km" style="color:#18181B;">0.00 / 2.00 km</span>' +
          '<span id="cr-m-pct" style="color:#C84B31;">0%</span>' +
        '</div>' +
        '<div style="height:5px;border-radius:999px;background:#EFECE6;overflow:hidden;">' +
          '<div id="cr-m-bar" style="height:100%;width:0%;border-radius:999px;background:linear-gradient(90deg,#C84B31,#9F3520);transition:width .25s;"></div>' +
        '</div>' +
      '</div>' +
      '<div id="cr-m-st" style="background:rgba(255,255,255,0.94);color:#18181B;border-radius:999px;padding:5px 10px;font-size:12px;font-weight:700;text-align:center;margin-bottom:8px;white-space:nowrap;overflow:hidden;text-overflow:ellipsis;box-shadow:0 2px 8px rgba(0,0,0,.08);">待命 · 点网页开始乐跑</div>' +
      '<button id="cr-m-go" style="width:100%;height:36px;border:none;border-radius:999px;font-size:13px;font-weight:700;background:#C84B31;color:#FFFFFF;">立即开跑</button>' +
      '<button id="cr-m-add500" style="width:100%;height:34px;margin-top:6px;border:1px solid #DDD8CE;border-radius:999px;font-size:13px;font-weight:700;background:rgba(255,255,255,0.95);color:#18181B;">+500m</button>' +
      '<button id="cr-m-checkin" style="width:100%;height:34px;margin-top:6px;border:1px solid #2A6F4E;border-radius:999px;font-size:13px;font-weight:700;background:rgba(236,245,240,0.96);color:#2A6F4E;">扫脸打卡</button>' +
      '<div style="display:flex;gap:5px;margin-top:6px;">' +
        '<button id="cr-m-stop" style="flex:1;height:32px;border:1px solid #E8A8A8;border-radius:999px;font-size:12px;font-weight:700;background:rgba(255,255,255,0.94);color:#C93B3B;">停止</button>' +
        '<button id="cr-m-ref" style="flex:1;height:32px;border:1px solid #DDD8CE;border-radius:999px;font-size:12px;font-weight:600;background:rgba(255,255,255,0.94);color:#18181B;">刷新</button>' +
        '<button id="cr-m-close" style="flex:1;height:32px;border:1px solid #DDD8CE;border-radius:999px;font-size:12px;font-weight:600;background:rgba(255,255,255,0.94);color:#18181B;">收起</button>' +
      '</div>';
    document.body.appendChild(miniEl);

    function closeAllPopups() {
      if (panelEl) panelEl.style.display = 'none';
      if (miniEl) miniEl.style.display = 'none';
      if (fab) fab.style.display = 'flex';
    }

    miniEl.querySelector('#cr-m-go').onclick = function () {
      if (state.running && !state.standby) pauseRun();
      else if (state.running && state.standby) beginMove();
      else startRun(false);
    };
    miniEl.querySelector('#cr-m-add500').onclick = function () {
      cfg.distKm = Math.round(((Number(cfg.distKm) || 2.0) + 0.5) * 10) / 10;
      if (state.running) {
        state.targetDist = (state.targetDist > 0 ? state.targetDist : state.distance) + 500;
        if (state.goalReached) {
          state.goalReached = false;
          state.standby = false;
          state.lastTick = Date.now();
        }
      }
      var dInp = panelEl.querySelector('#cr-dist');
      if (dInp) dInp.value = cfg.distKm;
      saveCfg();
      refreshPanel();
      toast('已加跑 500m · 新目标 ' + cfg.distKm.toFixed(1) + ' km');
    };
    var mckBtn = miniEl.querySelector('#cr-m-checkin');
    if (mckBtn) {
      mckBtn.onclick = function () {
        if (state.checkIn) {
          endCheckIn();
        } else {
          if (!state.running) {
            toast('请先开始乐跑后再使用扫脸打卡');
            return;
          }
          showCheckInConfirmModal();
        }
      };
    }
    var mStopBtn = miniEl.querySelector('#cr-m-stop');
    if (mStopBtn) {
      mStopBtn.onclick = function () {
        stopRun(false, true);
        closeAllPopups();
      };
    }
    miniEl.querySelector('#cr-m-ref').onclick = function () {
      closeAllPopups();
      location.reload();
    };
    miniEl.querySelector('#cr-m-close').onclick = closeAllPopups;

    panelEl.querySelector('#cr-close').onclick = closeAllPopups;
    // 点击/轻触面板外部空白区域自动收起回悬浮球
    var collapseIfOutside = function (ev) {
      var panelOpen = panelEl && panelEl.style.display !== 'none';
      var miniOpen = miniEl && miniEl.style.display !== 'none';
      if (!panelOpen && !miniOpen) return;
      var t = ev && ev.target;
      if (!t) return;
      if ((panelEl && panelEl.contains && panelEl.contains(t)) || t === panelEl) return;
      if ((miniEl && miniEl.contains && miniEl.contains(t)) || t === miniEl) return;
      if ((fab && fab.contains && fab.contains(t)) || t === fab) return;
      closeAllPopups();
    };
    document.addEventListener('touchstart', collapseIfOutside, { passive: true, capture: true });
    document.addEventListener('click', collapseIfOutside, true);
    panelEl.querySelector('#cr-go').onclick = function () {
      if (isPage1Home()) {
        startRun(false);
        panelEl.style.display = 'none';
        autoSyncRunZone(targetZoneKw(), true);
        return;
      }
      if (state.running && !state.standby) pauseRun();
      else if (state.running && state.standby) beginMove();
      else startRun(false);
    };
    panelEl.querySelector('#cr-add500').onclick = function () {
      cfg.distKm = Math.round(((Number(cfg.distKm) || 2.0) + 0.5) * 10) / 10;
      if (state.running) {
        state.targetDist = (state.targetDist > 0 ? state.targetDist : state.distance) + 500;
      }
      var dInp = panelEl.querySelector('#cr-dist');
      if (dInp) dInp.value = cfg.distKm;
      saveCfg();
      refreshPanel();
      toast('目标距离已 +500m · 当前 ' + cfg.distKm.toFixed(1) + ' km');
    };
    panelEl.querySelector('#cr-spot').onchange = function (e) {
      cfg.activeSpotId = e.target.value;
      saveCfg();
      if (state.running) {
        updateCoordsAt(state.distance, false);
        notifyWatchers();
      }
      toast('已切换操场 · ' + activeSpot().name);
    };
    panelEl.querySelector('#cr-pmin').oninput = function (e) { cfg.paceMin = Math.max(2, Math.min(20, parseInt(e.target.value, 10) || 6)); saveCfg(); refreshPanel(); };
    panelEl.querySelector('#cr-psec').oninput = function (e) { cfg.paceSec = Math.max(0, Math.min(59, parseInt(e.target.value, 10) || 0)); saveCfg(); refreshPanel(); };
    panelEl.querySelector('#cr-dist').oninput = function (e) { cfg.distKm = Math.max(0.2, Math.min(30, parseFloat(e.target.value) || 2)); saveCfg(); refreshPanel(); };
    panelEl.querySelector('#cr-wt').onchange = function (e) { cfg.webTrigger = !!e.target.checked; saveCfg(); };

    var pres = panelEl.querySelectorAll('.cr-pre');
    for (var i = 0; i < pres.length; i++) {
      pres[i].onclick = function () {
        cfg.paceMin = parseInt(this.getAttribute('data-m'), 10);
        cfg.paceSec = parseInt(this.getAttribute('data-s'), 10);
        panelEl.querySelector('#cr-pmin').value = cfg.paceMin;
        panelEl.querySelector('#cr-psec').value = cfg.paceSec;
        saveCfg();
        refreshPanel();
      };
    }

    var cams = panelEl.querySelectorAll('[data-cam]');
    for (var j = 0; j < cams.length; j++) {
      cams[j].onclick = function () {
        var id = this.getAttribute('data-cam');
        var zName = this.getAttribute('data-zone');
        var idx = cfg.rfExclude.indexOf(id);
        if (idx >= 0) {
          cfg.rfExclude.splice(idx, 1);
          this.style.borderColor = '#E6EAEF';
          this.style.background = '#F5F7FA';
          this.style.color = '#1F242D';
        } else {
          var zoneObj = ZONES.filter(function (z) { return z.name === zName; })[0];
          var blockedInZone = zoneObj.ids.filter(function (cid) { return cfg.rfExclude.indexOf(cid) >= 0; }).length;
          if (zoneObj.ids.length - (blockedInZone + 1) < 2) {
            toast(zName + '跑区至少保留 2 个点位');
            return;
          }
          cfg.rfExclude.push(id);
          this.style.borderColor = '#FE4A49';
          this.style.background = '#FE4A49';
          this.style.color = '#FFFFFF';
        }
        if (window.RF) window.RF.EX = cfg.rfExclude.slice();
        saveCfg();
      };
    }

    refreshPanel();
    checkInitialPageRedirect();
    showOnceGuideModal();
    // 监听 SPA 路由切换（仅记录首页地址与第二页待命，不再跳转）
    setInterval(watchSpaRoute, 800);
  }

  function showCheckInConfirmModal() {
    if (!document.body) return;
    var old = document.getElementById('cr-checkin-mask');
    if (old && old.parentNode) old.parentNode.removeChild(old);
    var mask = document.createElement('div');
    mask.id = 'cr-checkin-mask';
    mask.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(15,23,42,.52);display:flex;align-items:center;justify-content:center;padding:20px;box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,sans-serif;';
    mask.innerHTML =
      '<div style="width:100%;max-width:320px;background:#FFFFFF;border-radius:20px;padding:22px 20px 18px;box-shadow:0 20px 50px rgba(15,23,42,.26);box-sizing:border-box;">' +
        '<div style="font-size:17px;font-weight:800;color:#1F242D;margin-bottom:10px;">扫脸打卡提示</div>' +
        '<div style="font-size:13.5px;line-height:1.65;color:#3F4756;margin-bottom:18px;">请确保自己在操场内，开启后将临时切换为真实定位用于扫脸打卡，打卡完成后请点击结束打卡继续跑动。</div>' +
        '<div style="display:flex;gap:10px;">' +
          '<button id="cr-ck-cancel" style="flex:1;padding:11px 0;border:none;border-radius:12px;background:#F2F5F8;color:#1F242D;font-size:14.5px;font-weight:700;cursor:pointer;">取消</button>' +
          '<button id="cr-ck-ok" style="flex:1;padding:11px 0;border:none;border-radius:12px;background:#EDBA37;color:#FFFFFF;font-size:14.5px;font-weight:800;cursor:pointer;">开启</button>' +
        '</div>' +
      '</div>';
    guideModalEl = mask;
    document.body.appendChild(mask);
    var closeCk = function () {
      if (mask.parentNode) mask.parentNode.removeChild(mask);
      if (guideModalEl === mask) guideModalEl = null;
    };
    mask.querySelector('#cr-ck-cancel').onclick = closeCk;
    mask.querySelector('#cr-ck-ok').onclick = function () {
      closeCk();
      startCheckIn();
    };
  }

  function showOnceGuideModal() {
    if (!IS_RUN_PAGE || !document.body) return;
    if (isPage2RunMap() && !isSetupReady()) return;
    var GUIDE_KEY = 'cr_ios_guide_seen_v2';
    try {
      if (localStorage.getItem(GUIDE_KEY) === '1') return;
    } catch (e) { return; }

    var mask = document.createElement('div');
    mask.id = 'cr-guide-mask';
    mask.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(15,23,42,.56);display:flex;align-items:center;justify-content:center;padding:20px;box-sizing:border-box;font-family:-apple-system,BlinkMacSystemFont,sans-serif;';

    function renderStep1Risk() {
      var left = 3;
      mask.innerHTML =
        '<div style="width:100%;max-width:340px;background:#FFFFFF;border-radius:20px;padding:22px 20px 18px;box-shadow:0 20px 50px rgba(15,23,42,.26);box-sizing:border-box;">' +
          '<div style="font-size:17px;font-weight:800;color:#FE4A49;margin-bottom:12px;">检测与风控重要提示</div>' +
          '<div style="font-size:13.5px;line-height:1.68;color:#3F4756;max-height:58vh;overflow-y:auto;">' +
            '<p style="margin:0 0 10px;">1. 没有任何模拟定位或脚本方案能够保证绝对不被检测。</p>' +
            '<p style="margin:0 0 10px;">2. 目标网页代码部署在学校服务器上，随时可能热更新前端或服务端风控策略，例如检测定位与接口重写、异常配速、短时间跨校区、后续接入传感器校验等。</p>' +
            '<p style="margin:0 0 10px;">3. 即使触发风控或环境检测，也可能以静默上报方式记录而不会在页面上弹窗报错。</p>' +
            '<p style="margin:0;">4. 请勿将本插件视为绝对安全的方案，务必遵守学校规章制度，一切使用后果由本人自行承担。</p>' +
          '</div>' +
          '<button id="cr-risk-ok" disabled style="width:100%;margin-top:16px;padding:12px 0;border:none;border-radius:13px;background:#F2F5F8;color:#7A8494;font-size:14.5px;font-weight:700;cursor:not-allowed;">请仔细阅读 · 3 秒后可确定</button>' +
        '</div>';
      var btn = mask.querySelector('#cr-risk-ok');
      var timer = setInterval(function () {
        if (!btn) { clearInterval(timer); return; }
        left--;
        if (left <= 0) {
          clearInterval(timer);
          btn.disabled = false;
          btn.textContent = '我已知晓风险，继续';
          btn.style.background = '#EDBA37';
          btn.style.color = '#FFFFFF';
          btn.style.cursor = 'pointer';
          btn.onclick = renderStep2Guide;
        } else {
          btn.textContent = '请仔细阅读 · ' + left + ' 秒后可确定';
        }
      }, 1000);
    }

    function renderStep2Guide() {
      mask.innerHTML =
        '<div style="width:100%;max-width:340px;background:#FFFFFF;border-radius:20px;padding:22px 20px 18px;box-shadow:0 20px 50px rgba(15,23,42,.26);box-sizing:border-box;">' +
          '<div style="font-size:17px;font-weight:800;color:#1F242D;margin-bottom:12px;">安全提示与使用说明</div>' +
          '<div style="font-size:13.5px;line-height:1.68;color:#3F4756;max-height:58vh;overflow-y:auto;">' +
            '<p style="margin:0 0 10px;">1. 本插件仅限学习研究与测试用途，请遵守学校相关规章制度，合理合规使用，因违规使用造成的一切后果由本人自行承担。</p>' +
            '<p style="margin:0 0 10px;">2. 隐私说明：本插件不会读取、记录或上传你的校园网账号与密码，所有设置仅保存在本机浏览器本地。</p>' +
            '<p style="margin:0 0 10px;">3. 点位过滤：每个跑区请至少保留 2 个可用摄像头点位，否则系统会判定不在跑区内。</p>' +
            '<p style="margin:0 0 10px;">4. 使用流程：先在第一页点悬浮球选好操场、配速、距离与点位过滤，点「完成设置并锁位」，再点网页「开始乐跑」进入地图页；进入地图页后再点网页「开始乐跑」正式逆时针起跑。</p>' +
            '<p style="margin:0;">5. 开源仓库与更新：<a href="https://github.com/laih1/NEU-CampusRun" target="_blank" rel="noopener noreferrer" style="color:#0E7490;font-weight:700;text-decoration:underline;">github.com/laih1/NEU-CampusRun</a></p>' +
          '</div>' +
          '<button id="cr-guide-ok" style="width:100%;margin-top:16px;padding:12px 0;border:none;border-radius:13px;background:#EDBA37;color:#FFFFFF;font-size:15px;font-weight:800;cursor:pointer;">我已知晓，开始使用</button>' +
        '</div>';
      mask.querySelector('#cr-guide-ok').onclick = function () {
        try { localStorage.setItem(GUIDE_KEY, '1'); } catch (e) {}
        if (mask.parentNode) mask.parentNode.removeChild(mask);
        guideModalEl = null;
      };
    }

    guideModalEl = mask;
    document.body.appendChild(mask);
    renderStep1Risk();
  }

  // 自动检查脚本更新（发现新版本时弹窗提醒）
  var SCRIPT_VER = '1.1.0';
  function cmpVer(a, b) {
    var pa = String(a || '0').split('.'), pb = String(b || '0').split('.');
    for (var i = 0; i < Math.max(pa.length, pb.length); i++) {
      var va = parseInt(pa[i] || '0', 10) || 0, vb = parseInt(pb[i] || '0', 10) || 0;
      if (va !== vb) return va > vb ? 1 : -1;
    }
    return 0;
  }
  function checkScriptUpdate() {
    if (!IS_RUN_PAGE || typeof fetch !== 'function') return;
    var ts = Math.floor(Date.now() / 60000);
    var urls = [
      'https://cdn.jsdelivr.net/gh/laih1/NEU-CampusRun@main/version.json?t=' + ts,
      'https://ghproxy.net/https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/version.json?t=' + ts,
      'https://gh-proxy.com/https://raw.githubusercontent.com/laih1/NEU-CampusRun/main/version.json?t=' + ts
    ];
    function tryIdx(i) {
      if (i >= urls.length) return;
      fetch(urls[i], { cache: 'no-store' }).then(function (r) {
        if (!r.ok) throw new Error('http');
        return r.json();
      }).then(function (d) {
        if (!d || !d.iosScriptVersion) return;
        var ignored = '';
        try { ignored = localStorage.getItem('cr_ios_ignore_ver') || ''; } catch (e) {}
        if (cmpVer(d.iosScriptVersion, SCRIPT_VER) > 0 && d.iosScriptVersion !== ignored) {
          var m = document.createElement('div');
          m.style.cssText = 'position:fixed;inset:0;z-index:2147483647;background:rgba(24,24,27,.48);display:flex;align-items:center;justify-content:center;padding:20px;font-family:-apple-system,BlinkMacSystemFont,sans-serif;';
          m.innerHTML =
            '<div style="width:100%;max-width:320px;background:#FFFFFF;border-radius:20px;padding:20px;box-shadow:0 20px 50px rgba(0,0,0,.22);color:#18181B;">' +
              '<div style="font-size:16px;font-weight:800;margin-bottom:6px;">发现新版本 v' + d.iosScriptVersion + '</div>' +
              '<div style="font-size:13px;line-height:1.6;color:#66625B;white-space:pre-line;margin-bottom:14px;">' + (d.releaseNotes || '优化体验并修复已知问题') + '</div>' +
              '<a href="' + (d.iosScriptUrl || 'https://github.com/laih1/NEU-CampusRun/releases/latest') + '" target="_blank" rel="noopener" style="display:block;text-align:center;padding:11px 0;border-radius:999px;background:#C84B31;color:#FFFFFF;font-size:14px;font-weight:700;text-decoration:none;margin-bottom:8px;">前往更新脚本</a>' +
              '<div style="display:flex;gap:8px;">' +
                '<button id="cr-upd-ign" style="flex:1;padding:9px 0;border:none;border-radius:999px;background:#EFECE6;color:#66625B;font-size:12.5px;font-weight:600;">忽略此版</button>' +
                '<button id="cr-upd-cls" style="flex:1;padding:9px 0;border:none;border-radius:999px;background:#EFECE6;color:#18181B;font-size:12.5px;font-weight:600;">稍后再说</button>' +
              '</div>' +
            '</div>';
          document.body.appendChild(m);
          m.querySelector('#cr-upd-ign').onclick = function () {
            try { localStorage.setItem('cr_ios_ignore_ver', d.iosScriptVersion); } catch (e) {}
            if (m.parentNode) m.parentNode.removeChild(m);
          };
          m.querySelector('#cr-upd-cls').onclick = function () {
            if (m.parentNode) m.parentNode.removeChild(m);
          };
        }
      }).catch(function () { tryIdx(i + 1); });
    }
    setTimeout(function () { tryIdx(0); }, 400);
  }

  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', function () { buildUI(); checkScriptUpdate(); }, { once: true });
  } else {
    buildUI();
    checkScriptUpdate();
  }
  } // end crPageMain
})();
