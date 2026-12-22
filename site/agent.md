# HomeView 安装说明（给 AI Agent）

你在帮用户把 **HomeView**（开源原生安卓中控屏 / 门禁屏智能家居面板，`https://github.com/stuttererchen/homeview`）安装到 Android 中控屏、墙面平板或室内可视对讲门禁屏上，并按用户需要设为默认主屏幕、连接 Home Assistant。

整个过程通过电脑上的 `adb` 完成，设备不需要 root。

---

## 规则

1. **亲自在用户电脑上运行命令**，不要只把步骤列给用户。如果你无法执行本地命令（例如网页/手机聊天端），请直接告知用户改用支持执行终端命令的桌面端 Agent（Claude Code、Codex、WorkBuddy、Trae、豆包电脑版等）。
2. **不要假装成功。** 每一步都检查真实命令输出；安装结束必须完成「验收」，把原始输出原样贴给用户。
3. **不要卸载、停用或冻结任何系统应用**（尤其是原厂桌面、可视对讲门禁应用、SIP 通话服务、物业呼叫服务、音频/继电器控制服务），也不要删除用户设备上的原有文件或恢复出厂设置。保留原厂门禁 App 才能确保楼下按门铃、物业呼叫、单元门开锁等功能随时可用。
4. **只安装 HomeView**（包名 `io.github.stuttererchen.homeview`），APK 仅从 `https://github.com/stuttererchen/homeview/releases` 下载（或在本地从本仓库编译）。不要顺手安装其他第三方应用商店或清理工具。
5. **物理设备安全红线**：连接上 Home Assistant 后，禁止未经用户同意触发任何场景按钮、开关灯具或操作智能门锁/家电。
6. 重启设备（`adb reboot`）前必须先征得用户同意。
7. 失败时把完整命令与原始报错贴给用户，对照「常见情况」处理。

---

## 第 1 步：准备 adb

先运行 `adb version`。有正常版本输出就跳到第 2 步。

没有 `adb` 时：
- **macOS**：`brew install android-platform-tools`
- **Linux**：使用系统包管理器安装 `adb` 或 `android-tools`
- **Windows**（PowerShell）：
  ```powershell
  cd $env:USERPROFILE
  curl.exe -fL -o platform-tools.zip https://dl.google.com/android/repository/platform-tools-latest-windows.zip
  Expand-Archive -Force platform-tools.zip .
  $env:Path = "$env:USERPROFILE\platform-tools;$env:Path"
  adb version
  ```

---

## 第 2 步：连接中控屏 / 门禁屏

电脑与设备需要在同一局域网（或通过 USB 数据线直连）。记设备 IP 为 `<IP>`：

```bash
adb connect <IP>:5555
adb devices
```

`adb devices` 中对应设备状态为 `device` 才算连接成功。

- **`unauthorized`**：设备屏幕上会弹出「允许 USB 调试吗？」，请用户在屏幕上勾选「一律允许」并点击确定，再重新运行 `adb devices`。
- **`Connection refused` / 超时**：设备的网络 ADB 未开启或 IP 不对。请参考 [docs/devices/adb-by-brand.md](../docs/devices/adb-by-brand.md) 开启 ADB；如果是 Android 11+ 且仅有「无线调试」，先执行 `adb pair <配对IP:端口> <6位配对码>` 再 `adb connect <主屏IP:端口>`，连上后可执行 `adb tcpip 5555` 固定端口。
- 先确认系统版本：
  ```bash
  adb -s <IP>:5555 shell getprop ro.build.version.sdk
  ```
  HomeView 需要 **Android 8.0（API 26）及以上**。

---

## 第 3 步：安装 HomeView

### 方式 A：一行脚本（macOS / Linux，推荐）

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=<IP> bash
```

如果用户同时提供了 Home Assistant 地址与长期访问令牌，可以直接一并写入：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh \
  | PANEL=<IP> HA_URL=http://<HA_IP>:8123 HA_TOKEN=<TOKEN> bash
```

