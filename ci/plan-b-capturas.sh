#!/usr/bin/env bash
# Instala el APK en el emulador y saca las capturas. Va en un solo archivo
# porque el paso del emulador ejecuta cada linea por separado.
set -x
APK=apk/app-offline-release.apk
ls -l "$APK"
adb install -r "$APK"
adb shell appops set com.toby.recordatorios.planb SCHEDULE_EXACT_ALARM allow || true
adb shell pm grant com.toby.recordatorios.planb android.permission.POST_NOTIFICATIONS || true
adb shell cmd locale set-app-locales com.toby.recordatorios.planb --locales es-ES || true
adb shell settings put system screen_off_timeout 1800000 || true
mkdir -p capturas
cd capturas
maestro test ../flujos/plan-b.yaml || true
ls -l
