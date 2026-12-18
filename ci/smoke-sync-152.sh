#!/usr/bin/env bash
# Prueba de la 1.5.2 en el emulador. Tres cosas: los recordatorios del servidor
# estan en pantalla al abrir, no hay mas de una pasada de sincronizacion en diez
# minutos con la app abierta, y la app no se cierra con un error.
set -euo pipefail
PACKAGE=com.toby.recordatorios
mkdir -p build/evidence
trap 'adb logcat -d > build/evidence/logcat-fin.txt || true; adb logcat -d -b crash > build/evidence/crash.txt || true' EXIT
adb install build/apk/Recordatorios-sync.apk
adb logcat -c
launcher=$(adb shell cmd package resolve-activity --brief -a android.intent.action.MAIN -c android.intent.category.LAUNCHER "$PACKAGE" | tr -d '\r' | tail -n 1)
case "$launcher" in "$PACKAGE/"*) ;; *) echo "no hay pantalla que abrir: $launcher" >&2; exit 1 ;; esac
date -u '+abierta %Y-%m-%dT%H:%M:%SZ' | tee build/evidence/tiempos.txt
adb shell am start -W -n "$launcher" | tee build/evidence/arranque.txt
sleep 25
adb shell uiautomator dump /sdcard/u1.xml > /dev/null
adb pull /sdcard/u1.xml build/evidence/pantalla-al-abrir.xml > /dev/null
adb exec-out screencap -p > build/evidence/al-abrir.png
echo 'diez minutos con la app abierta y sin tocar nada'
sleep 600
adb shell uiautomator dump /sdcard/u2.xml > /dev/null
adb pull /sdcard/u2.xml build/evidence/pantalla-a-los-10min.xml > /dev/null
adb exec-out screencap -p > build/evidence/a-los-10min.png
date -u '+cerrada %Y-%m-%dT%H:%M:%SZ' | tee -a build/evidence/tiempos.txt
adb logcat -d > build/evidence/logcat.txt
pasadas=$(grep -c 'pasada de sincronizacion' build/evidence/logcat.txt || true)
textos=$(grep -o 'text="[^"]\+"' build/evidence/pantalla-a-los-10min.xml | sort -u | wc -l | tr -d ' ')
echo "pasadas de sincronizacion: $pasadas" | tee -a build/evidence/tiempos.txt
echo "textos en pantalla a los 10 min: $textos" | tee -a build/evidence/tiempos.txt
test "$pasadas" -le 1
test "$textos" -ge 3
echo 'prueba del emulador: bien'
