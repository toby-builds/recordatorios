#!/usr/bin/env bash
# Instala el APK, lo abre y saca capturas con adb en cada etapa. Va en un solo
# archivo porque el paso del emulador ejecuta cada linea por separado.
set -x
APK=apk/app-offline-release.apk
ls -l "$APK"
adb install -r "$APK"
adb shell appops set com.toby.recordatorios.planb SCHEDULE_EXACT_ALARM allow || true
adb shell pm grant com.toby.recordatorios.planb android.permission.POST_NOTIFICATIONS || true
adb shell cmd locale set-app-locales com.toby.recordatorios.planb --locales es-ES || true
adb shell settings put system screen_off_timeout 1800000 || true
mkdir -p capturas
adb logcat -c || true
adb shell am start -W -n com.toby.recordatorios.planb/de.jeanlucmakiola.agendula.DefaultNameAlias || true
sleep 15
adb exec-out screencap -p > capturas/01-inicio.png || true
maestro test flujos/paso1.yaml || true
sleep 4
adb exec-out screencap -p > capturas/02-tras-habilitar.png || true
maestro test flujos/paso2.yaml || true
sleep 4
adb exec-out screencap -p > capturas/03-lista.png || true
maestro test flujos/paso3.yaml || true
sleep 4
adb exec-out screencap -p > capturas/04-nueva-tarea.png || true
adb shell dumpsys window | grep -i mCurrentFocus > capturas/97-foco.txt || true
adb logcat -d > capturas/96-logcat.txt || true
grep -i "AndroidRuntime\|FATAL EXCEPTION" capturas/96-logcat.txt | tail -20 > capturas/95-crash.txt || true
ls -l capturas
