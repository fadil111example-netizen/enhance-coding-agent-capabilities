#!/usr/bin/env bash
# Kontrol Nexus Bridge: start | stop | restart | status | logs | foreground
# Variabel (opsional): PORT=8000 HOST=127.0.0.1 BRIDGE_TOKEN=... REA_CMD="rea mcp" REA_IDLE_MS=600000
set -u
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PIDFILE="$DIR/bridge.pid"
LOGFILE="$DIR/bridge.log"
PORT="${PORT:-8000}"
HOST="${HOST:-127.0.0.1}"
export PORT HOST

# Muat nvm bila ada (Node dipasang lewat nvm)
if ! command -v node >/dev/null 2>&1 && [ -s "$HOME/.nvm/nvm.sh" ]; then . "$HOME/.nvm/nvm.sh"; fi
command -v node >/dev/null 2>&1 || { echo "Node.js tidak ditemukan. Jalankan install.sh dulu."; exit 1; }

is_running() { [ -f "$PIDFILE" ] && kill -0 "$(cat "$PIDFILE")" 2>/dev/null; }

health() { curl -fsS --max-time 3 "http://127.0.0.1:$PORT/healthz" 2>/dev/null; }

case "${1:-status}" in
  start)
    if is_running; then echo "Sudah berjalan (PID $(cat "$PIDFILE"))."; health || true; exit 0; fi
    # Hentikan supergateway lama yang memakai port yang sama (bila ada)
    if command -v pgrep >/dev/null 2>&1; then
      old="$(pgrep -f "supergateway.*--port $PORT" || true)"
      [ -n "$old" ] && { echo "Menghentikan supergateway lama ($old)…"; kill $old 2>/dev/null || true; sleep 1; }
    fi
    # stdin dari /dev/null: wajib agar proses tidak ikut mati saat sesi ditutup
    nohup node "$DIR/nexus-bridge.mjs" >>"$LOGFILE" 2>&1 < /dev/null &
    echo $! > "$PIDFILE"
    for _ in 1 2 3 4 5 6 7 8 9 10; do sleep 0.5; health >/dev/null && break; done
    if health >/dev/null; then echo "✅ Bridge aktif: http://127.0.0.1:$PORT/mcp (PID $(cat "$PIDFILE"))"; health; echo
    else echo "❌ Gagal start. Lihat log:"; tail -n 20 "$LOGFILE"; rm -f "$PIDFILE"; exit 1; fi
    echo "Tips HP: jalankan 'termux-wake-lock' di Termux agar tidak dimatikan Android."
    ;;
  stop)
    if is_running; then kill "$(cat "$PIDFILE")" 2>/dev/null; sleep 1; kill -9 "$(cat "$PIDFILE")" 2>/dev/null || true; rm -f "$PIDFILE"; echo "Dihentikan."
    else echo "Tidak berjalan."; rm -f "$PIDFILE"; fi
    ;;
  restart) "$0" stop; "$0" start ;;
  status)
    if is_running; then echo "Berjalan (PID $(cat "$PIDFILE"))"; health || echo "(health tidak menjawab)"; echo
    else echo "Tidak berjalan."; fi
    ;;
  logs) tail -n "${2:-60}" -f "$LOGFILE" ;;
  foreground|fg) exec node "$DIR/nexus-bridge.mjs" ;;
  *) echo "Pemakaian: $0 {start|stop|restart|status|logs|foreground}"; exit 2 ;;
esac
