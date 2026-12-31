#!/usr/bin/env bash
# Alarmın zor koşullarda çaldığını uygulamanın dışından denetler: süreç kapalı, telefon uykuda, cevapsız kalan
# alarmın tekrarı, ertesi gün, yeniden başlatma. Saat ileri alınarak beklenir.
set -u
P=com.ilactakip.app; mkdir -p shots; fail=0
sh_() { adb shell "$@" | tr -d '\r'; }
adb root >/dev/null; sleep 3; adb wait-for-device
sh_ settings put global auto_time 0; sh_ settings put global hide_error_dialogs 1
now() { sh_ date +%s; }
jump() { sh_ "date @$1 >/dev/null; am broadcast -a android.intent.action.TIME_SET --receiver-include-background >/dev/null 2>&1"; }
state() {
  echo "  ekran: $(sh_ dumpsys power | grep -m1 -o 'mWakefulness=[A-Za-z]*')"
  echo "  ustte: $(sh_ dumpsys activity activities | grep -m1 -E 'topResumedActivity|ResumedActivity' | grep -o "$P/[.A-Za-z]*")"
  echo "  bildirim: $(sh_ dumpsys notification --noredact | grep -c "NotificationRecord.*pkg=$P")"
  echo "  ses: $(sh_ dumpsys audio | grep -E 'usage=USAGE_ALARM' | grep -c 'state:started')"
  echo "  son ses kaydı: $(sh_ cat /data/user_de/0/$P/files/kayit.txt | grep -E 'başladı|başlamadı' | tail -1)"
}
# check AD: ekran açık, alarm ekranı üstte ve alarm sesi çalıyor olmalı.
check() {
  for _ in $(seq 20); do
    s=$(state)
    if grep -q Awake <<<"$s" && grep -q AlarmActivity <<<"$s" && ! grep -q 'ses: 0' <<<"$s"; then echo "GECTI: $1"; echo "$s"; shot "$2"; return; fi
    sleep 2
  done
  echo "KALDI: $1"; echo "$s"; shot "$2"; fail=1
}
shot() { adb exec-out screencap -p > "shots/$1.png"; }
sleepy() { sh_ input keyevent KEYCODE_SLEEP; sleep 2; sh_ am kill $P; sh_ dumpsys deviceidle force-idle >/dev/null; }

