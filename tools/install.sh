#!/usr/bin/env bash
# HomeView one-line ADB installer / updater / restorer (macOS & Linux)
# Usage:
#   curl -fsSL https://raw.githubusercontent.com/stuttererchen/homeview/main/tools/install.sh | PANEL=192.168.1.50 bash
#   curl -fsSL ... | PANEL=192.168.1.50 HA_URL=http://192.168.1.10:8123 HA_TOKEN=<token> bash
#   curl -fsSL ... | PANEL=192.168.1.50 bash -s app
#   curl -fsSL ... | PANEL=192.168.1.50 bash -s restore [--uninstall]
set -euo pipefail

REPO="stuttererchen/homeview"
PKG="io.github.stuttererchen.homeview"
VARIANT="standard"
UNINSTALL=0

for arg in "$@"; do
  case "$arg" in
    standard|app|restore) VARIANT="$arg" ;;
    --uninstall) UNINSTALL=1 ;;
  esac
done

PANEL="${PANEL:-${DEVICE:-}}"
if [ -z "$PANEL" ]; then
  echo "请指定设备地址，例如：PANEL=192.168.1.50 bash $0" >&2
  exit 1
fi
[[ "$PANEL" == *:* ]] || PANEL="${PANEL}:5555"

if ! command -v adb >/dev/null 2>&1; then
  echo "未检测到 adb。请先安装 platform-tools（macOS: brew install android-platform-tools；Linux: apt/pacman install android-tools）。" >&2
  exit 1
fi

echo "==> 连接设备 $PANEL ..."
adb connect "$PANEL" >/dev/null
STATE="$(adb -s "$PANEL" get-state 2>/dev/null || true)"
if [ "$STATE" != "device" ]; then
  echo "无法连接到 $PANEL（状态：${STATE:-offline}）。请确认设备已开启 ADB 调试并在同一局域网。" >&2
  adb devices
  exit 1
fi

MODEL="$(adb -s "$PANEL" shell getprop ro.product.model 2>/dev/null | tr -d '\r')"
SDK="$(adb -s "$PANEL" shell getprop ro.build.version.sdk 2>/dev/null | tr -d '\r')"
echo "已连接：$MODEL (Android API $SDK)"

if [ "$VARIANT" = "restore" ]; then
  echo "==> 正在还原原厂桌面 / 门禁 ..."
  adb -s "$PANEL" shell settings put secure screensaver_enabled 0 2>/dev/null || true
  adb -s "$PANEL" shell pm clear-package-preferred-activities "$PKG" 2>/dev/null || true
  if [ "$UNINSTALL" = "1" ]; then
    adb -s "$PANEL" uninstall "$PKG" || true
    echo "已卸载 HomeView。"
  fi
  adb -s "$PANEL" shell input keyevent KEYCODE_HOME || true
  echo "还原完成。当前默认桌面："
  adb -s "$PANEL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME || true
  exit 0
fi

if [ -n "$SDK" ] && [ "$SDK" -lt 26 ]; then
  echo "错误：HomeView 需要 Android 8.0 (API 26) 及以上，当前设备为 API $SDK。" >&2
  exit 1
fi

APK_NAME="homeview-${VARIANT}.apk"
TMP_APK=""
if [ "${BUILD:-0}" = "1" ] && [ -f "dist/${APK_NAME}" ]; then
  APK_PATH="dist/${APK_NAME}"
else
  TMP_APK="$(mktemp -t homeview.XXXXXX.apk)"
  trap 'rm -f "$TMP_APK"' EXIT
  URL="https://github.com/${REPO}/releases/latest/download/${APK_NAME}"
  echo "==> 下载 ${APK_NAME} ..."
  curl -fSL "$URL" -o "$TMP_APK"
  APK_PATH="$TMP_APK"
fi

echo "==> 安装 ${APK_NAME} ..."
if ! adb -s "$PANEL" install -r "$APK_PATH"; then
  if [ "$VARIANT" = "standard" ]; then
    echo "提示：标准版安装失败（部分门禁屏固件会拒绝第三方 HOME 桌面），可尝试应用版：bash -s app" >&2
  fi
  exit 1
fi

echo "==> 授予亮度与悬浮窗权限 ..."
adb -s "$PANEL" shell appops set "$PKG" SYSTEM_ALERT_WINDOW allow 2>/dev/null || true
adb -s "$PANEL" shell appops set "$PKG" WRITE_SETTINGS allow 2>/dev/null || true

if [ "$VARIANT" = "standard" ]; then
  echo "==> 尝试设为默认桌面与 StandBy 屏保 ..."
  adb -s "$PANEL" shell cmd package set-home-activity "${PKG}/.MainActivity" 2>/dev/null || true
  adb -s "$PANEL" shell settings put secure screensaver_enabled 1 2>/dev/null || true
  adb -s "$PANEL" shell settings put secure screensaver_components "${PKG}/.StandbyDreamService" 2>/dev/null || true
  adb -s "$PANEL" shell settings put secure screensaver_activate_on_sleep 1 2>/dev/null || true
  adb -s "$PANEL" shell settings put secure screensaver_activate_on_dock 1 2>/dev/null || true
fi

if [ -n "${HA_URL:-}" ] || [ -n "${HA_TOKEN:-}" ] || [ -n "${DASHBOARD_PATH:-}" ] || [ -n "${ORIENTATION:-}" ]; then
  echo "==> 写入 Home Assistant 配置 ..."
  ARGS=(am broadcast -a "${PKG}.CONFIG" -n "${PKG}/.ConfigReceiver")
  [ -n "${HA_URL:-}" ] && ARGS+=(--es ha_url "$HA_URL")
  [ -n "${HA_TOKEN:-}" ] && ARGS+=(--es ha_token "$HA_TOKEN")
  [ -n "${DASHBOARD_PATH:-}" ] && ARGS+=(--es dashboard_path "$DASHBOARD_PATH")
  [ -n "${ORIENTATION:-}" ] && ARGS+=(--es orientation "$ORIENTATION")
  adb -s "$PANEL" shell "${ARGS[@]}"
fi

echo "==> 启动 HomeView 并执行 AOT 编译优化 ..."
adb -s "$PANEL" shell input keyevent KEYCODE_WAKEUP 2>/dev/null || true
adb -s "$PANEL" shell am start -n "${PKG}/.MainActivity"
sleep 3
adb -s "$PANEL" shell cmd package compile -m speed -f "$PKG" 2>/dev/null || true

echo ""
echo "=== 安装完成，验收信息 ==="
echo -n "默认桌面: "
adb -s "$PANEL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME | tail -n 1 || true
echo -n "屏保开关: "
adb -s "$PANEL" shell settings get secure screensaver_enabled || true
echo -n "屏保组件: "
adb -s "$PANEL" shell settings get secure screensaver_components || true
echo "如需配置 Home Assistant，请在屏幕右上角下拉控制中心 → 点击「HA 配置」，或重新运行脚本传入 HA_URL 与 HA_TOKEN。"
