import fs from "node:fs";
import path from "node:path";

export const dynamic = "force-dynamic";

const CHANGES: { file: string; note: string }[] = [
  { file: "android/.../net/McpClient.kt", note: "Timeout tool ≥ 5 menit (bisa diatur), pembatalan nyata Call.cancel + notifications/cancelled, klien /doctor" },
  { file: "android/.../agent/AgentEngine.kt", note: "Pemulihan error REA/Ghidra untuk LLM, penjaga loop, prompt RE bawaan, penghitung tool aktif" },
  { file: "android/.../agent/ReaToolSets.kt (baru)", note: "Tool RE esensial (Compact), klasifikasi read-only, alur APK → .so → Ghidra → close_binary" },
  { file: "android/.../agent/Tools.kt", note: "Filter Compact/Full, timeout tool mengikuti pengaturan, shell kini bisa dibatalkan" },
  { file: "android/.../service/AgentService.kt + NexusApp.kt", note: "WakeLock + WifiLock selama tool berjalan, diperpanjang berkala" },
  { file: "android/.../ui/McpScreen.kt, SettingsScreen.kt, AppViewModel.kt", note: "Indikator Bridge/REA/Ghidra, Tool Mode, batas waktu MCP" },
  { file: "rea-bridge/nexus-bridge.mjs", note: "SSE ping 15 dtk, pembatalan, env Java/Ghidra → REA, /doctor, health_check, rea_restart, Tool Mode" },
  { file: "rea-bridge/install.sh + nexus-bridge.sh", note: "JDK, build tools, Ghidra 12.2, buildNatives linux_arm_64, REA, JADX, env ke ~/.bashrc" },
];

const INSTALL = `proot-distro login debian --bind /sdcard:/sdcard
curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/enhance-coding-agent-capabilities/main/rea-bridge/install.sh | bash
~/nexus-bridge/nexus-bridge.sh restart
~/nexus-bridge/nexus-bridge.sh doctor`;

export default function Home() {
  const zip = path.join(process.cwd(), "public", "nexus-agent-source.zip");
  const size = fs.existsSync(zip) ? (fs.statSync(zip).size / 1024 / 1024).toFixed(2) : null;

  return (
    <main className="mx-auto min-h-screen max-w-3xl px-5 py-12 text-zinc-100">
      <p className="text-sm font-semibold uppercase tracking-widest text-emerald-400">Nexus Agent 2.1</p>
      <h1 className="mt-2 text-4xl font-extrabold">Ghidra + MCP stabil — source lengkap</h1>
      <p className="mt-3 text-zinc-400">
        Proyek Android (Kotlin + Jetpack Compose) beserta Nexus Bridge (Node.js) yang sudah di-upgrade: integrasi Ghidra &amp; decompiler native ARM64,
        timeout MCP ≥ 5 menit, SSE heartbeat, dan perbaikan bug. Siap di-build lewat <code>.github/workflows/android.yml</code>.
      </p>

      <a
        href="/nexus-agent-source.zip"
        download
        className="mt-6 inline-flex items-center gap-2 rounded-xl bg-emerald-500 px-5 py-3 font-bold text-zinc-950 hover:bg-emerald-400"
      >
        ⬇ Unduh source lengkap (ZIP{size ? `, ${size} MB` : ""})
      </a>

      <h2 className="mt-10 text-xl font-bold">Jalankan ulang di Termux Debian</h2>
      <pre className="mt-3 overflow-x-auto rounded-xl bg-zinc-900 p-4 text-sm text-emerald-300">{INSTALL}</pre>

      <h2 className="mt-10 text-xl font-bold">File yang diubah</h2>
      <ul className="mt-3 divide-y divide-zinc-800 rounded-xl border border-zinc-800">
        {CHANGES.map((c) => (
          <li key={c.file} className="px-4 py-3">
            <div className="font-mono text-sm text-sky-300">{c.file}</div>
            <div className="text-sm text-zinc-400">{c.note}</div>
          </li>
        ))}
      </ul>
      <p className="mt-6 text-sm text-zinc-500">
        Detail lengkap ada di <code>CHANGELOG-UPGRADE.md</code> di dalam ZIP. Catatan: Ghidra 12.2 membutuhkan JDK 25+, sehingga <code>JAVA_HOME</code> diarahkan ke JDK 25
        (JDK 21 tetap terpasang).
      </p>
    </main>
  );
}
