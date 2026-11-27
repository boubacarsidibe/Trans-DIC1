// Compile le rapport complet (docs/rapport-complet), en cinq parties, avec la chaîne du rapport :
// chapitres Markdown -> HTML typographié -> PDF (Chrome sans interface). Usage : node build-dossier.mjs
// Deux passes : la première repère la page de chaque titre (marqueurs invisibles lus par pypdf),
// la seconde remplit le sommaire avec ces numéros. Usage : node build.mjs
import { readFileSync, writeFileSync, readdirSync, mkdirSync } from "node:fs";
import { execFileSync } from "node:child_process";
import { dirname, join, resolve } from "node:path";
import { fileURLToPath, pathToFileURL } from "node:url";
import { marked } from "marked";
import { chromium } from "playwright-core";

const here = dirname(fileURLToPath(import.meta.url));
const root = resolve(here, "..", "..", "rapport-complet");
const chaptersDir = join(root, "chapitres");
const outDir = join(here, "out", "rapport-complet");
mkdirSync(outDir, { recursive: true });

const meta = {
  title: "Trans-DIC1",
  subtitle: "Rapport complet : architecture, modules, assemblage, utilisation",
  tagline:
    "La plateforme de supervision de l'École Polytechnique de Thiès expliquée en cinq parties : " +
    "l'architecture globale et tous ses diagrammes, chaque module en détail avec les cours sur les protocoles, " +
    "méthodes et outils, l'assemblage de bout en bout, l'utilisation par rôle et cinquante questions de jury.",
  school: "École Polytechnique de Thiès · Centre de Ressources Informatiques",
  authors: "Boubacar Sidibe · Khadija Dieng",
  version: "Branche feature/evolutions-cri, état du 27 novembre 2026",
  date: "27 novembre 2026",
};

