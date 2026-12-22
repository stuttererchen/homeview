<div align="center">

<img src="docs/brand/icon.png" width="96" alt="HomeView 图标">

# HomeView

**给安卓中控屏与门禁屏的一块干净智能家居面板。**

参照 Apple Home 与 StandBy 做的纯原生 Android Home Assistant 墙面中控：没有 WebView 卡顿，没有广告与臃肿壳子，只有顺滑的家居控制、StandBy 息屏待机与实时活动。<br>
适合聚点 M10 等安卓壁挂中控屏、室内可视对讲门禁分机，也能装在旧安卓平板与床头副屏上。不用 root，不动原厂门禁与系统应用，开机自动进入，随时能切回原厂门禁或一键还原。

**中文** · [English](README.en.md)

<a href="https://github.com/stuttererchen/homeview/releases/latest"><img alt="下载 APK" src="https://img.shields.io/badge/%E4%B8%8B%E8%BD%BD%20APK-34a853?style=for-the-badge&logo=android&logoColor=white"></a>
<a href="#安装"><img alt="安装" src="https://img.shields.io/badge/%E5%AE%89%E8%A3%85-d97757?style=for-the-badge&logo=gnubash&logoColor=white"></a>
<a href="#adapt"><img alt="适配机型" src="https://img.shields.io/badge/%E9%80%82%E9%85%8D%E6%9C%BA%E5%9E%8B-1f6feb?style=for-the-badge&logo=homeassistant&logoColor=white"></a>

<a href="https://github.com/stuttererchen/homeview/releases/latest"><img alt="版本" src="https://img.shields.io/github/v/release/stuttererchen/homeview?style=flat-square&label=%E7%89%88%E6%9C%AC&color=2997ff"></a>
<a href="LICENSE"><img alt="许可证 MIT" src="https://img.shields.io/badge/%E8%AE%B8%E5%8F%AF%E8%AF%81-MIT-555555?style=flat-square"></a>
<img alt="Android 8.0+" src="https://img.shields.io/badge/Android-8.0%2B-3ddc84?style=flat-square&logo=android&logoColor=white">
<img alt="APK 1.37 MB" src="https://img.shields.io/badge/APK-1.37%20MB-41bdf5?style=flat-square&logo=homeassistant&logoColor=white">

![HomeView 主页（日间松绿主题）](site/img/home.jpg)

| 日间模式（松绿主题） | 夜间模式（杏棕夜色） |
|:---:|:---:|
| <img src="site/img/home.jpg" alt="HomeView 日间主页"> | <img src="site/img/home-night.jpg" alt="HomeView 夜间主页"> |

</div>

## 功能

<p align="center">
  <img src="site/img/standby-widgets.jpg" width="49%" alt="StandBy 息屏待机与小组件">
  <img src="site/img/control-center.jpg" width="49%" alt="右上角下拉控制中心">
</p>

- **纯原生零 WebView，老硬件照样 60 帧**：零第三方依赖、仅 **1.37 MB** APK，直连 Home Assistant WebSocket（同时支持 `ws://` 与 `wss://`）。专门针对中控屏常见的 PowerVR / 低配四核芯片优化，零离屏 GPU 层泄漏（`Layers Total: 0.00 KB`），开机秒进、7×24 小时常亮不卡顿。
- **开箱自动发现 + 兼容 Lovelace 仪表盘**：首次打开填入 Home Assistant 地址和长期访问令牌（Token）即可自动发现全屋灯光、空调、窗帘、门锁、温湿度、空气净化器、扫地机、媒体播放器与场景；如果你已在 HA 里排好标准 Lovelace 或 Bubble Card 仪表盘，也会自动同步渲染，横屏 3 列、竖屏 / 方形屏自动切 2 列。
- **StandBy 息屏待机与实时活动**：支持系统级 Android DreamService 屏保，也能在应用内顶部下拉或空闲自动进入。左侧显示大字时钟、公历与原生农历日期、室内外温湿度与 PM2.5；右侧堆叠呈现场景、照明、窗帘、空调状态，以及正在运行的扫地机、电视/音箱实时活动——点卡片直接唤醒跳进对应设备详情页。
- **右上角控制中心与 4 套主题**：下拉即可调屏幕亮度、本机媒体音量、切换自动/日间/夜间模式，在「杏棕 / 松绿 / 酒红 / 霜蓝」4 套配色间一键切换，支持一键重载面板、打开 Wi-Fi / 系统设置，以及随时修改 HA 连接。
- **保留原厂门禁与桌面**：不卸载、不停用任何系统或门禁对讲应用。控制中心内置「原厂门禁/应用」入口，可随时切回原厂门禁接听呼叫、远程开单元门；长按还能把原厂门禁 App 设为默认置顶入口。
- **精细设备详情与自适应照明**：长按或点击设备卡片打开悬浮液态玻璃详情页，支持灯光亮度/色温/RGB/Adaptive Lighting 自适应照明圆点、空调模式与风速、窗帘开合百分比、智能门锁状态、媒体播放与音量控制。
- **人体雷达调光与机身实体按键**：自动识别 HA 内人体存在传感器与光照传感器，无人时自动降亮、人来或触屏瞬间回亮；支持通过 `panel_profile` 将聚点 M10 等墙面中控屏的机身物理按键绑定到任意 HA 实体或场景，并带清脆的本地合成提示音。