如果固件拒绝安装带有 `HOME` 类别的桌面类 APK（例如报 `INSTALL_FAILED_VERIFICATION_FAILURE`），改用应用版：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=<IP> bash -s app
```

### 方式 B：手动逐条执行（Windows / 通用）

1. 从 [GitHub Releases](https://github.com/stuttererchen/homeview/releases/latest) 下载 `homeview-standard.apk`（若被固件拒装桌面类 App，则改用 `homeview-app.apk`）。
2. 依次运行：
   ```bash
   adb -s <IP>:5555 install -r homeview-standard.apk
   adb -s <IP>:5555 shell appops set io.github.stuttererchen.homeview SYSTEM_ALERT_WINDOW allow
   adb -s <IP>:5555 shell appops set io.github.stuttererchen.homeview WRITE_SETTINGS allow
   adb -s <IP>:5555 shell cmd package set-home-activity io.github.stuttererchen.homeview/.MainActivity
   adb -s <IP>:5555 shell settings put secure screensaver_enabled 1
   adb -s <IP>:5555 shell settings put secure screensaver_components io.github.stuttererchen.homeview/.StandbyDreamService
   adb -s <IP>:5555 shell settings put secure screensaver_activate_on_sleep 1
   adb -s <IP>:5555 shell settings put secure screensaver_activate_on_dock 1
   adb -s <IP>:5555 shell am start -n io.github.stuttererchen.homeview/.MainActivity
   ```
3. 等待 3 秒，执行 AOT 编译优化（显著提升老旧低配芯片流畅度）：
   ```bash
   adb -s <IP>:5555 shell cmd package compile -m speed -f io.github.stuttererchen.homeview
   ```

> **提示**：在部分 Android 10 设备上执行 `adb install -r` 若先打印 `Unknown command: install-incremental` 再自动回退到 `Performing Streamed Install`，属正常现象，只要末尾输出 `Success` 即可。

---

## 第 4 步：连接 Home Assistant（可选 via ADB）

用户可以直接在屏幕弹出的「连接 Home Assistant」向导中填写，也可以通过 ADB 广播直接写入（避免在小屏上输入超长 Token）：

```bash
adb -s <IP>:5555 shell am broadcast \
  -a io.github.stuttererchen.homeview.CONFIG \
  -n io.github.stuttererchen.homeview/.ConfigReceiver \
  --es ha_url "http://<HA_IP>:8123" \
  --es ha_token "<LONG_LIVED_ACCESS_TOKEN>" \
  --es dashboard_path "" \
  --es orientation "landscape"
```

- `dashboard_path` 留空即可自动读取默认 Lovelace 仪表盘；如果 HA 没有配置自定义仪表盘，HomeView 会根据所有在线实体自动生成房间与设备面板。
- 竖屏中控屏 / 门禁屏可将 `--es orientation` 改为 `"portrait"` 或 `"auto"`。

---

## 第 5 步：验收（必须原样贴给用户）

执行以下 5 条验收命令，并将原始输出贴给用户确认：

```bash
adb -s <IP>:5555 shell dumpsys package io.github.stuttererchen.homeview | grep -E "versionCode|versionName"
adb -s <IP>:5555 shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME
adb -s <IP>:5555 shell settings get secure screensaver_enabled
adb -s <IP>:5555 shell am broadcast -a io.github.stuttererchen.homeview.CONFIG -n io.github.stuttererchen.homeview/.ConfigReceiver --ez dump_status true
adb -s <IP>:5555 shell dumpsys gfxinfo io.github.stuttererchen.homeview | grep "Layers Total"
```

正常标准：
- `resolve-activity` 返回 `io.github.stuttererchen.homeview/.MainActivity`（应用版除外）
- `screensaver_enabled` 返回 `1`
- `dump_status` 中 `ha_connected` 为 `true`（已配置 HA 时）
- `Layers Total` 为 `0.00 KB`（零离屏 GPU 层泄漏）

---

## 常见情况

- **`INSTALL_FAILED_USER_RESTRICTED`**：先执行 `adb -s <IP>:5555 shell settings put global verifier_verify_adb_installs 0` 再重装。
- **固件禁止安装第三方桌面**：改装 `homeview-app.apk`（不含 `CATEGORY_HOME`），作为全屏应用打开使用。
- **需要切回原厂门禁接听/开锁**：从屏幕右上角下拉打开控制中心 → 点击底部「原厂门禁/应用」，长按原厂门禁 App 可置顶为默认入口。

---

## 还原

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/restore.sh | PANEL=<IP> bash
```

如需同时卸载 HomeView，在末尾追加 `--uninstall`：

```bash
curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/restore.sh | PANEL=<IP> bash -s -- --uninstall
```

手动逐条还原命令：

```bash
adb -s <IP>:5555 shell settings put secure screensaver_enabled 0
adb -s <IP>:5555 shell pm clear-package-preferred-activities io.github.stuttererchen.homeview
adb -s <IP>:5555 shell input keyevent KEYCODE_HOME
```