const escapeHtml = (s) =>
  s.replace(/&/g, "&amp;").replace(/</g, "&lt;").replace(/>/g, "&gt;").replace(/"/g, "&quot;");

// ---------- Markdown -> HTML ----------
const headings = []; // { level, id, number, text }
let chapterNo = 0;
let sectionNo = 0;
let inAnnex = false;
let figureInChapter = 0;
let lastFigureNo = 0;

const renderer = new marked.Renderer();
renderer.code = ({ text, lang }) => {
  if (lang === "mermaid") {
    const tall = /%% tall/.test(text) ? " tall" : "";
    return `<div class="diagram${tall}"><pre class="mermaid">${escapeHtml(text)}</pre></div>\n`;
  }
  return `<pre><code>${escapeHtml(text)}</code></pre>\n`;
};
renderer.heading = function ({ tokens, depth }) {
  const text = this.parser.parseInline(tokens);
  const plain = text.replace(/<[^>]+>/g, "").replace(/&#39;/g, "'").replace(/&quot;/g, '"').replace(/&lt;/g, "<").replace(/&gt;/g, ">").replace(/&amp;/g, "&");
  const id = `h${headings.length + 1}`;
  const marker = `<span class="marker">QQMK${String(headings.length + 1).padStart(3, "0")}QQ</span>`;
  if (depth === 1 && /^Partie \d/.test(plain)) {
    const m = plain.match(/^Partie (\d+)\s*[—:-]\s*(.*)$/);
    headings.push({ level: 0, id, number: m[1], text: m[2] });
    return `<h1 id="${id}" class="part-title">${marker}<span class="num">Partie ${m[1]}</span>${escapeHtml(m[2])}</h1>\n`;
  }
  if (depth === 1) {
    inAnnex = /^Annexes/.test(plain);
    sectionNo = 0;
    figureInChapter = 0;
    let number = "";
    if (!inAnnex) {
      chapterNo += 1;
      number = String(chapterNo);
    }
    headings.push({ level: 1, id, number, text: plain });
    const label = inAnnex ? "Annexes" : `Chapitre ${number}`;
    return `<h1 id="${id}">${marker}<span class="num">${label}</span>${text}</h1>\n`;
  }
  if (depth === 2) {
    let number = "";
    if (!inAnnex) {
      sectionNo += 1;
      number = `${chapterNo}.${sectionNo}`;
    }
    headings.push({ level: 2, id, number, text: plain });
    const num = number ? `<span class="num">${number}</span>` : "";
    return `<h2 id="${id}">${marker}${num}${text}</h2>\n`;
  }
  return `<h${depth}>${text}</h${depth}>\n`;
};
renderer.image = ({ href, text }) => {
  figureInChapter += 1;
  const src = pathToFileURL(resolve(chaptersDir, href)).href;
  return `<figure><img src="${src}" alt="${escapeHtml(text)}"><figcaption>Figure ${chapterNo}.${figureInChapter + lastFigureNo} — ${escapeHtml(text)}</figcaption></figure>`;
};
marked.use({ renderer, gfm: true });

const files = readdirSync(chaptersDir).filter((f) => /^\d{2,3}-.*\.md$/.test(f)).sort();
let body = "";
for (const file of files) {
  let md = readFileSync(join(chaptersDir, file), "utf8");
  md = md
    .replace(/\{ok\}/g, '<span class="badge ok">Traité</span>')
    .replace(/\{partiel\}/g, '<span class="badge partiel">Partiel</span>')
    .replace(/\{non\}/g, '<span class="badge non">Non traité</span>');
  // Les figures déjà numérotées à la main (« *Figure 5.1 — ...* ») comptent dans la numérotation.
  lastFigureNo = 0;
  let html = marked.parse(md);
  html = html.replace(/<p><em>(Figure [\d.]+ — [\s\S]*?)<\/em><\/p>/g, '<p class="caption">$1</p>');
  // Deux images dans le même paragraphe Markdown : côte à côte ; une seule : figure pleine largeur.
  html = html.replace(/<p>(<figure>(?:(?!<\/figure>)[\s\S])*<\/figure>)\s*(<figure>(?:(?!<\/figure>)[\s\S])*<\/figure>)<\/p>/g, '<div class="fig-row">$1$2</div>');
  html = html.replace(/<p>(<figure>(?:(?!<\/figure>)[\s\S])*<\/figure>)<\/p>/g, "$1");
  // Tableaux d'identifiants (première colonne « N° ») : identifiants sur une seule ligne.
  html = html.replace(/<table>(\s*<thead>\s*<tr>\s*<th>N°<\/th>)/g, '<table class="ids">$1');
  const cls = /partie/.test(file) ? "part-page" : "chapter";
  body += `<section class="${cls}">${html}</section>\n`;
}

// ---------- Gabarit ----------
function tocHtml(pages) {
  const items = headings
    .map((h) => {
      const p = pages?.[h.id] ?? "";
      if (h.level === 0) {
        return `<li class="l0"><span class="t">${escapeHtml(`Partie ${h.number} — ${h.text}`)}</span><span class="dots"></span><span class="p">${p}</span></li>`;
      }
      const label = h.level === 1 ? (h.number ? `${h.number}. ${h.text}` : h.text) : `${h.number ? h.number + " " : ""}${h.text}`;
      return `<li class="l${h.level}"><span class="t">${escapeHtml(label)}</span><span class="dots"></span><span class="p">${p}</span></li>`;
    })
    .join("\n");
  return `<div class="toc"><h1 class="toc-title"><span class="num">Sommaire</span>Table des matières</h1><ol>${items}</ol></div>`;
}

const coverHtml = `
<div class="cover">
  <div class="top">
    <div class="school">${escapeHtml(meta.school)}</div>
    <div class="title">${escapeHtml(meta.title)}</div>
    <div class="subtitle">${escapeHtml(meta.subtitle)}</div>
    <div class="tagline">${escapeHtml(meta.tagline)}</div>
  </div>
  <div class="meta">
    <table>
      <tr><td>Équipe</td><td>${escapeHtml(meta.authors)}</td></tr>
      <tr><td>Version de référence</td><td>${escapeHtml(meta.version)}</td></tr>
      <tr><td>Date du rapport</td><td>${escapeHtml(meta.date)}</td></tr>
      <tr><td>Périmètre</td><td>Plateforme décrite telle que le code la réalise (état implémenté)</td></tr>
    </table>
  </div>
</div>`;

const mermaidUrl = pathToFileURL(join(here, "node_modules", "mermaid", "dist", "mermaid.min.js")).href;
const styleUrl = pathToFileURL(join(here, "style.css")).href;

function page(content, title) {
  return `<!doctype html>
<html lang="fr"><head><meta charset="utf-8"><title>${escapeHtml(title)}</title>
<link rel="stylesheet" href="${styleUrl}">
<style>
  .part-page { break-before: page; padding-top: 70mm; text-align: center; }
  .part-page h1.part-title { break-before: avoid; border: none; font-size: 30pt; text-align: center; margin-bottom: 10mm; }
  .part-page h1.part-title .num { font-size: 14pt; margin-bottom: 6pt; }
  .part-page p { text-align: center; font-size: 11.5pt; color: #47606d; max-width: 135mm; margin: 0 auto 6pt auto; }
  .toc li.l0 { font-size: 10.4pt; font-weight: 700; color: var(--gold); margin-top: 9pt; text-transform: uppercase; letter-spacing: 0.04em; }
  figure img.tall { max-height: 228mm; width: auto; }
</style>
<script src="${mermaidUrl}"></script>
</head><body>${content}
<script>
  mermaid.initialize({
    startOnLoad: false,
    securityLevel: "loose",
    theme: "base",
    fontFamily: "Segoe UI, Arial, sans-serif",
    themeVariables: {
      fontFamily: "Segoe UI, Arial, sans-serif",
      fontSize: "15px",
      primaryColor: "#e6f0f3",
      primaryBorderColor: "#0f5f7a",
      primaryTextColor: "#1d2328",
      lineColor: "#47606d",
      secondaryColor: "#fbf3e1",
      tertiaryColor: "#f5f7f8",
      clusterBkg: "#f7f9fa",
      clusterBorder: "#b9c6cd",
      actorBkg: "#e6f0f3",
      actorBorder: "#0f5f7a",
      noteBkgColor: "#fbf3e1",
      noteBorderColor: "#b8892f",
      edgeLabelBackground: "#ffffff"
    },
    flowchart: { htmlLabels: true, curve: "basis", padding: 8, nodeSpacing: 28, rankSpacing: 40, wrappingWidth: 180 },
    sequence: { mirrorActors: false, actorMargin: 60, width: 150, boxMargin: 6, messageMargin: 28, messageFontSize: 14, noteFontSize: 13, actorFontSize: 14, wrap: true },
    gantt: { fontSize: 12, barHeight: 18, barGap: 5, leftPadding: 230, useWidth: 640 },
    er: { fontSize: 14, minEntityWidth: 90, entityPadding: 10 }
  });
  window.__mermaidDone = mermaid.run({ querySelector: ".mermaid" })
    .then(() => "ok").catch((e) => "erreur : " + (e && e.message ? e.message : e));
</script>
</body></html>`;
}

const headerTemplate = `<div style="font-family:Segoe UI,Arial,sans-serif;font-size:7.5pt;color:#7a858d;width:100%;padding:0 19mm;display:flex;justify-content:space-between;">
  <span>Trans-DIC1 — Rapport complet</span><span>École Polytechnique de Thiès</span></div>`;
const footerTemplate = `<div style="font-family:Segoe UI,Arial,sans-serif;font-size:7.5pt;color:#7a858d;width:100%;padding:0 19mm;display:flex;justify-content:space-between;">
  <span>Novembre 2026</span><span><span class="pageNumber"></span> / <span class="totalPages"></span></span></div>`;

async function render(browser, html, pdfPath, withHeader) {
  const htmlPath = pdfPath.replace(/\.pdf$/, ".html");
  writeFileSync(htmlPath, html, "utf8");
  const pg = await browser.newPage();
  await pg.goto(pathToFileURL(htmlPath).href, { waitUntil: "load" });
  const status = await pg.evaluate(() => window.__mermaidDone ?? "ok");
  if (status !== "ok") throw new Error(`Mermaid : ${status}`);
  const failed = await pg.evaluate(() =>
    [...document.querySelectorAll(".diagram")].filter((d) => !d.querySelector("svg")).length,
  );
  if (failed) throw new Error(`${failed} diagramme(s) non rendu(s)`);
  await pg.evaluate(() => document.fonts.ready);
  await pg.pdf({
    path: pdfPath,
    format: "A4",
    printBackground: true,
    preferCSSPageSize: true,
    displayHeaderFooter: withHeader,
    headerTemplate: withHeader ? headerTemplate : "<span></span>",
    footerTemplate: withHeader ? footerTemplate : "<span></span>",
  });
  await pg.close();
}

// Chrome installé sur le poste : évite de télécharger un navigateur pour Playwright.
const browser = await chromium.launch({ channel: "chrome" });
try {
  const coverPdf = join(outDir, "00-garde.pdf");
  await render(browser, page(coverHtml, meta.title), coverPdf, false);

  const pass1 = join(outDir, "01-corps-passe1.pdf");
  await render(browser, page(tocHtml(null) + body, meta.title), pass1, true);
  const found = JSON.parse(
    execFileSync("python", ["-I", join(here, "markers.py"), pass1], { encoding: "utf8" }),
  );
  const pages = {};
  headings.forEach((h, i) => {
    const key = `QQMK${String(i + 1).padStart(3, "0")}QQ`;
    // Numéro de page du corps, tel qu'imprimé en pied de page (la garde n'est pas numérotée).
    if (found[key]) pages[h.id] = found[key];
  });
  const missing = headings.filter((h) => !pages[h.id]).map((h) => h.text);
  if (missing.length) console.warn("Titres sans page :", missing);

  const finalBody = join(outDir, "02-corps.pdf");
  await render(browser, page(tocHtml(pages) + body, meta.title), finalBody, true);

  const finalPdf = join(root, "Trans-DIC1-Rapport-complet.pdf");
  const result = execFileSync(
    "python",
    ["-I", join(here, "markers.py"), "--merge", coverPdf, finalBody, finalPdf],
    { encoding: "utf8" },
  );
  console.log(result.trim());
} finally {
  await browser.close();
}
