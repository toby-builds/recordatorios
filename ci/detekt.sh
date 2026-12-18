#!/usr/bin/env bash
# Análisis de Kotlin con detekt, a propósito por fuera de Gradle: este repo va con
# Gradle 9.9.2, AGP 9.4.1 y Kotlin 2.4.21, y un plugin de detekt que no esté al día
# se lleva por delante el build entero. El jar suelto analiza lo mismo y no toca la
# compilación.
#
#   bash ci/detekt.sh                      -> analiza; si hay algo fuera de la línea base, sale rojo
#   bash ci/detekt.sh --generar-linea-base -> escribe ci/detekt-baseline.xml con lo que ya hay
set -euo pipefail

VERSION=1.23.8
JAR="${DETEKT_JAR:-$HOME/.detekt/detekt-cli-$VERSION-all.jar}"
URL="https://repo1.maven.org/maven2/io/gitlab/arturbosch/detekt/detekt-cli/$VERSION/detekt-cli-$VERSION-all.jar"

if [ ! -f "$JAR" ]; then
  mkdir -p "$(dirname "$JAR")"
  echo "Bajando detekt $VERSION"
  curl -fsSL -o "$JAR" "$URL"
fi

# Código de producción: main y las variantes (full/offline, sync, debug). Las
# pruebas quedan fuera para que el trabajo rápido siga siendo rápido.
FUENTES="app/src/main/java,app/src/debug/java,app/src/full/java,app/src/offline/java,app/src/sync/java"

mkdir -p app/build/reports/detekt
BASE=ci/detekt-baseline.xml

ARGS=(
  --input "$FUENTES"
  --parallel
  --jvm-target 21
  --report "html:app/build/reports/detekt/detekt.html"
  --report "xml:app/build/reports/detekt/detekt.xml"
)

if [ "${1:-}" = "--generar-linea-base" ]; then
  ARGS+=(--baseline "$BASE" --create-baseline)
  echo "Generando la línea base en $BASE"
else
  if [ ! -f "$BASE" ]; then
    echo "Falta $BASE: genérala con 'bash ci/detekt.sh --generar-linea-base' en una corrida." >&2
    exit 1
  fi
  ARGS+=(--baseline "$BASE")
fi

java -jar "$JAR" "${ARGS[@]}"
