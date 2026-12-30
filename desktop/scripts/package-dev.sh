#!/usr/bin/env bash
# A ready package of Librera Desktop Dev for another Linux x86_64 computer: the program with its own
# Java runtime and MuPDF, and the install / uninstall scripts. Nothing is built there.
#
#   desktop/scripts/package-dev.sh   ->  desktop/build/dist/librera-desktop-dev-<version>-linux-x86_64.tar.gz
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
DESKTOP="$(cd "$HERE/.." && pwd)"
LIBRERA_DESKTOP_BUILD_ONLY=1 "$HERE/install-dev.sh"

VERSION="$(sed -n 's/^version = "\(.*\)"/\1/p' "$DESKTOP/build.gradle.kts")-$(git -C "$DESKTOP" rev-parse --short HEAD)"
NAME="librera-desktop-dev-$VERSION-linux-x86_64"
STAGE="$DESKTOP/build/dist/$NAME"
mkdir -p "$DESKTOP/build/dist"
[ -e "$STAGE" ] && mv "$STAGE" "$STAGE.old.$$" && rm -r "$STAGE.old.$$"
mkdir -p "$STAGE/app"
cp -a "$DESKTOP/build/install/librera-desktop-dev"/. "$STAGE/app"/
cp -a "$DESKTOP/build/runtime" "$STAGE/app/runtime"
cp "$DESKTOP/../librera-round-128.png" "$STAGE/icon.png"
cp "$HERE/install-dev.sh" "$STAGE/install.sh"
cp "$HERE/uninstall-dev.sh" "$STAGE/uninstall.sh"
cat > "$STAGE/CZYTAJ.txt" <<'EOF'
Librera Desktop Dev - paczka dla Linuksa x86_64 (Manjaro/Arch, KDE)

Instalacja dla bieżącego użytkownika (bez roota):
    ./install.sh
Start: menu KDE > Biuro > Librera Desktop Dev, albo ~/.local/bin/librera-desktop-dev [książka]
Usunięcie programu (dane i hasła zostają):      ./uninstall.sh
Usunięcie także danych, ustawień i haseł:       ./uninstall.sh --purge-data

Program ma własną Javę i MuPDF. Z systemu bierze tylko: freetype2, openssl, zlib, biblioteki X11
(XWayland) i fontconfig - na pulpicie KDE są zawsze - oraz zaufane urzędy certyfikacji systemu
(/etc/ssl/certs/java/cacerts): prywatne CA (np. dla domowego Nextclouda lub Trilium) muszą być
zainstalowane w systemie (trust anchor + update-ca-trust).

Po instalacji: Synchronizacja > Konto WebDAV / Nextcloud oraz TriliumNext > Ustawienia -
hasła trafiają do KWallet tego komputera.
EOF
tar -C "$DESKTOP/build/dist" -czf "$DESKTOP/build/dist/$NAME.tar.gz" "$NAME"
sha256sum "$DESKTOP/build/dist/$NAME.tar.gz" | sed "s|$DESKTOP/build/dist/||" > "$DESKTOP/build/dist/$NAME.tar.gz.sha256"
ls -la "$DESKTOP/build/dist/$NAME.tar.gz"
