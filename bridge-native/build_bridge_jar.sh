#!/usr/bin/env bash
# Compiles the patched arc.backend.sdl classes + GameBootstrap into veimind-bridge.jar.
# Usage: ./build_bridge_jar.sh [path/to/Mindustry.jar] [JDK17_home]
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
PROJ_ROOT="$(cd "$ROOT/.." && pwd)"
JDK="${2:-${JAVA_HOME:-}}"
JAVAC="$JDK/bin/javac"
JAR="$JDK/bin/jar"

JAR_PATH="${1:-$ROOT/deps/Mindustry.jar}"
mkdir -p "$ROOT/deps"
if [[ ! -f "$JAR_PATH" ]]; then
  echo "Downloading Mindustry.jar v160.9..."
  curl -fL --retry 3 -o "$JAR_PATH" "https://github.com/Anuken/Mindustry/releases/download/v160.9/Mindustry.jar" || \
  curl -fL --retry 3 -o "$JAR_PATH" "https://v4.gh-proxy.org/https://github.com/Anuken/Mindustry/releases/download/v160.9/Mindustry.jar"
fi

OUT="$ROOT/build/classes"
rm -rf "$OUT"
mkdir -p "$OUT"
find "$ROOT/java-src" -name "*.java" > "$OUT/sources.txt"
"$JAVAC" --release 17 -encoding UTF-8 -cp "$JAR_PATH" -d "$OUT" @"$OUT/sources.txt"
"$JAR" cf "$PROJ_ROOT/app/src/main/assets/bridge/veimind-bridge.jar" -C "$OUT" .
echo "Built $PROJ_ROOT/app/src/main/assets/bridge/veimind-bridge.jar"
