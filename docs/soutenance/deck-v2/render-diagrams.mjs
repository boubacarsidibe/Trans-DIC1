// Rend tous les blocs Mermaid du rapport complet en PNG, aux couleurs du diaporama.
import { readFileSync, writeFileSync, readdirSync, mkdirSync } from "node:fs";
import { dirname, join, resolve } from "node:path";
import { createRequire } from "node:module";
const here = import.meta.dirname, root = resolve(here, "../../..");
const req = createRequire(join(root, "docs/rapport-technique/build/package.json"));
const { chromium } = req("playwright-core");
const mermaidJs = join(dirname(req.resolve("mermaid/package.json")), "dist/mermaid.min.js");
const src = join(root, "docs/rapport-complet/chapitres"), out = join(here, "diagrams");
mkdirSync(out, { recursive: true });
const list = [];
for (const f of readdirSync(src).sort()) {
  let title = "", n = 0, block = null;
  for (const line of readFileSync(join(src, f), "utf8").split(/\r?\n/)) {
    if (block !== null) {
      if (line.startsWith("```")) { list.push({ id: `${f.slice(0, 3)}-${String(++n).padStart(2, "0")}`, title, code: block }); block = null; }
      else block += line + "\n";
    } else if (line.startsWith("```mermaid")) block = "";
    else if (/^#{1,4} /.test(line)) title = line.replace(/^#+ /, "");
  }
}
const browser = await chromium.launch({ channel: "chrome" });
const page = await browser.newPage({ viewport: { width: 2400, height: 1600 }, deviceScaleFactor: 2 });
await page.setContent('<body style="margin:0;background:#fff"><div id="d" style="display:inline-block;padding:16px"></div></body>');
await page.addScriptTag({ path: mermaidJs });
for (const d of list) {
  try {
    const size = await page.evaluate(async ({ code, id }) => {
      mermaid.initialize({ startOnLoad: false, securityLevel: "loose", theme: "base", fontFamily: "Arial",
        themeVariables: { primaryColor: "#E3F2F1", primaryBorderColor: "#00747C", primaryTextColor: "#101C24", lineColor: "#3D5560",
          secondaryColor: "#FFF3D6", tertiaryColor: "#F3F6F7", fontSize: "18px", actorBkg: "#E3F2F1", actorBorder: "#00747C", noteBkgColor: "#FFF3D6", noteBorderColor: "#C9992B" } });
      const { svg } = await mermaid.render("m" + id.replace(/\W/g, ""), code);
      const el = document.getElementById("d"); el.innerHTML = svg;
      const s = el.querySelector("svg"); const vb = s.viewBox.baseVal;
      s.style.maxWidth = "none"; s.setAttribute("width", vb.width); s.setAttribute("height", vb.height);
      return [Math.round(vb.width), Math.round(vb.height)];
    }, d);
    await page.locator("#d").screenshot({ path: join(out, d.id + ".png") });
    d.size = size;
  } catch (e) { d.error = String(e).slice(0, 200); }
}
await browser.close();
writeFileSync(join(out, "index.json"), JSON.stringify(list.map(({ code, ...r }) => r), null, 1));
for (const d of list) console.log(d.id, d.size?.join("x") ?? d.error, "|", d.title);
