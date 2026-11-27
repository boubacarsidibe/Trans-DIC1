// Essaie de rendre chaque fichier Mermaid passé en argument et dit lesquels échouent (outil de vérification).
import { readFileSync, writeFileSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { chromium } from "playwright-core";

const here = dirname(fileURLToPath(import.meta.url));
const files = process.argv.slice(2);
const mermaidUrl = pathToFileURL(join(here, "node_modules", "mermaid", "dist", "mermaid.min.js")).href;
const html = `<!doctype html><html><head><meta charset="utf-8"><script src="${mermaidUrl}"></script></head><body></body></html>`;
const p = join(here, "out", "test-mermaid.html");
writeFileSync(p, html);
const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage();
await page.goto(pathToFileURL(p).href);
for (const f of files) {
  const src = readFileSync(f, "utf8");
  const r = await page.evaluate(async (code) => {
    mermaid.initialize({ startOnLoad: false });
    try {
      const { svg } = await mermaid.render("d" + Math.random().toString(36).slice(2), code);
      const m = svg.match(/viewBox="([^"]+)"/);
      return "ok " + (m ? m[1] : "");
    } catch (e) {
      return "ERREUR " + (e && e.message ? e.message.split("\n")[0] : e);
    }
  }, src);
  console.log(f.split(/[\\/]/).slice(-2).join("/"), "=>", r);
}
await browser.close();
