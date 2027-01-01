#!/bin/bash
# Usage: deb.sh <app folder> <out folder>
set -euo pipefail
top="$(cd "$(dirname "$0")/.." && pwd)"; version="$(sed -n 's/\r$//;s/^app\.version=//p' "$top/gradle.properties")"; root="$(mktemp -d)"
mkdir -p "$root/opt" "$root/usr/bin" "$root/DEBIAN"; cp -r "$1" "$root/opt/Shirabe"; ln -s /opt/Shirabe/bin/Shirabe "$root/usr/bin/shirabe"
install -Dm644 "$top/packaging/shirabe.desktop" "$root/usr/share/applications/shirabe.desktop"
for n in 16 24 32 48 64 128 256 512; do install -Dm644 "$top/desktop/icons/$n.png" "$root/usr/share/icons/hicolor/${n}x$n/apps/shirabe.png"; done
install -Dm644 "$top/licences/LICENCES.txt" "$root/usr/share/doc/shirabe/copyright"
cat > "$root/DEBIAN/control" <<C
Package: shirabe
Version: $version
Architecture: amd64
Maintainer: Shirabe <noreply@github.com>
Installed-Size: $(du -sk "$root" | cut -f1)
Depends: libc6 (>= 2.31), libasound2 | libasound2t64, libfreetype6, libfontconfig1, libx11-6, libxext6, libxi6, libxrender1, libxtst6, libgl1, ca-certificates
Recommends: pkexec | policykit-1, xdg-utils, xdg-user-dirs, libasound2-plugins
Replaces: bbm-play
Conflicts: bbm-play
Section: sound
Priority: optional
Homepage: https://getshirabe.asf.run
Description: Music from YouTube, radio and your own files
 Shirabe needs no account and shows no ads. It has synchronised lyrics, an
 equaliser with measured headphone corrections, lossless concerts and radio.
C
find "$root" -type d -exec chmod 755 {} +; mkdir -p "$2"
dpkg-deb --root-owner-group -Zxz --build "$root" "$2/Shirabe-$version-Linux-x86_64.deb"; rm -rf "$root"
