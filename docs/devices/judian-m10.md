# 聚点 M10（Judian M10）适配笔记

聚点 M10 是一款常见的 10.1 英寸壁挂式安卓背景音乐/智能家居中控屏，也是 HomeView 最初的实机开发与长期日常使用参考设备。

## 硬件与固件概要

- **系统版本**：Android 10（API 29）
- **屏幕参数**：1280 × 800（横屏，160 dpi，10.1 英寸）
- **GPU**：PowerVR GE8300（低端 GPU，使用浏览器/WebView 极易掉帧，纯原生渲染可稳定 60 FPS）
- **硬件背光范围**：有效区间为 `7..205`（HomeView 检测到 M10 型号后会自动启用内置默认值 `minBrightness=7, maxBrightness=205, defaultAwakeBrightness=88, absentAwakeBrightness=47`）
- **机身物理按键**：屏幕下方自带 3 枚物理按键，按下/松开发送系统广播：
  - `judian.intent.action.key1`（携带 `down=true/false`）
  - `judian.intent.action.key2`
  - `judian.intent.action.key3`

## 推荐配置

1. **安装标准版**：`homeview-standard.apk`，安装脚本会自动授予 `SYSTEM_ALERT_WINDOW` / `WRITE_SETTINGS` 并设为默认主屏幕与 StandBy 屏保。
2. **可选：关闭系统顶部状态栏下拉**（防止误触拉出系统栏）：
   ```bash
   adb -s <IP>:5555 shell setprop persist.sys.jd.swipTop 0
   ```
   需要恢复时设为 `1` 即可。
3. **可选：绑定底部 3 枚实体按键**：
   通过 `ConfigReceiver` 写入 `panel_profile` 的 `physicalKeys`，例如：
   ```bash
   adb -s <IP>:5555 shell "am broadcast -a io.github.stuttererchen.homeview.CONFIG -n io.github.stuttererchen.homeview/.ConfigReceiver --es panel_profile '{\"physicalKeys\":{\"judian.intent.action.key1\":{\"entity\":\"scene.living_dining\",\"label\":\"客厅用餐\"},\"judian.intent.action.key2\":{\"entity\":\"scene.dining_mode\",\"label\":\"餐厅用餐\"},\"judian.intent.action.key3\":{\"entity\":\"light.hallway\",\"label\":\"过道灯\"}}}'"
   ```

## 实测验收结果

- 默认主屏幕接管：✅ 正常（开机直达，主页键稳定返回）
- 系统屏保（DreamService StandBy）与下拉进入 StandBy：✅ 正常
- 人体存在传感器自动降亮/触屏唤醒：✅ 正常
- `dumpsys gfxinfo` 离屏层内存：`0.00 KB`
- 连续多月 7×24 运行：✅ 稳定无崩溃
