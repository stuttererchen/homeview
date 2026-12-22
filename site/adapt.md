# HomeView 机型适配说明（给 AI Agent）

你在帮用户把 **HomeView** 适配到一台具体的安卓中控屏、墙面平板或门禁分机上，排查异常并调整 `panel_profile`，最后整理一份机型适配报告给用户审核（用户同意后再提交到 GitHub Issues）。

---

## 规则

1. 先完整读完本说明，再在用户电脑上亲自运行命令。
2. **禁止卸载或停用任何系统/门禁应用**；禁止未经允许触发用户家中真实的灯光、门锁、窗帘或场景。
3. 重启设备（`adb reboot`）或息屏/待机测试前先征得用户同意。
4. 任何要提交到 GitHub 的报告都不得包含用户的 Home Assistant Token、内网/外网敏感密码或个人隐私信息。

---

## 第 1 步：连接并采集诊断与自检

确认设备已通过 `adb connect <IP>:5555` 连接成功，然后运行只读诊断与自检脚本：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/report.sh | PANEL=<IP> bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/selftest.sh | PANEL=<IP> bash
```

- `report.sh` 生成 `homeview-report-<机型>.md`（只读：硬件属性、屏幕尺寸与 DPI、当前亮度、所有 HOME 桌面列表、HomeView 运行状态与异常堆栈）。
- `selftest.sh` 生成 `homeview-selftest-<机型>.md`（验证安装、默认桌面、主页键回归、屏保状态、GPU 层内存与崩溃）。

---

## 第 2 步：通过 ADB `CONFIG` 接口当场调优

HomeView 的配置与 Profile 均可通过 `ConfigReceiver` 广播即时调整（无需重新编译 APK）：

```bash
adb -s <IP>:5555 shell am broadcast \
  -a io.github.stuttererchen.homeview.CONFIG \
  -n io.github.stuttererchen.homeview/.ConfigReceiver <参数>
```

下文简写为 `CONFIG <参数>`。

### 场景 1：屏幕方向不对（竖屏 / 方形 86 屏）

```bash
CONFIG --es orientation portrait   # 可选：landscape / portrait / auto
```

### 场景 2：亮度条范围不对（拉到头不亮、拉到底黑屏或自动变暗异常）

先实测该设备硬件背光实际生效区间：
```bash
adb -s <IP>:5555 shell settings get system screen_brightness
```
然后通过 `panel_profile` 写入该机型的背光上下限（例如聚点 M10 为 `7..205`，常见通用平板为 `10..255`）：

```bash
adb -s <IP>:5555 shell "am broadcast -a io.github.stuttererchen.homeview.CONFIG -n io.github.stuttererchen.homeview/.ConfigReceiver --es panel_profile '{\"minBrightness\":7,\"maxBrightness\":205,\"defaultAwakeBrightness\":88,\"absentAwakeBrightness\":47}'"
```

### 场景 3：绑定机身实体按键（如 3 键墙面开关 / 门禁实体快捷键）

1. 先监听系统广播，请用户按一次机身实体键：
   ```bash
   adb -s <IP>:5555 logcat -v time | grep -i -E "key|button|intent|action"
   ```
2. 记下按键广播 Action（例如聚点 M10 为 `judian.intent.action.key1`、`key2`、`key3`），通过 `panel_profile` 的 `physicalKeys` 绑定到任意 HA 实体或场景：
   ```json
   {
     "physicalKeys": {
       "judian.intent.action.key1": { "entity": "scene.living_dining", "label": "客厅用餐" },
       "judian.intent.action.key2": { "entity": "light.living_main", "label": "客厅主灯" },
       "judian.intent.action.key3": { "entity": "light.hallway", "label": "过道灯" }
     }
   }
   ```

### 场景 4：指定原厂门禁 / 对讲快捷入口

1. 列出设备上所有 HOME 桌面与入口：
   ```bash
   CONFIG --ez list_launchers true
   ```
2. 将原厂门禁包名绑定为快捷入口：
   ```bash
   CONFIG --es intercom_package com.vendor.intercom
   ```

### 场景 5：自定义 StandBy 传感器与场景

当用户家中存在多个温湿度计、人体雷达或门锁，自动发现未选中用户偏好的那一个时，可在 `panel_profile` 中显式指定 `indoorTempEntity`、`indoorHumidityEntity`、`outdoorTempEntity`、`presenceEntity`、`luxEntity`、`pm25Entity`、`lockEntity`、`curtainEntity`、`primaryClimateEntity`、`scenes` 等字段（完整字段表见 [docs/PANEL_PROFILE.md](../docs/PANEL_PROFILE.md)）。

### 撤销自定义 Profile

```bash
CONFIG --es panel_profile default
```

---

## 第 3 步：整理机型适配报告

请将以下内容汇总为一份 Markdown 报告给用户审阅（用户确认无隐私信息后再提交到 GitHub Issues）：
1. 设备品牌、型号、芯片平台、Android 版本、屏幕分辨率与 DPI；
2. 问题描述与实测通过/受限的功能项；
3. 最终生效的 `panel_profile` JSON（仅保留硬件参数，去除个人实体 ID）；
4. `homeview-report-<机型>.md` 与 `homeview-selftest-<机型>.md` 的关键输出。
