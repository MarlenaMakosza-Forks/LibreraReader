#!/usr/bin/env bash
# Removes the program, its launcher, menu entry and icon. The reader's own data stays:
#   ~/.config/librera-desktop-dev       settings (no token in it)
#   ~/.local/share/librera-desktop-dev  library, positions, highlights, the Trilium queue
#   the ETAPI token in KWallet
# --purge-data removes those three too (a queue not yet sent is lost then).
set -euo pipefail

APP="${LIBRERA_DESKTOP_PREFIX:-$HOME/.local/lib/librera-desktop-dev}"
SHARE="${XDG_DATA_HOME:-$HOME/.local/share}"
CONFIG="${XDG_CONFIG_HOME:-$HOME/.config}"

[ -f "$APP/bin/librera-desktop-dev" ] && rm -r "$APP"
rm -f "$HOME/.local/bin/librera-desktop-dev" "$SHARE/applications/librera-desktop-dev.desktop" \
  "$SHARE/icons/hicolor/128x128/apps/librera-desktop-dev.png" "$SHARE/kio/servicemenus/librera-desktop-dev.desktop"
command -v kbuildsycoca6 >/dev/null && kbuildsycoca6 >/dev/null 2>&1 || true
command -v update-desktop-database >/dev/null && update-desktop-database -q "$SHARE/applications" || true

if [ "${1:-}" = "--purge-data" ]; then
  rm -r "$CONFIG/librera-desktop-dev" "$SHARE/librera-desktop-dev" 2>/dev/null || true
  secret-tool clear application librera-desktop-dev service trilium-etapi 2>/dev/null || true
  echo "Removed the program and its data."
else
  echo "Removed the program. Kept: $CONFIG/librera-desktop-dev, $SHARE/librera-desktop-dev, the token in KWallet."
fi
