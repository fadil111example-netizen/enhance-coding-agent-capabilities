#!/usr/bin/env bash
# Pemasang Nexus Bridge — jalankan DI DALAM Debian proot (atau Linux/PC/VPS apa pun).
#   curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/koding-agent/main/rea-bridge/install.sh | bash
# Opsional: RAW_BASE=<url folder rea-bridge mentah> bash install.sh
set -euo pipefail

RAW_BASE="${RAW_BASE:-https://raw.githubusercontent.com/fadil111example-netizen/koding-agent/main/rea-bridge}"
DEST="${NEXUS_BRIDGE_DIR:-$HOME/nexus-bridge}"
SUDO=""; [ "$(id -u)" -ne 0 ] && command -v sudo >/dev/null 2>&1 && SUDO="sudo"

say() { printf '\033[1;36m▶ %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m⚠ %s\033[0m\n' "$*"; }

node_major() { node -p 'process.versions.node.split(".")[0]' 2>/dev/null || echo 0; }

say "Memeriksa Node.js (butuh 18+)…"
if [ "$(node_major)" -lt 18 ]; then
  if command -v apt-get >/dev/null 2>&1; then
    say "Memasang Node.js lewat apt…"
    $SUDO apt-get update -y
    $SUDO apt-get install -y curl ca-certificates file git nodejs npm
  fi
  if [ "$(node_major)" -lt 18 ]; then
    say "Node dari apt terlalu lama/tidak ada → memasang Node 22 lewat nvm…"
    export NVM_DIR="$HOME/.nvm"
    [ -s "$NVM_DIR/nvm.sh" ] || curl -fsSL https://raw.githubusercontent.com/nvm-sh/nvm/v0.40.1/install.sh | bash
    # shellcheck disable=SC1091
    . "$NVM_DIR/nvm.sh"
    nvm install 22
    nvm alias default 22
  fi
fi
say "Node: $(node -v)"

say "Mengunduh bridge ke $DEST …"
mkdir -p "$DEST"
SELF_DIR="$(cd "$(dirname "${BASH_SOURCE[0]:-$0}")" 2>/dev/null && pwd || echo "")"
for f in nexus-bridge.mjs nexus-bridge.sh; do
  if [ -n "$SELF_DIR" ] && [ -f "$SELF_DIR/$f" ] && [ "$SELF_DIR" != "$DEST" ]; then
    cp "$SELF_DIR/$f" "$DEST/$f"
  elif [ ! -f "$DEST/$f" ] || [ -z "$SELF_DIR" ] || [ "$SELF_DIR" != "$DEST" ]; then
    curl -fsSL "$RAW_BASE/$f" -o "$DEST/$f"
  fi
done
chmod +x "$DEST/nexus-bridge.sh" "$DEST/nexus-bridge.mjs"

say "Memeriksa REA…"
if command -v rea >/dev/null 2>&1; then
  say "REA ditemukan: $(command -v rea)"
else
  warn "perintah 'rea' belum ada. Mencoba memasang 'rea-agents' (npm)…"
  npm install -g rea-agents >/dev/null 2>&1 && say "REA terpasang." || \
    warn "Gagal otomatis. Bridge tetap jalan (tool debian_* aktif). Pasang REA manual lalu set REA_CMD, mis. REA_CMD='npx -y rea-agents mcp'."
fi

# Alias praktis
if ! grep -q 'nexus-bridge.sh' "$HOME/.bashrc" 2>/dev/null; then
  echo "alias nexus-bridge='$DEST/nexus-bridge.sh'" >> "$HOME/.bashrc"
fi

say "Selesai ✅"
cat <<EOF

Jalankan:   $DEST/nexus-bridge.sh start
Status:     $DEST/nexus-bridge.sh status
Log:        $DEST/nexus-bridge.sh logs
Hentikan:   $DEST/nexus-bridge.sh stop

Di aplikasi Nexus Agent → tab MCP → REA → endpoint: http://127.0.0.1:8000/mcp
EOF
