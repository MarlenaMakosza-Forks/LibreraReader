#!/usr/bin/env bash
# Builds Librera Desktop Dev and installs it for this user only:
#   ~/.local/lib/librera-desktop-dev      the program, with a Java runtime of its own (jlink)
#   ~/.local/bin/librera-desktop-dev      the launcher
#   ~/.local/share/applications/librera-desktop-dev.desktop, and its icon
# No root, no system packages, no default file associations: Dolphin offers
# "Otwórz w Librera Desktop Dev" on PDF and EPUB files (right-click menu). Settings and data stay in the XDG folders
# (~/.config/librera-desktop-dev, ~/.local/share/librera-desktop-dev) and survive a reinstall.
set -euo pipefail

HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
APP="${LIBRERA_DESKTOP_PREFIX:-$HOME/.local/lib/librera-desktop-dev}"
BIN="$HOME/.local/bin"
SHARE="${XDG_DATA_HOME:-$HOME/.local/share}"

if [ -x "$HERE/app/bin/librera-desktop-dev" ]; then
  # an unpacked package (package-dev.sh): everything is built already
  DIST="$HERE/app"
  RUNTIME="$HERE/app/runtime"
  ICON="$HERE/icon.png"
else
  DESKTOP="$(cd "$HERE/.." && pwd)"
  "$DESKTOP/../gradlew" -p "$DESKTOP" installDist --console=plain -q
  DIST="$DESKTOP/build/install/librera-desktop-dev"
  ICON="$DESKTOP/../librera-round-128.png"

  # A runtime of just the modules the program uses: running needs no JDK, SDK or IDE
  RUNTIME="$DESKTOP/build/runtime"
  if [ ! -x "$RUNTIME/bin/java" ]; then
    MODULES=$(jdeps --print-module-deps --ignore-missing-deps --multi-release 21 --class-path "$DIST/lib/*" "$DIST"/lib/librera-desktop-*.jar)
    jlink --add-modules "$MODULES,jdk.crypto.cryptoki,jdk.localedata,jdk.zipfs" --strip-debug --no-header-files --no-man-pages \
      --output "$RUNTIME"
  fi
  [ -z "${LIBRERA_DESKTOP_BUILD_ONLY:-}" ] || exit 0
fi

mkdir -p "$APP" "$BIN" "$SHARE/applications" "$SHARE/icons/hicolor/128x128/apps"
# rsync writes new files beside the old and renames them: a window still open keeps its own
if command -v rsync >/dev/null; then
  rsync -a --delete "$DIST"/ "$APP"/ --exclude runtime
  rsync -a --delete "$RUNTIME"/ "$APP/runtime"/
else
  # without rsync: the old program moved aside first, so a window still open keeps its files
  [ -d "$APP" ] && mv "$APP" "$APP.old.$$"
  mkdir -p "$APP"
  cp -a "$DIST"/. "$APP"/
  [ -d "$APP/runtime" ] || cp -a "$RUNTIME" "$APP/runtime"
  rm -rf "$APP.old.$$"
fi
ln -sf "$APP/bin/librera-desktop-dev" "$BIN/librera-desktop-dev"
cp "$ICON" "$SHARE/icons/hicolor/128x128/apps/librera-desktop-dev.png"

cat > "$SHARE/applications/librera-desktop-dev.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=Librera Desktop Dev
GenericName=Czytnik książek
GenericName[en]=Book reader
Comment=PDF i EPUB, cytaty do TriliumNext
Comment[en]=PDF and EPUB, quotes to TriliumNext
Exec="$APP/bin/librera-desktop-dev" %f
Icon=librera-desktop-dev
Terminal=false
Categories=Office;Viewer;
StartupWMClass=com-foobnix-desktop-Main
EOF

# No MimeType above: a program in ~/.local/share/applications that names a type becomes its default
# when nothing chose one. Dolphin offers it from the right-click menu instead (a service menu).
mkdir -p "$SHARE/kio/servicemenus"
cat > "$SHARE/kio/servicemenus/librera-desktop-dev.desktop" <<EOF
[Desktop Entry]
Type=Service
MimeType=application/pdf;application/epub+zip;
Actions=open
X-KDE-Priority=TopLevel

[Desktop Action open]
Name=Otwórz w Librera Desktop Dev
Name[en]=Open in Librera Desktop Dev
Icon=librera-desktop-dev
Exec="$APP/bin/librera-desktop-dev" %f
EOF
chmod +x "$SHARE/kio/servicemenus/librera-desktop-dev.desktop"

command -v kbuildsycoca6 >/dev/null && kbuildsycoca6 >/dev/null 2>&1 || true
command -v update-desktop-database >/dev/null && update-desktop-database -q "$SHARE/applications" || true
echo "Installed: $APP"
echo "Start: menu KDE › Biuro › Librera Desktop Dev, or: $BIN/librera-desktop-dev [book]"
