# Nexus Bridge

Satu server MCP (Streamable HTTP) untuk dijalankan **di dalam Debian proot / Termux / PC / VPS**.
Tanpa dependensi — hanya Node.js 18+.

```
Nexus Agent (Android)  ──HTTP /mcp──▶  Nexus Bridge (Debian)  ──stdio──▶  rea mcp  (REA asli)
                                         └─ tool debian_*  (exec, file, grep, hexdump, strings, …)
```

## Kenapa lebih baik dari supergateway saja

| | supergateway | Nexus Bridge |
|---|---|---|
| Teruskan REA asli | ✅ | ✅ (semua tool apa adanya) |
| Tool file/exec **di Debian** | ❌ | ✅ `debian_*` |
| REA hanya jalan saat dipakai, mati saat idle (hemat baterai/RAM) | ❌ | ✅ (`REA_IDLE_MS`) |
| Tetap hidup walau REA belum terpasang + pesan perbaikan | ❌ | ✅ (`rea_status`) |
| CORS, health, token, session timeout | opsional | ✅ bawaan |
| Diagnosa `/sdcard` tidak ter-mount | ❌ | ✅ `debian_storage_check` |

## Pasang & jalankan

```bash
# di dalam Debian (sekali saja)
curl -fsSL https://github.com/fadil111example-netizen/enhance-coding-agent-capabilities/edit/main/rea-bridge/install.sh | bash

~/nexus-bridge/nexus-bridge.sh start      # jalankan di latar belakang
~/nexus-bridge/nexus-bridge.sh status
~/nexus-bridge/nexus-bridge.sh logs
~/nexus-bridge/nexus-bridge.sh stop
```

Di aplikasi: **MCP → REA** → endpoint `http://127.0.0.1:8000/mcp` → **Install & siapkan REA**.

> Hentikan supergateway lama dulu (port 8000 sama). Skrip `start` mencoba melakukannya otomatis.

## Agar file HP terlihat dari Debian

Debian proot hanya melihat penyimpanan HP bila di-bind:

```bash
# di Termux (sekali): izinkan penyimpanan
termux-setup-storage
# login Debian dengan bind
proot-distro login debian --bind /sdcard:/sdcard
# (alternatif) --bind /storage/emulated/0:/sdcard
```

Cek dari aplikasi: minta agen memanggil **`debian_storage_check`**.
Alias `/sdcard`, `/storage/emulated/0`, `/storage/self/primary` otomatis disamakan.

> Catatan: aplikasi Android **tidak bisa** membuka file di dalam Debian/Termux secara langsung (privat).
> Untuk file di Debian gunakan tool `debian_*`/REA; untuk file di `/sdcard` aplikasi membacanya sendiri
> (butuh izin **Akses semua file**) atau lewat bridge.

## Tool

`debian_info` · `debian_storage_check` · `debian_exec` · `debian_list_dir` · `debian_tree` · `debian_read_file` ·
`debian_write_file` · `debian_edit_file` · `debian_grep` · `debian_glob` · `debian_file_info` (SHA-256 + `file`) ·
`debian_hexdump` · `debian_strings` · `rea_status` + semua tool REA.

## Konfigurasi (env atau flag)

| Env | Default | Keterangan |
|---|---|---|
| `PORT` / `--port` | `8000` | |
| `HOST` / `--host` | `127.0.0.1` | `0.0.0.0` agar PC/HP lain bisa akses (**wajib** `BRIDGE_TOKEN`) |
| `BRIDGE_TOKEN` / `--token` | kosong | Bila diisi: header `Authorization: Bearer <token>` (isi juga di kolom Header aplikasi) |
| `REA_CMD` / `--rea-cmd` | `rea mcp` | mis. `npx -y rea-agents mcp` |
| `REA_IDLE_MS` | `600000` | Matikan REA setelah idle (0 = tidak pernah) |
| `REA_TIMEOUT_MS` | `900000` | Batas waktu satu panggilan tool REA |
| `CORS_ORIGIN` | `*` | Daftar origin dipisah koma, atau `*` |
| `SESSION_TIMEOUT_MS` | `1800000` | |
| `BRIDGE_ROOT` | folder saat start | Folder kerja default |
| `--no-rea` | | Hanya tool `debian_*` |

Health: `GET /healthz`.

## Tanpa Termux / tanpa kartu kredit?

- REA menganalisis **file lokal**, jadi paling masuk akal berjalan di mesin yang punya file itu (HP/PC Anda).
- Bila ingin tanpa Termux: jalankan bridge di **PC/laptop** (Wi-Fi sama, `HOST=0.0.0.0 BRIDGE_TOKEN=rahasia`) atau di
  **GitHub Codespaces** (gratis, tanpa kartu kredit, ada kuota jam bulanan) lalu teruskan port. File yang akan dianalisis
  harus diunggah ke mesin itu.
- Jangan membuka bridge ke internet publik tanpa token.
