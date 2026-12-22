#!/usr/bin/env bash
# Restore stock launcher / intercom UI safely without touching system apps.
# Usage:
#   PANEL=192.168.1.50 bash tools/restore.sh [--uninstall]
set -euo pipefail

PKG="io.github.stuttererchen.homeview"
UNINSTALL=0
for arg in "$@"; do
  [ "$arg" = "--uninstall" ] && UNINSTALL=1
done

PANEL="${PANEL:-${DEVICE:-}}"
if [ -z "$PANEL" ]; then
  echo "请指定设备地址，例如：PANEL=192.168.1.50 bash $0" >&2
  exit 1
fi
[[ "$PANEL" == *:* ]] || PANEL="${PANEL}:5555"

adb connect "$PANEL" >/dev/null
adb -s "$PANEL" shell settings put secure screensaver_enabled 0 2>/dev/null || true
adb -s "$PANEL" shell pm clear-package-preferred-activities "$PKG" 2>/dev/null || true

# If another HOME launcher exists (e.g. stock panel / intercom launcher), set it back
STOCK_HOME="$(adb -s "$PANEL" shell cmd package query-activities --brief -a android.intent.action.MAIN -c android.intent.category.HOME 2>/dev/null | grep '/' | grep -v "$PKG" | head -n 1 | tr -d ' \r' || true)"
if [ -n "$STOCK_HOME" ]; then
  echo "检测到原厂桌面：$STOCK_HOME，正在恢复..."
  adb -s "$PANEL" shell cmd package set-home-activity "$STOCK_HOME" 2>/dev/null || true
fi

if [ "$UNINSTALL" = "1" ]; then
  echo "正在卸载 HomeView..."
  adb -s "$PANEL" uninstall "$PKG" || true
fi

adb -s "$PANEL" shell input keyevent KEYCODE_HOME || true
echo "还原完成。当前默认桌面："
adb -s "$PANEL" shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.HOME || true
