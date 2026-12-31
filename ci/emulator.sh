#!/usr/bin/env bash
# Emülatörde uygulamayı kurar, testleri çalıştırır ve ekran görüntülerini toplar.
set -u
mkdir -p shots
adb install -g app/build/outputs/apk/debug/app-debug.apk
adb install app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell settings put secure immersive_mode_confirmations confirmed
# Emülatörün kendi "yanıt vermiyor" pencereleri ekranı kapatmasın; uygulama çökerse test yine düşer.
adb shell settings put global hide_error_dialogs 1
sleep 1; adb shell dumpsys deviceidle whitelist +com.ilactakip.app
run() { adb shell am instrument -w "$@" com.ilactakip.app.test/androidx.test.runner.AndroidJUnitRunner | tee -a shots/result.txt; }
run -e class com.ilactakip.app.FlowTest
# Kullanıcının telefonuyla aynı oran (391x847 dp), sonra küçük ekran (360x640 dp) ve büyük yazı.
adb shell wm size 1280x2772; adb shell wm density 524; sleep 3
run -e class com.ilactakip.app.ScreensTest -e prefix telefon
run -e class com.ilactakip.app.SetupTest -e prefix telefon
adb shell wm size 720x1280; adb shell wm density 320; adb shell settings put system font_scale 1.3; sleep 3
run -e class com.ilactakip.app.ScreensTest -e prefix kucuk
run -e class com.ilactakip.app.SetupTest -e prefix kucuk
adb shell run-as com.ilactakip.app cat /data/user_de/0/com.ilactakip.app/files/kayit.txt | tail -80
adb logcat -d -s AndroidRuntime:E | tail -100 | tee shots/logcat.txt
adb pull /sdcard/Android/data/com.ilactakip.app/files shots/ || true
[ "$(grep -c '^OK (' shots/result.txt)" = 5 ]
