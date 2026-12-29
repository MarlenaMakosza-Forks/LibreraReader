#!/usr/bin/env bash
# Builds MuPDF's own Java bindings (com.artifex.mupdf.fitz) for Linux x86_64 from the very MuPDF tree
# the Android build uses (Builder/mupdf-<version>, with Librera's patches applied by link_to_mupdf_*.sh).
# The tree is copied first (reflink on btrfs): MuPDF's build writes into its source folder.
#
#   desktop/scripts/build-mupdf.sh [path-to-mupdf-tree]
#
# Output: desktop/build/mupdf/{libmupdf.jar,libmupdf_java64.so}
set -euo pipefail

DESKTOP="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
REPO="$(cd "$DESKTOP/.." && pwd)"
VERSION="$(sed -n 's/^VERSION_TAG="\(.*\)"/\1/p' "$REPO"/Builder/link_to_mupdf_1.28.6.sh)"
SRC="${1:-${MUPDF_SRC:-}}"
if [ -z "$SRC" ]; then
  # a worktree has no Builder/mupdf-* of its own: take the main checkout's
  for d in "$REPO/Builder/mupdf-$VERSION" "$(git -C "$REPO" rev-parse --path-format=absolute --git-common-dir)/../Builder/mupdf-$VERSION"; do
    [ -f "$d/Makefile" ] && SRC="$d" && break
  done
fi
[ -n "$SRC" ] && [ -f "$SRC/Makefile" ] || { echo "MuPDF $VERSION not found: run Builder/link_to_mupdf_1.28.6.sh or pass its path" >&2; exit 1; }

OUT="$DESKTOP/build/mupdf"
WORK="$DESKTOP/build/mupdf-src"
if [ -f "$OUT/libmupdf.jar" ] && [ -f "$OUT/libmupdf_java64.so" ] && [ -z "${FORCE:-}" ]; then
  echo "MuPDF Java already built in $OUT (FORCE=1 to rebuild)"
  exit 0
fi
echo "MuPDF $VERSION from $SRC"
mkdir -p "$WORK" "$OUT"
rsync -a --delete --exclude .git --exclude platform/librera --exclude build "$SRC"/ "$WORK"/

JAVA_HOME="${JAVA_HOME:-$(dirname "$(dirname "$(readlink -f "$(command -v javac)")")")}"
# --release 8: today's javac no longer takes MuPDF's -source 1.7
make -C "$WORK" -j"$(nproc)" java build=release JAVA_HOME="$JAVA_HOME" JAVAC_FLAGS="--release 8 -nowarn"
cp "$WORK/build/java/release/libmupdf.jar" "$WORK/build/java/release/libmupdf_java64.so" "$OUT"/
cp "$WORK/COPYING" "$OUT/MUPDF-COPYING"
echo "OK: $OUT"
