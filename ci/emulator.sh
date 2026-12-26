#!/usr/bin/env bash
# Emülatörde uygulamayı kurar, testi çalıştırır ve ekran görüntülerini toplar.
set -u
mkdir -p shots
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure immersive_mode_confirmations confirmed
adb shell am instrument -w com.ilactakip.app.test/androidx.test.runner.AndroidJUnitRunner | tee shots/result.txt
adb logcat -d -s AndroidRuntime:E ActivityTaskManager:I ActivityManager:W | tail -200 | tee shots/logcat.txt
adb pull /sdcard/Android/data/com.ilactakip.app/files shots/ || true
grep -q '^OK (' shots/result.txt
