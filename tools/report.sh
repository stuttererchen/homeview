#!/usr/bin/env bash
# Read-only diagnostic report collector for HomeView (no credentials/tokens/Wi-Fi SSIDs).
# Usage:
#   PANEL=192.168.1.50 bash tools/report.sh
set -euo pipefail

PKG="io.github.stuttererchen.homeview"
PANEL="${PANEL:-${DEVICE:-}}"
if [ -z "$PANEL" ]; then
  echo "请指定设备地址，例如：PANEL=192.168.1.50 bash $0" >&2
  exit 1
fi
[[ "$PANEL" == *:* ]] || PANEL="${PANEL}:5555"

adb connect "$PANEL" >/dev/null
MODEL="$(adb -s "$PANEL" shell getprop ro.product.model 2>/dev/null | tr -d '\r' | tr ' /' '__')"
[ -z "$MODEL" ] && MODEL="unknown"
OUT="homeview-report-${MODEL}.md"

{
  echo "# HomeView 诊断报告：${MODEL}"
  echo ""
  echo "> 采集时间：$(date '+%Y-%m-%d %H:%M:%S')"
  echo "> 说明：本报告为只读采集，不含账号密码、Access Token 或 Wi-Fi 信息。"
  echo ""
  echo "## 1. 设备属性"
  echo '```'
  for p in ro.product.manufacturer ro.product.brand ro.product.model ro.product.device ro.hardware ro.board.platform ro.build.version.release ro.build.version.sdk ro.build.display.id ro.build.fingerprint; do
    val="$(adb -s "$PANEL" shell getprop "$p" 2>/dev/null | tr -d '\r')"
    echo "$p = $val"
  done
  echo '```'
  echo ""
  echo "## 2. 屏幕与亮度"
  echo '```'
  adb -s "$PANEL" shell wm size 2>/dev/null | tr -d '\r'
  adb -s "$PANEL" shell wm density 2>/dev/null | tr -d '\r'
  echo -n "screen_brightness = "; adb -s "$PANEL" shell settings get system screen_brightness 2>/dev/null | tr -d '\r'
  echo -n "screen_brightness_mode = "; adb -s "$PANEL" shell settings get system screen_brightness_mode 2>/dev/null | tr -d '\r'
  echo -n "screen_off_timeout = "; adb -s "$PANEL" shell settings get system screen_off_timeout 2>/dev/null | tr -d '\r'
  echo '```'
  echo ""
  echo "## 3. 桌面与屏保状态"
  echo '```'
  echo "--- default HOME ---"
  adb -s "$PANEL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tr -d '\r'
  echo "--- all HOME activities ---"
  adb -s "$PANEL" shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tr -d '\r'
  echo "--- screensaver ---"
  echo -n "screensaver_enabled = "; adb -s "$PANEL" shell settings get secure screensaver_enabled 2>/dev/null | tr -d '\r'
  echo -n "screensaver_components = "; adb -s "$PANEL" shell settings get secure screensaver_components 2>/dev/null | tr -d '\r'
  echo '```'
  echo ""
  echo "## 4. HomeView 运行状态"
  echo '```'
  adb -s "$PANEL" shell dumpsys package "$PKG" 2>/dev/null | grep -E "versionCode|versionName" | tr -d '\r' || true
  adb -s "$PANEL" shell am broadcast -a "${PKG}.CONFIG" -n "${PKG}/.ConfigReceiver" --ez dump_status true 2>/dev/null | tr -d '\r' || true
  adb -s "$PANEL" shell dumpsys gfxinfo "$PKG" 2>/dev/null | grep -E "Layers Total|Total frames rendered|Janky frames" | tr -d '\r' || true
  echo '```'
  echo ""
  echo "## 5. 最近错误日志（AndroidRuntime:E）"
  echo '```'
  adb -s "$PANEL" logcat -d -s AndroidRuntime:E 2>/dev/null | tail -n 60 | tr -d '\r' || true
  echo '```'
} > "$OUT"

echo "已生成诊断报告：$OUT"
