// Capture chaque diagramme (Mermaid et figures) de la page intermédiaire du dossier technique en PNG,
// pour relire le rendu sans visionneuse PDF. Usage : node capture-diagrammes.mjs <dossier de sortie>
import { mkdirSync } from "node:fs";
import { dirname, join } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { chromium } from "playwright-core";

const here = dirname(fileURLToPath(import.meta.url));
const out = process.argv[2] ?? join(here, "out", "captures");
mkdirSync(out, { recursive: true });
const page = join(here, "out", "dossier", "02-corps.html");

const browser = await chromium.launch({ channel: "chrome" });
try {
  const pg = await browser.newPage({ viewport: { width: 900, height: 1200 }, deviceScaleFactor: 1.5 });
  await pg.goto(pathToFileURL(page).href, { waitUntil: "load" });
  await pg.evaluate(() => window.__mermaidDone);
  const items = await pg.$$(".diagram, figure");
  let i = 0;
  for (const item of items) {
    i += 1;
    await item.screenshot({ path: join(out, `diagramme-${String(i).padStart(2, "0")}.png`) });
  }
  console.log(`${i} captures dans ${out}`);
} finally {
  await browser.close();
}
