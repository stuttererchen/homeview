#!/usr/bin/env bash
# Automated ADB self-test for HomeView (inspired by Aerial's selftest.sh).
# Usage:
#   PANEL=192.168.1.50 bash tools/selftest.sh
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
OUT="homeview-selftest-${MODEL}.md"

pass_or_fail() {
  local name="$1" ok="$2" detail="$3"
  if [ "$ok" = "1" ]; then
    echo "| $name | ✅ PASS | $detail |"
  else
    echo "| $name | ❌ FAIL | $detail |"
  fi
}

VER="$(adb -s "$PANEL" shell dumpsys package "$PKG" 2>/dev/null | grep -m1 "versionName=" | tr -d ' \r' || true)"
PKG_OK=0; [ -n "$VER" ] && PKG_OK=1

HOME_ACT="$(adb -s "$PANEL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | tail -n 1 | tr -d ' \r' || true)"
HOME_OK=0; [[ "$HOME_ACT" == *"$PKG"* ]] && HOME_OK=1

adb -s "$PANEL" shell input keyevent KEYCODE_HOME 2>/dev/null || true
sleep 1
FOCUS="$(adb -s "$PANEL" shell "dumpsys window | grep -E 'mCurrentFocus|mFocusedApp'" 2>/dev/null | head -n 2 | tr -d '\r' | tr '\n' ' ' || true)"
FOCUS_OK=0; [[ "$FOCUS" == *"$PKG"* ]] && FOCUS_OK=1

SS_EN="$(adb -s "$PANEL" shell settings get secure screensaver_enabled 2>/dev/null | tr -d ' \r' || true)"
SS_OK=0; [ "$SS_EN" = "1" ] && SS_OK=1

LAYERS="$(adb -s "$PANEL" shell dumpsys gfxinfo "$PKG" 2>/dev/null | grep "Layers Total" | head -n 1 | tr -d '\r' || true)"
LAYERS_OK=0; [[ "$LAYERS" == *"0.00 KB"* || -z "$LAYERS" ]] && LAYERS_OK=1

CRASHES="$(adb -s "$PANEL" logcat -d -s AndroidRuntime:E 2>/dev/null | grep "$PKG" | head -n 1 || true)"
CRASH_OK=1; [ -n "$CRASHES" ] && CRASH_OK=0

{
  echo "# HomeView 自检报告：${MODEL}"
  echo ""
  echo "> 测试时间：$(date '+%Y-%m-%d %H:%M:%S')"
  echo ""
  echo "| 检查项 | 结果 | 详情 |"
  echo "|---|---|---|"
  pass_or_fail "安装版本" "$PKG_OK" "${VER:-未安装}"
  pass_or_fail "默认桌面" "$HOME_OK" "${HOME_ACT:-未知}"
  pass_or_fail "主页键返回" "$FOCUS_OK" "${FOCUS:-未知}"
  pass_or_fail "屏保启用" "$SS_OK" "screensaver_enabled=${SS_EN:-null}"
  pass_or_fail "GPU 离屏层内存" "$LAYERS_OK" "${LAYERS:-0.00 KB}"
  pass_or_fail "无崩溃堆栈" "$CRASH_OK" "${CRASHES:-无}"
} > "$OUT"

cat "$OUT"
echo ""
echo "已保存自检结果：$OUT"
