import { promises as fs } from "fs";
import path from "path";

export const dynamic = "force-dynamic";

async function readWorkflow() {
  try {
    return await fs.readFile(path.join(process.cwd(), ".github/workflows/android.yml"), "utf8");
  } catch {
    return "# File workflow tidak ditemukan.";
  }
}

const features = [
  ["💬", "Sessions", "Sesi baru, sematkan, ganti nama, cari, riwayat tersimpan lokal. Streaming token real-time."],
  ["☁️", "Provider custom", "Nama, URL, model, API key. Ambil daftar model otomatis dari /v1/models. API style OpenAI-compatible."],
  ["⚡", "Auto switch saat limit", "Kena 429/kuota/saldo habis/server error? Agen pindah otomatis ke provider berikutnya."],
  ["🛡️", "Permission & auto approve", "Dialog persetujuan per tool, ‘Selalu izinkan’, plus rules allow / ask / deny dengan wildcard."],
  ["🧠", "Reasoning effort", "Auto, Low, Medium, High (reasoning_effort) + tampilan proses berpikir yang bisa dibuka."],
  ["🔌", "MCP Server", "Tambah nama, URL, header opsional. JSON-RPC Streamable HTTP, tools/list & tools/call, terhubung ke agen."],
  ["🔬", "REA siap pakai", "Install & siapkan REA, cek kesiapan langkah demi langkah, daftar tool REA, panduan bridge Termux/PC."],
  ["✨", "Skill", "Tambah manual, katalog skill, impor SKILL.md dari URL. Skill aktif masuk ke system prompt."],
  ["🎙️", "Voice", "Dikte pesan (speech-to-text) dan bacakan jawaban (text-to-speech)."],
  ["🔔", "Background work", "Foreground service + wake lock agar agen terus bekerja saat aplikasi di latar belakang."],
  ["🎨", "Tema", "6 palet warna, mode Sistem / Terang / Gelap / AMOLED, animasi halus, Markdown & blok kode."],
  ["🧰", "Tool bawaan", "Kalkulator, tanggal, info perangkat, HTTP GET, shell, serta tool file lengkap: tree, baca, tulis, edit, grep, glob, salin, pindah, hapus."],
  ["📂", "Akses /sdcard yang jujur", "Alias /sdcard = /storage/emulated/0, diagnosis izin otomatis (storage_status), tidak pernah salah lapor ‘folder kosong’."],
  ["🐧", "Nexus Bridge (Debian)", "REA asli + tool debian_* lewat satu endpoint MCP. Ringan, CORS aktif, token opsional, auto-start/stop REA."],
];

const steps = [
  "Unduh source ZIP di bawah ini, lalu ekstrak.",
  "Buat repository baru di GitHub dan push seluruh isi ZIP (folder android/ dan .github/workflows/).",
  "Buka tab Actions → workflow “Build Android APK” akan berjalan otomatis (atau jalankan manual lewat Run workflow).",
  "Setelah selesai, unduh APK dari bagian Artifacts (NexusAgent-debug-apk / NexusAgent-release-apk).",
  "Push tag seperti v1.0.0 untuk otomatis membuat GitHub Release berisi APK.",
];

