#!/bin/bash
# Makes the app's folder with its own Java and FFmpeg.
# Usage: app.sh <linux-x64|windows-x64|windows-arm64> <ffmpeg program> <out folder>
set -euo pipefail
top="$(cd "$(dirname "$0")/.." && pwd)"; system="$1"; ffmpeg="$2"; out="$3"
version="$(sed -n 's/^app.version=//p' "$top/gradle.properties")"
work="$(mktemp -d)"; python="$(command -v python3 || command -v python)"
native() { if command -v cygpath >/dev/null; then cygpath -w "$1"; else echo "$1"; fi; }
"$python" "$top/packaging/prune.py" "$top/desktop/build/classpath.txt" "$(native "$work/input")" "$system"
mkdir "$work/input/parts"; cp "$ffmpeg" "$work/input/parts/"; cp "$top/licences/LICENCES.txt" "$work/input/parts/"
case "$system" in windows*) icon="$top/desktop/icons/bbm-play.ico";; *) icon="$top/desktop/icons/512.png"; chmod 755 "$work/input/parts/ffmpeg";; esac
mkdir -p "$out"
"$JAVA_HOME/bin/jpackage" --type app-image --name BBM-play --app-version "$version" --vendor xskysharma --description BBM-play --copyright "GPL-3.0" \
  --icon "$(native "$icon")" --input "$(native "$work/input")" --main-jar bbm-play.jar --main-class app.bbmplay.MainKt --dest "$(native "$out")" \
  --add-modules java.base,java.desktop,java.logging,java.management,java.naming,java.xml,java.scripting,java.sql,jdk.unsupported,jdk.crypto.ec,jdk.security.auth,jdk.accessibility,jdk.localedata,jdk.zipfs,jdk.httpserver,jdk.dynalink,java.datatransfer \
  --jlink-options "--strip-debug --no-man-pages --no-header-files --compress zip-6 --include-locales=en,hi,de,fr,es,pt,it,ru,ja,ko,zh,ar,tr,id,pl,nl" \
  --java-options '-Dbbmplay.parts=$APPDIR/parts' --java-options "-Dbbmplay.version=$version" --java-options -Xmx900m --java-options -XX:+UseG1GC --java-options -XX:G1PeriodicGCInterval=30000 --java-options -XX:MinHeapFreeRatio=15 --java-options -XX:MaxHeapFreeRatio=30 \
  --java-options --enable-native-access=ALL-UNNAMED --java-options --add-opens=java.desktop/sun.awt.X11=ALL-UNNAMED
rm -rf "$work"; du -sh "$out/BBM-play"
