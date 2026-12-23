# Nexus Agent (Android)

Aplikasi Android native — **Kotlin + Jetpack Compose + resource XML** — berupa AI agent dengan:

- **Sessions** (baru, sematkan, ganti nama, cari) dengan streaming jawaban, Markdown & blok kode.
- **Provider custom endpoint**: nama, URL, model, API key; *Ambil model* dari `/v1/models`; API style **OpenAI-compatible**; tes koneksi; preset populer.
- **Auto switch saat limit**: 429 / kuota / saldo habis / server error → pindah otomatis ke provider berikutnya.
- **Permission**: dialog persetujuan, *Auto approve* on/off, **permission rules** (allow / ask / deny, wildcard).
- **Background work** (foreground service + wake lock) & **Voice** (speech-to-text + text-to-speech).
- **Reasoning effort**: Auto / Low / Medium / High.
- **MCP server**: nama, URL, header opsional (Streamable HTTP, `tools/list`, `tools/call`). Timeout tool **≥ 5 menit** (bisa diatur di Pengaturan),
  pembatalan nyata (`Call.cancel` + `notifications/cancelled`), SSE ping dari bridge menjaga koneksi tetap hidup.
- **REA + Ghidra** (https://github.com/morluto/rea): panduan, *Install & siapkan REA*, cek kesiapan bertahap, **indikator hijau/kuning/merah
  Bridge · REA · Ghidra** (dari `/doctor`), **Tool Mode Compact / Full** (±68 vs 288 tool), skill bawaan APK → `.so` → Ghidra → `close_binary`.
- **Ketahanan tool lama**: WakeLock + WifiLock saat tool berjalan, pemulihan error otomatis (pesan jelas ke LLM agar memanggil `close_binary` /
  `health_check` / `open_binary`), penjaga loop untuk panggilan identik yang terus gagal.
- **Skill**: tambah manual, katalog, impor `SKILL.md` dari URL.
- **Tema**: 6 palet warna, Sistem / Terang / Gelap / AMOLED.
- **Tool bawaan**: kalkulator, tanggal, info perangkat, HTTP GET, shell, dan tool file lengkap (tree, baca, tulis, edit, grep, glob, salin, pindah, hapus), analisis/diagnosis/audit proyek.

## Build lokal

Butuh JDK 17 dan Android SDK (API 34).

```bash
cd android
gradle assembleDebug
# APK: app/build/outputs/apk/debug/app-debug.apk
```

Atau buka folder `android/` dengan Android Studio (Koala atau lebih baru) lalu jalankan konfigurasi **app**.

## Build di GitHub Actions

Workflow ada di `.github/workflows/android.yml` (root repo). Push ke `main`/`master` atau jalankan manual
lewat **Run workflow**, lalu unduh APK dari artifact `apk-debug` di tab **Actions**.

Tanda tangan release sendiri (opsional) didukung lewat variabel lingkungan build:
`KEYSTORE_FILE`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`, `KEY_PASSWORD`.

## Menyiapkan REA (Nexus Bridge)

REA adalah server MCP stdio. Folder `rea-bridge/` (di akar repo) berisi **Nexus Bridge**: server HTTP tanpa dependensi
yang meneruskan REA asli + tool `debian_*` yang bekerja di Debian. Lihat `rea-bridge/README.md`.

```bash
# di dalam Debian proot
curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/enhance-coding-agent-capabilities/main/rea-bridge/install.sh | bash
~/nexus-bridge/nexus-bridge.sh start
~/nexus-bridge/nexus-bridge.sh doctor      # cek Node · REA · Java · Ghidra · decompiler native
```

Di aplikasi: tab **MCP → REA** → endpoint `http://127.0.0.1:8000/mcp` → **Install & siapkan REA**.

## Akses file di HP

- Beri izin **Akses semua file** (Pengaturan → Akses file). Tanpa izin ini Android menyembunyikan isi `/sdcard`.
- `/sdcard`, `/storage/emulated/0`, `/storage/self/primary` diperlakukan sama.
- Agen punya tool `storage_status` dan `set_project`; bila akses gagal, pesan error menjelaskan penyebab sebenarnya
  (izin, path salah, atau path berada di dalam Termux/Debian).

## Catatan

- Transport MCP yang didukung: Streamable HTTP (bukan SSE lama `/sse`).
- API key disimpan di penyimpanan privat aplikasi (`allowBackup=false`).
- Gunakan REA hanya pada software yang Anda miliki / berwenang menganalisisnya.
