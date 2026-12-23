# Upgrade Nexus Agent 2.1 — Ghidra, MCP stabil, audit bug

## Ringkasan file yang diubah / ditambah

### Bridge (`rea-bridge/`)
| File | Perubahan |
|---|---|
| `nexus-bridge.mjs` (2.0 → 2.1) | SSE heartbeat 15 dtk untuk `tools/call` & `tools/list`; `notifications/cancelled` + pemutusan koneksi diteruskan ke REA / membunuh `debian_exec`; env `GHIDRA_INSTALL_DIR`, `JAVA_HOME`, `REA_GHIDRA_STARTUP_TIMEOUT_MS`, `REA_JADX_MCP_JAR`, `PATH` diteruskan ke `rea mcp` (auto-deteksi); `GET /doctor`, tool `health_check`/`doctor`/`rea_restart`; Tool Mode compact/full; `readOnlyHint` untuk tool analisis REA; GET `/mcp` SSE; socket keep-alive; batas REA 30 menit |
| `nexus-bridge.sh` | Memuat `nexus-bridge.env`, mengekspor `JAVA_HOME`/`GHIDRA_INSTALL_DIR`/`REA_GHIDRA_STARTUP_TIMEOUT_MS`/`REA_JADX_MCP_JAR`, perintah baru `doctor` & `env` |
| `install.sh` | apt (JDK 21, build-essential, clang, cmake, make, bison, flex, procps, unzip, wget), Node ≥ 22.23.4, unduh Ghidra 12.2 → `/opt/tools/ghidra`, JDK sesuai syarat Ghidra (25), `gradlew buildNatives` untuk `linux_arm_64`, REA, JADX, env ke `~/.bashrc` + `nexus-bridge.env`, diagnosa akhir |
| `README.md` | Dokumentasi 2.1 |

### Android (`android/app/src/main/java/com/nexus/agent/`)
| File | Perubahan |
|---|---|
| `net/McpClient.kt` | Ditulis ulang: connect/read/write timeout tool = 5–60 mnt (dari Pengaturan), `Call.cancel()` saat korutin dibatalkan (bug lama: `execute()` memblokir & tidak bisa dibatalkan/di-timeout), `notifications/cancelled`, tanpa connection-pool/retry diam-diam OkHttp untuk POST tool, `Mutex` ganti `synchronized` di jalur suspend, pesan error mid-call yang jelas, `fetchDoctor()` |
| `agent/AgentEngine.kt` | `toolActive` (untuk WakeLock), pesan pemulihan REA/Ghidra untuk LLM (close_binary → health_check → open_binary), penjaga loop (peringatan ke-2, stop ke-4), prompt RE bawaan, catatan mode compact |
| `agent/ReaToolSets.kt` (baru) | Daftar tool RE esensial (nama dari katalog REA 7.2), klasifikasi read-only, prompt alur kerja APK → `.so` → Ghidra, klasifikasi/penjelasan kegagalan |
| `agent/Tools.kt` | Filter Compact/Full untuk server REA, `readOnly` otomatis tool analisis, timeout tool mengikuti pengaturan (bukan 900 dtk tetap) |
| `service/AgentService.kt` | WakeLock (diperpanjang tiap 4 mnt, tidak bocor) + WifiLock |
| `NexusApp.kt` | Service menyala saat tool berjalan (tanpa harus mengaktifkan Background work), grace 15 dtk, sinkron timeout MCP |
| `data/Models.kt` | Setting `mcpTimeoutSec`, `reaToolMode`, `reBuiltinSkill`, `keepAwakeOnTools`; skill katalog "Ghidra APK & .so Reverse Engineering" |
| `ui/McpScreen.kt` | Panel status Bridge/REA/Ghidra (+ Java, decompiler, JADX), saran perbaikan, pemilih Tool Mode, URL installer baru |
| `ui/SettingsScreen.kt` | Batas waktu tool MCP, Mode tool, panduan RE bawaan, tahan CPU/Wi-Fi |
| `ui/AppViewModel.kt` | `checkDoctor()`, `setReaToolMode()` |
| `AndroidManifest.xml` | `ACCESS_WIFI_STATE` |

## Menjalankan ulang di Termux Debian
```bash
proot-distro login debian --bind /sdcard:/sdcard
curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/enhance-coding-agent-capabilities/main/rea-bridge/install.sh | bash
~/nexus-bridge/nexus-bridge.sh restart
~/nexus-bridge/nexus-bridge.sh doctor
```
Di Termux (luar Debian): `termux-wake-lock`. Di aplikasi: tab **MCP → REA → Cek kesiapan**, lihat tiga indikator; Pengaturan → **Batas waktu tool MCP**.

## Catatan penting
* Ghidra 12.2 butuh **JDK 25+** (REA menolak yang lebih lama) → `JAVA_HOME` diarahkan ke JDK 25, JDK 21 tetap terpasang.
* `buildNatives` membutuhkan internet (gradle wrapper) dan RAM ±1–2 GB; di HP bisa 5–20 menit.
* Build APK: `.github/workflows/android.yml` tidak berubah (JDK 17, Gradle 8.13).
