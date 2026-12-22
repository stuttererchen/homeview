# HomeView 架构说明

HomeView 是一款面向安卓壁挂中控屏、墙面平板与室内门禁分机的**纯原生（Zero-WebView）** Home Assistant 智能家居面板。

## 核心设计原则

1. **零 WebView、零第三方依赖、极速编译**
   - 仅依赖标准 Android SDK（API 26–29），不引入 Chromium WebView、React Native 或庞大的支持库，APK 体积仅约 **1.37 MB**。
   - 相比在低配四核/PowerVR 芯片上运行浏览器或 HA Companion App（常驻内存 300–600 MB 且滚动掉帧），HomeView 冷启动进入可交互主界面在百毫秒级，内存占用极低。
2. **低端 GPU 零离屏层渲染规范**
   - 禁止在常规控件与浮层上使用 `LAYER_TYPE_HARDWARE`、`.withLayer()` 或每帧分配对象的 `canvas.clipPath()`。
   - 所有磨砂玻璃卡片、滑块、导航栏、控制中心与 StandBy 屏保均采用复用 `GradientDrawable` / `GlassDrawable` 与原生 `Canvas` 绘制，验收指标要求 `dumpsys gfxinfo` 的 `Layers Total` 恒为 `0.00 KB`。
3. **非破坏性接管（保留原厂门禁能力）**
   - 不要求 Root，不卸载、不停用任何原厂桌面或可视对讲服务。
   - 控制中心内置「原厂门禁/应用」切换器，支持一键回到原厂门禁接听/开锁，且提供 `homeview-standard.apk`（支持设为系统默认桌面）与 `homeview-app.apk`（不含 `CATEGORY_HOME`，适配拒绝第三方桌面的门禁固件）两个变体。

## 模块划分

源码位于 `app/src/main/java/io/github/stuttererchen/homeview/`：

- **入口与系统服务**
  - `MainActivity.java`：全屏沉浸主容器、双指/边缘手势、仪表盘分页与 `dumpsys` 诊断输出。
  - `KioskConfig.java`：基于 `SharedPreferences` 的运行时配置（HA URL、Token、Dashboard 路径、屏幕方向、默认原厂门禁包名）。
  - `PanelProfile.java`：借鉴 Aerial `device_profile` 的设备与实体微调 JSON（背光范围、物理按键广播、自定义传感器/场景/图标覆盖）。
  - `ConfigReceiver.java`：面向 ADB 与 AI Agent 的配置/诊断广播接收器（`io.github.stuttererchen.homeview.CONFIG`）。
  - `PhysicalKeyController.java`：通用物理按键广播监听与 HA 服务触发（附带 `AudioTrack` 合成提示音）。
  - `WakeGuardService.java` / `WakeReceiver.java` / `BootReceiver.java`：开机自启与亮屏唤醒守护。
  - `StandbyDreamService.java`：系统级 Android DreamService（屏保）接入。

- **Home Assistant 通信与自动发现 (`ha/`)**
  - `HaWebSocketClient.java`：零依赖 RFC6455 WebSocket 客户端，原生支持 `ws://` 与 `wss://`（TLS）、心跳保活、指数退避重连、实时状态订阅与 Lovelace 配置同步。
  - `HaAuthHelper.java`：Long-Lived Access Token 鉴权与连接测试。
  - `StateStore.java` / `EntityState.java`：线程安全的进程级全局状态缓存，供主界面与 StandBy 共享同一条 WebSocket 连接。
  - `EntityAutoDiscovery.java`：按实体 domain 与 `device_class` 自动发现灯光、门锁、空调、窗帘、温湿度、PM2.5、人体雷达、扫地机、媒体播放器与场景，并在用户未配置 Lovelace 仪表盘时自动生成多分页默认面板。
  - `ConfigManager.java`：Lovelace 仪表盘 JSON 本地缓存，实现冷启动秒开。
  - `KioskRuntime.java`：进程级单例运行时，统一管理状态、WebSocket、亮度控制与物理按键。

- **UI 组件 (`ui/`)**
  - `DashboardBuilder.java`：解析 Bubble Card 与标准 HA Lovelace 卡片（`tile` / `light` / `thermostat` / `media-control` / `button` / `entities` / `grid` / `stack` / `heading`），并根据屏幕宽度自动切换 1/2/3 列网格。
  - `HomeViewHeaderBar.java` / `OverviewPopoverOverlay.java`：顶部 4 类聚合胶囊（环境/照明/安防/设备）与点击展开的实时管理浮层。
  - `SceneBarView.java`：首页场景栏，动态绑定 `PanelProfile.scenes` 或 HA `scene.*` / `script.*`。
  - `ControlCenterOverlay.java`：右上角下拉控制中心（主题切换、重载、Wi-Fi、系统设置、4 套主题配色、亮度与音量双竖条滑块、HA 配置与原厂门禁入口）。
  - `DeviceDetailOverlay.java`：灯光（含色温与 Adaptive Lighting 自适应照明圆点）、空调、窗帘、门锁、媒体播放器、风扇、热水器等全功能设备详情弹窗。
  - `SetupOverlay.java` / `AppSwitcherOverlay.java`：首次启动配置向导与原厂门禁/应用切换器。
  - `Theme.java` / `AuroraWallpaper.java` / `GlassDrawable.java` / `MotionHelper.java`：4 套日夜自适应配色体系（杏棕 / 松绿 / 酒红 / 霜蓝）与物理弹性动效。

- **StandBy 息屏待机 (`standby/`)**
  - `StandbyView.java` / `StandbyModel.java` / `StandbyConsoleArt.java`：支持多套时钟样式、农历日期、温湿度/AQI 堆叠卡片、2×2 家居快捷状态格，以及运行中家电/影音/游戏机实时活动。
  - `InAppStandbyController.java`：应用内下拉/空闲自动进入 StandBy 控制器（在不支持系统 DreamService 的固件上同样可用）。
  - `StandbyBrightnessController.java` / `AwakePresenceBrightnessController.java`：结合人体存在传感器、光照与时段自动调节屏幕背光，并在唤醒时平滑恢复。
