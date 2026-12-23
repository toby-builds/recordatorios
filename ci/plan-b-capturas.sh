#!/usr/bin/env bash
# Instala el APK, lo abre y saca capturas. Va en un solo archivo porque el paso
# del emulador ejecuta cada linea por separado.
set -x
APK=apk/app-offline-release.apk
ls -l "$APK"
adb install -r "$APK"
adb shell appops set com.toby.recordatorios.planb SCHEDULE_EXACT_ALARM allow || true
adb shell pm grant com.toby.recordatorios.planb android.permission.POST_NOTIFICATIONS || true
adb shell cmd locale set-app-locales com.toby.recordatorios.planb --locales es-ES || true
adb shell settings put system screen_off_timeout 1800000 || true
mkdir -p capturas
adb shell am start -W -n com.toby.recordatorios.planb/de.jeanlucmakiola.agendula.DefaultNameAlias || true
sleep 20
adb exec-out screencap -p > capturas/98-cruda-arranque.png || true
adb shell dumpsys window | grep -i "mCurrentFocus" > capturas/97-foco.txt || true
cd capturas
maestro test ../flujos/plan-b.yaml || true
adb exec-out screencap -p > 99-cruda-final.png || true
adb logcat -d > 96-logcat.txt || true
grep -i "AndroidRuntime\|FATAL" 96-logcat.txt | tail -30 > 95-crash.txt || true
ls -l
