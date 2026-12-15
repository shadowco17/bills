#!/usr/bin/env bash
# Runs on a virtual phone before every release: people must be able to update without losing data.
set -euo pipefail
PKG=com.shadow.billtrack
SDK="$ANDROID_HOME"; export PATH="$SDK/platform-tools:$SDK/emulator:$SDK/cmdline-tools/latest/bin:$PATH"
T="$(mktemp -d)"
export ANDROID_AVD_HOME="$T/avd"; mkdir -p "$ANDROID_AVD_HOME"   # so avdmanager and the emulator agree on the folder
trap 'c=$?; if [ $c -ne 0 ]; then echo "--- emulator log"; tail -30 "$T/emu.log" 2>/dev/null || true; fi' EXIT
gh release download v1.32 -R "$GITHUB_REPOSITORY" -p BillTrack.apk -O "$T/oldkey.apk"      # last version with the old key
gh release download v1.33 -R "$GITHUB_REPOSITORY" -p BillTrack.apk -O "$T/newkey.apk"      # first version with the new key
LAST="$(gh api "repos/$GITHUB_REPOSITORY/releases/latest" --jq .tag_name)"
gh release download "$LAST" -R "$GITHUB_REPOSITORY" -p BillTrack.apk -O "$T/last.apk"
cp BillTrack.apk "$T/new.apk"
if [ -f previous-version.bin ]; then cp previous-version.bin "$T/back.apk"; fi

sudo chmod 666 /dev/kvm
IMG="system-images;android-34;default;x86_64"
sdkmanager --install platform-tools emulator "$IMG" < <(yes 2>/dev/null) >/dev/null
echo no | avdmanager create avd -n t -k "$IMG" --force >/dev/null
emulator -avd t -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect >"$T/emu.log" 2>&1 &
timeout 180 adb wait-for-device
timeout 400 bash -c 'until [ "$(adb shell getprop sys.boot_completed 2>/dev/null | tr -d "\r")" = 1 ]; do sleep 3; done'
adb root >/dev/null; sleep 3; adb wait-for-device
# offline, so this phone never shows up in the user counter
adb shell svc wifi disable; adb shell svc data disable; adb shell cmd connectivity airplane-mode enable; sleep 5
if adb shell ping -c 1 -W 3 8.8.8.8 >/dev/null 2>&1; then echo "FAIL: the virtual phone is still online"; exit 1; fi

code() { local d; d="$(adb shell dumpsys package $PKG)"; grep -m1 -o 'versionCode=[0-9]*' <<<"$d"; }
start() { adb shell monkey -p $PKG -c android.intent.category.LAUNCHER 1 >/dev/null 2>&1; }
opens() {   # opens, leaves, comes back, and is still running without a crash
  local log
  adb logcat -b crash -c
  start; sleep 8; adb shell input keyevent HOME; sleep 2; start; sleep 5
  log="$(adb logcat -b crash -d)"
  if grep -q "$PKG" <<<"$log"; then tail -40 <<<"$log"; echo "FAIL: crashed"; exit 1; fi
  adb shell pidof $PKG >/dev/null || { echo "FAIL: not running"; exit 1; }
}
mark()   { adb shell "mkdir -p /data/data/$PKG/files && echo keep > /data/data/$PKG/files/marker"; }
kept()   { [ "$(adb shell cat /data/data/$PKG/files/marker | tr -d '\r')" = keep ] || { echo "FAIL: data lost"; exit 1; }; }
update() { echo "--- $1 -> $2"; adb install -r "$T/$2.apk"; kept; opens; code; echo "OK: updated, data kept, opens"; }
fresh()  { adb uninstall $PKG >/dev/null 2>&1 || true; adb install "$T/$1.apk"; opens; mark; echo "start: $1 $(code)"; }

fresh oldkey; update oldkey new
if [ -f "$T/back.apk" ]; then update new back; fi
fresh newkey; update newkey new
fresh last;   update last new
echo "--- the leaked old key must not be able to replace the new version"
if adb install -r -d "$T/oldkey.apk" >"$T/o" 2>&1; then echo "FAIL: old key accepted"; exit 1; fi
cat "$T/o"
echo "ALL GOOD"
adb emu kill >/dev/null 2>&1 || true
