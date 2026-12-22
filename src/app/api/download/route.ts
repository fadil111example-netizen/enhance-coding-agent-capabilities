import JSZip from "jszip";
import { promises as fs } from "fs";
import path from "path";

export const dynamic = "force-dynamic";
export const runtime = "nodejs";

const SKIP = new Set(["build", ".gradle", ".idea", "node_modules", ".git", ".kotlin"]);
const SKIP_FILES = new Set(["bridge.log", "bridge.pid"]);

async function addDir(zip: JSZip, abs: string, rel: string) {
  let entries;
  try {
    entries = await fs.readdir(abs, { withFileTypes: true });
  } catch {
    return;
  }
  for (const e of entries) {
    if (SKIP.has(e.name) || SKIP_FILES.has(e.name)) continue;
    const a = path.join(abs, e.name);
    const r = rel ? `${rel}/${e.name}` : e.name;
    if (e.isDirectory()) {
      await addDir(zip, a, r);
    } else if (e.isFile()) {
      zip.file(r, await fs.readFile(a));
    }
  }
}

export async function GET() {
  const root = process.cwd();
  const zip = new JSZip();
  await addDir(zip, path.join(root, "android"), "android");
  await addDir(zip, path.join(root, ".github"), ".github");
  await addDir(zip, path.join(root, "rea-bridge"), "rea-bridge");
  try {
    zip.file(".gitignore", await fs.readFile(path.join(root, ".gitignore")));
  } catch {
    // .gitignore opsional
  }
  const buf = await zip.generateAsync({ type: "nodebuffer", compression: "DEFLATE" });
  return new Response(new Uint8Array(buf), {
    headers: {
      "Content-Type": "application/zip",
      "Content-Disposition": 'attachment; filename="nexus-agent-source.zip"',
      "Cache-Control": "no-store",
    },
  });
}