export default async function Home() {
  const workflow = await readWorkflow();
  return (
    <main className="relative min-h-screen overflow-hidden">
      <div className="pointer-events-none absolute inset-x-0 top-0 h-[560px] bg-[radial-gradient(60%_60%_at_50%_0%,rgba(124,92,255,0.35),transparent),radial-gradient(40%_40%_at_85%_10%,rgba(34,211,238,0.22),transparent)]" />

      <section className="relative mx-auto grid max-w-6xl items-center gap-12 px-6 pb-16 pt-20 md:grid-cols-2">
        <div>
          <span className="inline-flex items-center gap-2 rounded-full border border-white/10 bg-white/5 px-3 py-1 text-xs text-slate-300">
            <span className="h-2 w-2 rounded-full bg-emerald-400" /> Kotlin · Jetpack Compose · XML resources
          </span>
          <h1 className="mt-5 text-5xl font-extrabold leading-tight tracking-tight md:text-6xl">
            <span className="bg-gradient-to-r from-violet-300 via-fuchsia-300 to-cyan-300 bg-clip-text text-transparent">
              Nexus Agent
            </span>
            <br />
            AI agent untuk Android
          </h1>
          <p className="mt-5 max-w-xl text-lg text-slate-300">
            Aplikasi Android native dengan provider OpenAI-compatible, MCP server, REA, skill, permission rules,
            auto-switch, voice, dan background work. Siap di-build lewat GitHub Actions.
          </p>
          <div className="mt-8 flex flex-wrap gap-3">
            <a
              href="/api/download"
              className="rounded-2xl bg-gradient-to-r from-violet-500 to-cyan-500 px-6 py-3 font-semibold text-white shadow-lg shadow-violet-500/25 transition hover:scale-[1.02]"
            >
              ⬇ Unduh source (ZIP)
            </a>
            <a
              href="#workflow"
              className="rounded-2xl border border-white/15 bg-white/5 px-6 py-3 font-semibold text-slate-100 transition hover:bg-white/10"
            >
              Lihat workflow YAML
            </a>
          </div>
        </div>

        {/* Phone mockup */}
        <div className="mx-auto w-[300px]">
          <div className="rounded-[44px] border border-white/10 bg-[#12131a] p-3 shadow-2xl shadow-violet-900/40">
            <div className="overflow-hidden rounded-[34px] bg-[#0d0e13]">
              <div className="m-3 rounded-3xl bg-gradient-to-br from-violet-500 via-fuchsia-500 to-cyan-400 p-4">
                <div className="text-lg font-extrabold text-white">✦ Nexus Agent</div>
                <div className="mt-1 text-[11px] text-white/80">OpenRouter · gpt-4o-mini</div>
                <div className="mt-3 flex flex-wrap gap-1.5 text-[10px] text-white">
                  {["Reasoning: auto", "5 MCP tool", "3 skill", "⚡ Auto-switch"].map((t) => (
                    <span key={t} className="rounded-full bg-white/20 px-2 py-0.5">{t}</span>
                  ))}
                </div>
              </div>
              <div className="space-y-2 px-3 pb-3">
                {[
                  ["Analisis binary ini dengan REA", "Sesi baru · 2m"],
                  ["Review kode Kotlin saya", "Code Reviewer · 1j"],
                  ["Ringkas dokumen MCP", "Peneliti Web · kemarin"],
                ].map(([a, b]) => (
                  <div key={a} className="rounded-2xl border border-white/5 bg-[#181a22] p-3">
                    <div className="text-sm font-semibold">{a}</div>
                    <div className="text-[11px] text-slate-400">{b}</div>
                  </div>
                ))}
                <div className="flex justify-around rounded-2xl bg-[#181a22] py-2 text-[10px] text-slate-400">
                  {["Sesi", "Provider", "MCP", "Skill", "Atur"].map((t, i) => (
                    <span key={t} className={i === 0 ? "font-bold text-violet-300" : ""}>{t}</span>
                  ))}
                </div>
              </div>
            </div>
          </div>
        </div>
      </section>

      <section className="relative mx-auto max-w-6xl px-6 py-12">
        <h2 className="text-3xl font-bold">Fitur lengkap</h2>
        <p className="mt-2 text-slate-400">Semuanya diimplementasikan di kode Kotlin pada folder <code className="text-violet-300">android/</code>.</p>
        <div className="mt-8 grid gap-4 sm:grid-cols-2 lg:grid-cols-3">
          {features.map(([icon, title, desc]) => (
            <div key={title} className="rounded-3xl border border-white/10 bg-white/[0.04] p-5 transition hover:bg-white/[0.07]">
              <div className="text-2xl">{icon}</div>
              <div className="mt-3 font-semibold">{title}</div>
              <p className="mt-1 text-sm text-slate-400">{desc}</p>
            </div>
          ))}
        </div>
      </section>

      <section className="relative mx-auto grid max-w-6xl gap-6 px-6 py-12 md:grid-cols-2">
        <div className="rounded-3xl border border-white/10 bg-white/[0.04] p-6">
          <h3 className="text-xl font-bold">Menyiapkan REA (Nexus Bridge)</h3>
          <p className="mt-2 text-sm text-slate-400">
            REA (<a className="text-cyan-300 underline" href="https://github.com/morluto/rea">morluto/rea</a>) adalah server MCP
            stdio. Folder <code className="text-violet-300">rea-bridge/</code> berisi <b>Nexus Bridge</b>: satu file Node tanpa
            dependensi yang meneruskan REA asli lewat HTTP, ditambah tool <code>debian_*</code> (exec, baca/tulis/edit file, grep,
            hexdump) yang benar-benar bekerja di Debian. CORS aktif, REA dijalankan malas &amp; dimatikan saat idle agar HP ringan.
          </p>
          <pre className="mt-4 overflow-x-auto rounded-2xl bg-black/50 p-4 text-xs text-emerald-300">{`# Di dalam Debian proot (sekali saja)
curl -fsSL https://raw.githubusercontent.com/fadil111example-netizen/koding-agent/main/rea-bridge/install.sh | bash

# Jalankan / cek / hentikan
~/nexus-bridge/nexus-bridge.sh start
~/nexus-bridge/nexus-bridge.sh status
~/nexus-bridge/nexus-bridge.sh stop

# Agar /sdcard terlihat dari Debian
proot-distro login debian --bind /sdcard:/sdcard

# Endpoint di aplikasi
http://127.0.0.1:8000/mcp`}</pre>
          <p className="mt-3 text-xs text-slate-500">
            Masih memakai supergateway? Tambahkan <code>--cors --healthEndpoint /healthz --stateful</code> dan jalankan dengan{" "}
            <code>&lt; /dev/null</code>. Detail lengkap ada di rea-bridge/README.md.
          </p>
        </div>
        <div className="rounded-3xl border border-white/10 bg-white/[0.04] p-6">
          <h3 className="text-xl font-bold">Build di GitHub Actions</h3>
          <ol className="mt-3 space-y-3 text-sm text-slate-300">
            {steps.map((s, i) => (
              <li key={s} className="flex gap-3">
                <span className="flex h-6 w-6 shrink-0 items-center justify-center rounded-lg bg-violet-500/30 text-xs font-bold text-violet-200">
                  {i + 1}
                </span>
                <span>{s}</span>
              </li>
            ))}
          </ol>
          <p className="mt-4 text-xs text-slate-500">
            Tanda tangan release sendiri (opsional): buat secrets KEYSTORE_BASE64, KEYSTORE_PASSWORD, KEY_ALIAS, KEY_PASSWORD.
          </p>
        </div>
      </section>

      <section id="workflow" className="relative mx-auto max-w-6xl px-6 py-12">
        <h2 className="text-3xl font-bold">.github/workflows/android.yml</h2>
        <pre className="mt-6 max-h-[560px] overflow-auto rounded-3xl border border-white/10 bg-black/60 p-5 text-xs leading-relaxed text-slate-200">
          {workflow}
        </pre>
      </section>

      <footer className="relative mx-auto max-w-6xl px-6 pb-16 pt-6 text-sm text-slate-500">
        Nexus Agent — dibuat sebagai versi sendiri yang terinspirasi agen AI di Android. REA hanya untuk analisis software yang sah.
      </footer>
    </main>
  );
}
