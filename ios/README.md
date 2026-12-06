# CampusRun iOS 双方案说明

本目录包含两种可在 iPhone / iPad 上运行的方案，均采用 **网页定位接管**（无需越狱、无需连接电脑开开发者定位），并内置三大操场逆时针模拟轨迹、跑区自动同步与摄像头点位过滤。

> **风险提示**：没有任何模拟定位或脚本方案能保证绝对不被检测，目标网页与服务端随时可能静默更新风控策略。请仅用于学习研究与技术测试，遵守学校规章制度，风险自担。

---

## 方案一：Safari 油猴脚本版（免签名、永不过期，推荐）

文件：`safari/CampusRun-iOS.user.js`

### 安装步骤
1. 在 iPhone / iPad 的 App Store 搜索并安装免费扩展 **Userscripts** 或 **Stay**。
2. 前往「设置 → Safari 浏览器 → 扩展」（iOS 18 在「设置 → App → Safari 浏览器 → 扩展」），开启对应扩展并允许访问所有网站。
3. 把 `CampusRun-iOS.user.js` 发送到手机，导入到 Userscripts 或 Stay 中并启用。
4. 用 **Safari** 进入东大校园乐跑第一页（校园网走 `portal.neu.edu.cn` 一号通，校外走 WebVPN），首次打开阅读 3 秒风控提示与使用说明后，点右下角暖琥珀渐变悬浮球即可设置操场、配速、距离与点位过滤。
5. 点击 **完成设置并锁位** 后脚本会自动同步网页当前跑区；进入第二页地图页点「开始乐跑」正式起跑，悬浮窗顶部实时显示 `已完成 / 总目标 km` 进度条，点空白区域自动收起。
6. 跑步期间请保持 Safari 在前台亮屏。

---

## 方案二：独立 iOS App（GitHub Actions 云端打包 `.ipa`）

目录：`app/`，工作流：`../.github/workflows/build-ios.yml`

### 获取 `.ipa` 安装包（免费，无需 Mac）
1. 直接在本仓库右侧 **Releases** 下载已打好的 `CampusRun-v1.0-unsigned.ipa`；
2. 或点击仓库右上角 **Fork**，进入你仓库顶部的 **Actions → Build CampusRun iOS IPA → Run workflow**，等待 2–3 分钟后在底部 **Artifacts** 下载 `CampusRun-v1.0-unsigned-ipa` 并解压。

### 安装到 iPhone（Sideloadly 自签）
1. 电脑下载安装 **Sideloadly**（Windows 需先装苹果官网版 iTunes 与 iCloud），用数据线连接 iPhone 并点「信任此电脑」。
2. 把 `CampusRun-v1.0-unsigned.ipa` 拖入 Sideloadly，输入你的 Apple ID 点击 **Start** 安装。
3. 安装完成后，在 iPhone「设置 → 通用 → VPN 与设备管理」信任证书，并在「设置 → 隐私与安全性 → 开发者模式」开启开发者模式重启即可使用。
4. 免费 Apple ID 自签有效期为 **7 天**，到期后重新用 Sideloadly 覆盖点一次 Start 即可续签（也可改用 **SideStore** 在手机端续签）。
