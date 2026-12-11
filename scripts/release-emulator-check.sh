#!/usr/bin/env bash
# Runs inside the CI emulator: installs the shrunk (R8) release APK, the same code people get
# from Play, opens it, and fails if it crashes. The crash is retraced with the R8 mapping file.
set -uo pipefail
mkdir -p release-output
BT="$ANDROID_HOME/build-tools/37.0.0"
APK=app/build/outputs/apk/release/app-release-unsigned.apk
[ -f "$APK" ] || APK=app/build/outputs/apk/release/app-release.apk
# Sign with the shared debug key, only so the emulator will install it.
"$BT/zipalign" -f -p 4 "$APK" release-output/aligned.apk
"$BT/apksigner" sign --ks app/keystore/debug.keystore --ks-pass pass:android \
  --ks-key-alias androiddebugkey --key-pass pass:android \
  --out release-output/stepq-release.apk release-output/aligned.apk
rm -f release-output/aligned.apk

adb logcat -c || true
adb install -r release-output/stepq-release.apk || exit 1
adb shell pm grant in.stepq.app android.permission.POST_NOTIFICATIONS || true
status=0
for run in 1 2; do
  adb shell am force-stop in.stepq.app || true
  adb shell am start -W -n in.stepq.app/com.stepq.app.MainActivity || true
  sleep 20
  if ! adb shell pidof in.stepq.app > /dev/null; then
    echo "::error::The release build isn't running 20 seconds after launch $run."
    status=1
  fi
done
adb exec-out screencap -p > release-output/app.png || true
adb logcat -d > release-output/logcat.txt || true

if grep -q "FATAL EXCEPTION" release-output/logcat.txt; then
  echo "::error::The release build crashed on the emulator."
  grep -A60 "FATAL EXCEPTION" release-output/logcat.txt | head -120 > release-output/crash.txt
  status=1
fi
if [ -s release-output/crash.txt ]; then
  echo "::group::Crash (retraced)"
  RETRACE="$ANDROID_HOME/cmdline-tools/latest/bin/retrace"
  if [ -x "$RETRACE" ]; then
    "$RETRACE" app/build/outputs/mapping/release/mapping.txt release-output/crash.txt | tee release-output/crash-retraced.txt
  else
    cat release-output/crash.txt
  fi
  echo "::endgroup::"
fi
exit $status
