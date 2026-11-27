// Captures d'écran de l'interface en marche (instance de démonstration locale) pour le rapport complet.
// Lit le compte administrateur de démonstration dans .env.run sans jamais l'afficher.
// Usage : node capture-ecrans.mjs [url de l'interface, défaut http://localhost:5173]
import { readFileSync, mkdirSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath } from "node:url";
import { chromium } from "playwright-core";

const here = dirname(fileURLToPath(import.meta.url));
const repo = resolve(here, "..", "..", "..");
const base = process.argv[2] ?? "http://localhost:5173";
const outDir = join(repo, "docs", "rapport-complet", "images", "ecrans");
mkdirSync(outDir, { recursive: true });

const env = Object.fromEntries(
  readFileSync(join(repo, ".env.run"), "utf8")
    .replace(/^﻿/, "")
    .split(/\r?\n/)
    .filter((l) => /^[A-Z_]+=/.test(l))
    .map((l) => [l.slice(0, l.indexOf("=")), l.slice(l.indexOf("=") + 1)]),
);

const screens = [
  ["01-tableau-de-bord", "/tableau-de-bord"],
  ["02-mur", "/mur"],
  ["03-equipements", "/equipements"],
  ["04-alertes", "/alertes"],
  ["05-incidents", "/incidents"],
  ["06-regles", "/regles"],
  ["07-topologie", "/topologie"],
  ["08-securite", "/securite"],
  ["09-securite-postes", "/securite/postes"],
  ["10-astreinte", "/astreinte"],
  ["11-rapports", "/rapports"],
  ["12-inscription-agents", "/inscription-agents"],
  ["13-utilisateurs", "/utilisateurs"],
  ["14-audit", "/audit"],
  ["15-indicateurs", "/indicateurs"],
  ["16-risques", "/risques"],
];

const browser = await chromium.launch({ channel: "chrome" });
try {
  const page = await browser.newPage({ viewport: { width: 1440, height: 900 }, deviceScaleFactor: 1 });
  await page.goto(base + "/connexion", { waitUntil: "networkidle" });
  await page.screenshot({ path: join(outDir, "00-connexion.png") });
  await page.fill("#login-username", env.RUN_ADMIN_USERNAME);
  await page.fill("#login-password", env.RUN_ADMIN_PASSWORD);
  await page.keyboard.press("Enter");
  await page.waitForURL((u) => !u.pathname.startsWith("/connexion"), { timeout: 20000 });
  for (const [name, path] of screens) {
    // Navigation interne (le jeton est en mémoire : un rechargement complet le perdrait).
    await page.evaluate((p) => {
      window.history.pushState({}, "", p);
      window.dispatchEvent(new PopStateEvent("popstate"));
    }, path);
    await page.waitForLoadState("networkidle").catch(() => {});
    await page.waitForTimeout(1800);
    if (path === "/alertes") {
      // Le filtre par défaut montre aussi les alertes archivées (faux constats corrigés depuis) :
      // la capture montre l'état « Résolue », qui les écarte.
      await page.locator("select").first().selectOption("RESOLVED");
      await page.waitForTimeout(1500);
    }
    await page.screenshot({ path: join(outDir, name + ".png") });
    console.log("capturé", name);
  }
  // Une fiche d'équipement : la première ligne de la liste, puis son historique.
  await page.evaluate(() => {
    window.history.pushState({}, "", "/equipements");
    window.dispatchEvent(new PopStateEvent("popstate"));
  });
  await page.waitForTimeout(1800);
  const link = page.locator('a[href*="/historique"]').first();
  if (await link.count()) {
    await link.click();
    await page.waitForTimeout(2500);
    await page.screenshot({ path: join(outDir, "17-historique.png") });
    console.log("capturé 17-historique");
  }
} finally {
  await browser.close();
}
