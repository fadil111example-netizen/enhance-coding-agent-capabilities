import type { Metadata } from "next";
import type { ReactNode } from "react";
import "./globals.css";

export const metadata: Metadata = {
  title: "Nexus Agent — Android AI Agent (Kotlin + Jetpack Compose)",
  description:
    "Aplikasi Android AI agent: provider OpenAI-compatible, MCP server, REA, skill, permission rules, auto-switch, voice & background work. Build lewat GitHub Actions.",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return (
    <html lang="id">
      <body className="bg-[#0b0c12] text-slate-100 antialiased">{children}</body>
    </html>
  );
}
