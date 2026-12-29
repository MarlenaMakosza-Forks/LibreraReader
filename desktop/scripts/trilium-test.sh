#!/usr/bin/env bash
# The desktop's test TriliumNext: a container of its own, on 127.0.0.1 only, with its own data.
#
#   desktop/scripts/trilium-test.sh start|stop|status
#
# Its data is ~/librera-desktop-test/trilium-data, first copied from the Android test environment
# (~/librera-trilium-test, the Waydroid task's: test token, private test CA, "Biblioteka testowa").
# Nothing here touches that environment, a private Trilium or the network beyond localhost.
set -euo pipefail

NAME=librera-desktop-trilium-test
HOME_DIR="${LIBRERA_DESKTOP_TEST:-$HOME/librera-desktop-test}"
SEED="${LIBRERA_TRILIUM_TEST:-$HOME/librera-trilium-test}"
PORT="${LIBRERA_DESKTOP_TRILIUM_PORT:-8444}"
IMAGE="${LIBRERA_TRILIUM_IMAGE:-triliumnext/trilium:latest}"

case "${1:-status}" in
  start)
    if [ ! -d "$HOME_DIR/trilium-data" ]; then
      [ -f "$SEED/data/document.db" ] || { echo "No seed at $SEED: create a test Trilium there first" >&2; exit 1; }
      mkdir -p "$HOME_DIR/ca"
      cp -a --reflink=auto "$SEED/data" "$HOME_DIR/trilium-data"
      cp "$SEED/ca/ca.crt" "$HOME_DIR/ca/ca.crt"
      install -m600 "$SEED/token.txt" "$HOME_DIR/token.txt"
    fi
    if docker container inspect "$NAME" >/dev/null 2>&1; then
      docker start "$NAME" >/dev/null
    else
      docker run -d --name "$NAME" --label librera.test=desktop \
        -p "127.0.0.1:$PORT:8080" -v "$HOME_DIR/trilium-data:/home/node/trilium-data" "$IMAGE" >/dev/null
    fi
    for _ in $(seq 60); do
      curl -sf --cacert "$HOME_DIR/ca/ca.crt" "https://127.0.0.1:$PORT/etapi/app-info" -H "Authorization: $(cat "$HOME_DIR/token.txt")" >/dev/null && break
      sleep 1
    done
    echo "Trilium: https://127.0.0.1:$PORT  (CA $HOME_DIR/ca/ca.crt, token in $HOME_DIR/token.txt)"
    ;;
  stop)
    docker stop "$NAME" >/dev/null && echo "stopped $NAME"
    ;;
  status)
    docker ps -a --filter "name=^$NAME\$" --format '{{.Names}} {{.Status}} {{.Ports}}'
    ;;
  *)
    echo "usage: $0 start|stop|status" >&2
    exit 2
    ;;
esac