<p align="center">
  <img src="site/img/room-kitchen.jpg" width="49%" alt="房间分页与设备状态卡片">
  <img src="site/img/device-detail.jpg" width="49%" alt="悬浮设备详情弹窗">
</p>

## 安装

不用 root，不动系统应用，随时能还原。电脑和中控屏 / 门禁屏连同一个局域网（或用数据线直连）。

### 1. 打开设备的 ADB 调试

| 设备类型 | 怎么打开 |
|---|---|
| **聚点（Judian）M10 等背景音乐中控屏** | 设置 → 关于本机 → 连点「版本号」进入开发者选项，打开「USB 调试」与「网络 ADB 调试」 |
| **通用 Android 8–14 平板 / 壁挂屏** | 设置 → 关于设备 → 连点「版本号」7 次，再到 开发者选项 打开「USB 调试」或「无线调试」 |
| **立林 / 狄耐克 / 冠林等安卓门禁屏** | 进入设备「工程设置」开启 ADB 或未知来源安装，或通过主板预留调试 USB 口连接电脑 |
| **涂鸦 / 欧瑞博等工程中控屏** | 在「设置 → 关于」连点版本号，或接底部/背部 USB 口开启 ADB |

设备的 IP 一般在「设置 → WLAN / 网络」里可以看到。Android 11+ 只有「无线调试」没有明文 5555 端口时，先 `adb pair <配对IP:端口> <6位配对码>` 再 `adb connect <无线调试主端口>`，连上后运行一次 `adb tcpip 5555` 即可固定端口。更细的分品牌说明见 [docs/devices/adb-by-brand.md](docs/devices/adb-by-brand.md)。

### 2. 安装

**让 Agent 装（推荐）**：把下面这段直接发给能在电脑上运行命令的 AI Agent（Claude Code、Codex、WorkBuddy、Trae、豆包电脑版等）：

```text
请帮我把开源中控面板 HomeView 装到我的安卓中控屏/门禁屏上，并连接 Home Assistant。
设备 IP：<设备IP>
Home Assistant 地址：<例如 http://192.168.1.10:8123，可稍后在屏幕里填>
Home Assistant 长期访问令牌：<Token，可稍后在屏幕里填>

安装说明在这里：https://raw.githubusercontent.com/stuttererchen/homeview/main/site/agent.md

请先完整读完安装说明再动手，然后在我的电脑上亲自运行命令，不要只把步骤告诉我。
绝对不要卸载或停用原厂门禁/系统应用，重启设备前先问我，也不要点击或开关我家里真实的灯具与设备。
最后按说明里的「验收」，把 5 条验收命令的原始输出原样贴给我。
```

**一行命令（macOS / Linux）**：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=192.168.1.50 bash
```

想在安装的同时顺便把 Home Assistant 地址和 Token 一起写进去（省去在小屏幕上打字）：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh \
  | PANEL=192.168.1.50 HA_URL=http://192.168.1.10:8123 HA_TOKEN=<你的Token> bash
```

如果设备是竖屏或固件不让装桌面类 App，可以加上参数：

```bash
# 竖屏设备
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh \
  | PANEL=192.168.1.50 ORIENTATION=portrait bash

# 固件拒装桌面类 App 或不想替换原厂门禁桌面（仅作为普通全屏应用安装）
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh \
  | PANEL=192.168.1.50 bash -s app
```