adb install -r -g app/build/outputs/apk/debug/app-debug.apk >/dev/null
# İlk kurulum: hiçbir izin verilmemiş. Tek düğme bildirim iznini sordurmalı.
tap() { # tap METIN: ekranda bu yazıyı bulup dokunur
  for _ in $(seq 10); do
    sh_ uiautomator dump /sdcard/u.xml >/dev/null 2>&1
    b=$(sh_ cat /sdcard/u.xml | grep -oE "text=\"$1\"[^>]*bounds=\"[^\"]*\"" | head -1 | grep -oE '\[[0-9]+,[0-9]+\]\[[0-9]+,[0-9]+\]' | tr '[],' '   ')
    [ -n "$b" ] && { set -- $b; sh_ input tap $(( ($1+$3)/2 )) $(( ($2+$4)/2 )); return 0; }
    sleep 1
  done; return 1
}
sh_ am force-stop $P; sh_ pm clear $P >/dev/null; sh_ pm revoke $P android.permission.POST_NOTIFICATIONS
sh_ am start -W -n $P/.MainActivity >/dev/null; sleep 5; shot ilk-1
tap "İzin ver" && sleep 3 && shot ilk-2 && tap "Allow"; sleep 3; shot ilk-3
if sh_ dumpsys package $P | grep -q 'POST_NOTIFICATIONS: granted=true'; then echo "GECTI: ilk açılışta bildirim izni"; else echo "KALDI: bildirim izni"; fail=1; fi
sh_ dumpsys deviceidle whitelist +$P >/dev/null
sh_ am force-stop $P; sh_ pm clear $P >/dev/null; sh_ pm grant $P android.permission.POST_NOTIFICATIONS
# Telefon yeni açıldığında "durduruldu" haberi saniyelerce gecikip yeni kurulan alarmı silebiliyor; önce bitmesi beklenir.
sh_ am wait-for-broadcast-idle >/dev/null 2>&1
T=$(( ($(now) / 60 + 2) * 60 ))           # ilaç saati: iki dakika sonrası
M=$(( 10#$(sh_ date -d "@$T" +%H) * 60 + 10#$(sh_ date -d "@$T" +%M) ))
J="[{&quot;id&quot;:&quot;soguk&quot;,&quot;name&quot;:&quot;Deneme ilacı&quot;,&quot;times&quot;:[{&quot;minute&quot;:$M,&quot;since&quot;:$(now)000}]}]"
echo "<?xml version='1.0' encoding='utf-8' standalone='yes' ?><map><string name=\"medicines\">$J</string></map>" > /tmp/ilac.xml
adb push /tmp/ilac.xml /data/local/tmp/ilac.xml >/dev/null
sh_ "chmod 644 /data/local/tmp/ilac.xml; run-as $P mkdir -p shared_prefs; run-as $P cp /data/local/tmp/ilac.xml shared_prefs/ilac.xml"
sh_ am start -W -n $P/.MainActivity >/dev/null; sleep 5; shot soguk-0
sh_ input keyevent KEYCODE_HOME; sleep 2; sleepy
echo "kurulu alarm: $(sh_ dumpsys alarm | grep -A3 "RTC_WAKEUP.*$P" | grep -o 'origWhen=[^w]*' | head -1)"
d=$(( T - $(now) )); [ $d -gt 0 ] && sleep $d
check "uygulama kapalı, telefon uykuda" soguk-1

# Kimse cevap vermez; alarm ekranı açık kalır, ekran söner. Yarım saat sonra yeniden çalmalı.
sleep 5; sh_ input keyevent KEYCODE_SLEEP; sleep 185
[ "$(state | grep -c 'ses: 0')" = 1 ] && echo "GECTI: ses üç dakika sonra sustu" || { echo "KALDI: ses susmadı"; fail=1; }
sleepy; jump $(( T + 1795 )); sleep 6
check "cevapsız alarmın yarım saat sonraki tekrarı" soguk-2

# Gün boyu cevap yok; ertesi gün aynı saatte çalmalı.
sleep 5; sh_ input keyevent KEYCODE_SLEEP; sleep 185 # önceki alarmın sesi bitsin; gerçekte de arada saatler var
jump $(( T + 11400 )); sleep 5; sleepy
jump $(( T + 86395 )); sleep 6
check "ertesi gün" soguk-3

# Yeniden başlatma: uygulama hiç açılmadan bir sonraki gün çalmalı.
adb reboot; sleep 5; adb wait-for-device
for _ in $(seq 60); do [ "$(sh_ getprop sys.boot_completed)" = 1 ] && break; sleep 2; done
sleep 25; adb root >/dev/null; sleep 3; adb wait-for-device; sh_ wm dismiss-keyguard; sleep 5; sleepy
jump $(( T + 172795 )); sleep 6
check "yeniden başlatmadan sonra" soguk-4

# Zorla durdurma alarmı siler; uygulama açılınca bunu fark edip kaydetmeli.
sh_ dumpsys deviceidle unforce >/dev/null
sh_ am force-stop $P; sh_ input keyevent KEYCODE_WAKEUP; sh_ am start -W -n $P/.MainActivity >/dev/null; sleep 4; shot durdurma
if sh_ cat /data/user_de/0/$P/files/kayit.txt | grep -q 'kurulu alarm silinmiş'; then echo "GECTI: zorla durdurma fark edildi"; else echo "KALDI: zorla durdurma"; fail=1; fi

# Ekran kilidi (PIN) varken yeniden başlatma: kilit hiç açılmadan da çalmalı.
sh_ locksettings set-pin 1234; sleep 2
adb reboot; sleep 5; adb wait-for-device
for _ in $(seq 60); do [ "$(sh_ getprop sys.boot_completed)" = 1 ] && break; sleep 2; done
sleep 20; adb root >/dev/null; sleep 3; adb wait-for-device
echo "kullanıcı durumu: $(sh_ dumpsys activity users | grep -o 'RUNNING_[A-Z]*' | head -1)"
sh_ input keyevent KEYCODE_SLEEP; jump $(( T + 259195 )); sleep 6
check "PIN kilidi açılmadan" soguk-5
sh_ cat /data/user_de/0/$P/files/kayit.txt | tail -60
exit $fail