**手动 ADB**：先从 [Releases](https://github.com/stuttererchen/homeview/releases/latest) 下载 `homeview-standard.apk`，再运行：

```bash
adb connect 192.168.1.50:5555
adb install -r homeview-standard.apk
adb shell appops set io.github.stuttererchen.homeview SYSTEM_ALERT_WINDOW allow
adb shell appops set io.github.stuttererchen.homeview WRITE_SETTINGS allow
adb shell cmd package set-home-activity io.github.stuttererchen.homeview/.MainActivity
adb shell settings put secure screensaver_enabled 1
adb shell settings put secure screensaver_components io.github.stuttererchen.homeview/.StandbyDreamService
adb shell am start -n io.github.stuttererchen.homeview/.MainActivity
adb shell cmd package compile -m speed -f io.github.stuttererchen.homeview
```

最后一条 `cmd package compile` 会把字节码提前 AOT 编译为本地机器码，老芯片上流畅度提升非常明显（运行需要十几秒）。

**U 盘 / 文件管理器直接安装（不用电脑）**：下载下方 APK 拷进设备直接点开安装。

| 下载 | 用在 |
|---|---|
| [homeview-standard.apk](https://github.com/stuttererchen/homeview/releases/latest/download/homeview-standard.apk) | Android 8.0 及以上，完整版（支持设为默认主屏幕与 StandBy 屏保），先装这个 |
| [homeview-app.apk](https://github.com/stuttererchen/homeview/releases/latest/download/homeview-app.apk) | 固件不允许安装第三方桌面类 App，或只想保留原厂门禁为主桌面、按需打开 HomeView 时 |

### 3. 连接 Home Assistant

1. 在 Home Assistant 网页端左下角点击你的头像 → **安全（Security）** → 最下方 **长期访问令牌（Long-Lived Access Tokens）** → 创建一个新令牌并复制。
2. 首次打开 HomeView 会自动弹出「连接 Home Assistant」向导，填入局域网地址（支持 `http://` 和 `https://`）和令牌，点「测试连接」通过后点「保存并连接」即可。
3. 也可以随时在电脑端通过 ADB 一键推送（适合不方便屏幕打字的墙面屏）：
   ```bash
   adb shell am broadcast \
     -a io.github.stuttererchen.homeview.CONFIG \
     -n io.github.stuttererchen.homeview/.ConfigReceiver \
     --es ha_url "http://192.168.1.10:8123" \
     --es ha_token "<你的Token>"
   ```
4. **仪表盘路径（可选）**：留空时自动读取你的 HA 默认 Lovelace 仪表盘；如果你的 HA 使用自动生成仪表盘而未手写配置，HomeView 会自动按设备类型生成「首页 / 灯光 / 设备 / 影音」多分页控制面板，真正零配置可用。

### 4. 还原

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/restore.sh | PANEL=192.168.1.50 bash
```

想顺便卸载 HomeView，在最后加上 `-- --uninstall`：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/restore.sh | PANEL=192.168.1.50 bash -s -- --uninstall
```

### 常见问题

- **装上之后，原厂门禁来电、楼下呼叫、开单元门和原来的桌面还在吗？**
  都在。HomeView 绝不卸载或停用任何原厂系统与对讲服务。来电时原厂对讲界面照常弹出；平时想主动进原厂门禁查看监控或开锁，只需从右上角下拉控制中心 → 点击「原厂门禁/应用」即可一键切回（长按可设为默认置顶入口）。
- **门禁屏固件拒绝安装桌面类 App 怎么办？**
  安装 [homeview-app.apk](https://github.com/stuttererchen/homeview/releases/latest/download/homeview-app.apk)，它不包含 `CATEGORY_HOME` 声明，可绕过桌面白名单校验作为全屏中控 App 运行。
- **我的屏是竖屏或方形 86 屏，界面会挤在一起吗？**
  不会。在配置向导里选「竖屏」或「自动」，网格会自动按屏幕宽度切换为 2 列（宽横屏为 3 列，超小屏为 1 列）。
- **拉亮度条没反应、拉到底直接黑屏或亮度不对？**
  不同中控屏的硬件背光范围不同（例如通用 Android 是 `10..255`，聚点 M10 是 `7..205`）。通过 `panel_profile` 调整 `minBrightness` / `maxBrightness` 即可，见 [docs/PANEL_PROFILE.md](docs/PANEL_PROFILE.md)。
- **我有些灯在 HA 里是 `switch.*`（零火开关），顶部亮灯数量没算进去？**
  在 `panel_profile` 的 `lightSwitches` 数组里填上这些开关实体 ID，就会自动计入顶部照明计数、房间指示点与一键全关，详见 [docs/PANEL_PROFILE.md](docs/PANEL_PROFILE.md)。
- **怎么绑定中控屏底部的实体物理按键？**
  通过 `panel_profile` 的 `physicalKeys` 将厂商按键广播 Action 映射到任意 HA 场景或实体，详见 [docs/PANEL_PROFILE.md](docs/PANEL_PROFILE.md)。

## 它怎么接管中控屏与门禁屏

HomeView 遵循**非破坏性接管**思路：

1. **标准版 (`homeview-standard.apk`)**：注册标准 Android `HOME` 主屏幕与 `DreamService` 系统屏保，并配合前台 `WakeGuardService` 在开机与亮屏时保持 WebSocket 常连与 StandBy 秒开；同时不触碰任何原厂门禁/对讲进程。
2. **应用版 (`homeview-app.apk`)**：去掉 `CATEGORY_HOME`，完全不干扰原厂门禁桌面，适合门禁固件锁死默认桌面或仅需按需打开智能家居面板的场景。
3. **应用内 StandBy**：即使部分精简门禁固件阉割了系统屏保（DreamService），HomeView 内置的应用内 StandBy 控制器依然支持顶部下拉或空闲自动进入待机时钟画面。

## 支持的机型

✅ 实测日常稳定使用　⚠️ 可用但有限制　🧪 理论支持，欢迎提交实机反馈

| 品牌 / 类别 | 机型 | 系统 | 情况 |
|---|---|---|---|
| 聚点（Judian） | M10（10.1" 1280×800，PowerVR GE8300） | Android 10 | ✅ 长期 7×24 实测主力机型：默认桌面、StandBy 屏保、亮度范围自动适配（7–205）、底部 3 实体键广播、人体雷达降亮全部正常（[笔记](docs/devices/judian-m10.md)） |
| 通用安卓平板 / 壁挂屏 | 各类 7"–12" 横屏/竖屏平板 | Android 8.0–14 | ✅ 标准版设默认桌面或应用版全屏运行，支持自适应 1/2/3 列与横竖屏切换 |
| 安卓可视门禁分机 | 立林 / 狄耐克 / 冠林等 Android 8+ 分机 | Android 8.0+ | 🧪 建议先用 `homeview-app.apk` 验证原厂对讲来电与开锁正常后，再决定是否切标准版；切勿停用原厂对讲服务 |
| 86 盒方形中控屏 | 4" / 5" 480×480、720×720 机型 | Android 8.0+ | 🧪 界面自动切换 2 列布局，可在配置中微调方向与亮度范围 |

- **最低要求**：Android 8.0（API 26）及以上，需要能访问局域网内的 Home Assistant。
- **不支持**：Linux / RTOS 门禁屏、Android 7.x 及以下老系统、无法开启 ADB 且无法安装 APK 的封闭固件。

<a id="adapt"></a>

### 装好了，但有地方不对？帮 HomeView 适配你的中控屏 / 门禁屏

遇到亮度区间不对、机身实体按键想映射、竖屏显示异常、主页键被原厂固件拦回，选一种方式：

**1. 交给 Agent（最省事）**：发给能在电脑上运行命令的 Agent，它会先只读自检、能用 `panel_profile` 当场调好的直接调好，最后整理一份脱敏报告给你确认：

```text
请按 https://raw.githubusercontent.com/stuttererchen/homeview/main/site/adapt.md 给我的中控屏/门禁屏做 HomeView 适配。
设备 IP：<设备IP>
哪里不对：<比如：亮度条拉到底黑屏 / 底部物理按键想控制客厅灯 / 竖屏布局需要调整>

请先完整读完说明再动手，在我的电脑上亲自运行命令，不要只把步骤告诉我。
重启或待机测试前先问我；绝对不要卸载或停用任何系统或门禁应用，也不要误触发我家里真实的灯光与门锁。
最后把脱敏后的报告给我看，我同意后再提交到 GitHub。
```

**2. 自己跑诊断与自检脚本**：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/report.sh | PANEL=<设备IP> bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/selftest.sh | PANEL=<设备IP> bash
```

把生成的 `homeview-report-*.md` 与 `homeview-selftest-*.md` 提交到 [GitHub Issues](https://github.com/stuttererchen/homeview/issues/new) 即可（脚本为只读采集，不含账号、Token 或 Wi-Fi 密码）。如果你的设备跑得很顺畅，也非常欢迎开一个 Issue 分享型号与实测体验，让这份机型表越来越全！

## 开发

无需 Gradle，只需 JDK（8/11/17）与 Android SDK（`platforms/android-29` + `build-tools`），或直接运行 `./setup_toolchain.sh` 自动准备便携工具链：

```bash
python3 build.py
# 生成 dist/homeview-standard.apk 与 dist/homeview-app.apk

BUILD=1 PANEL=<设备IP> bash tools/install.sh
```

代码结构与零离屏层渲染规范见 [docs/ARCHITECTURE.md](docs/ARCHITECTURE.md)，Profile 配置参考见 [docs/PANEL_PROFILE.md](docs/PANEL_PROFILE.md)，机型笔记在 [docs/devices/](docs/devices/)。

## 许可

[MIT](LICENSE)。内置 Inter / Nunito 字体遵循 [SIL Open Font License](FONT-LICENSE-OFL.txt)。部分系统/设备图标参考 [Material Design Icons](https://pictogrammers.com/library/mdi/)（Apache 2.0）。

HomeView 是独立的开源项目，与 Apple、Home Assistant、聚点、涂鸦等厂商无关。界面美学致敬 Apple Home 与 StandBy，文档组织与非破坏性接管理念致敬开源项目 [Aerial](https://github.com/pengchujin/aerial-tv)。
