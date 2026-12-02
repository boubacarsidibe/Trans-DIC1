// Briques de mise en page du support de soutenance complet (Trans-DIC1).
import { readFileSync, existsSync, mkdirSync } from "node:fs";
import { join, resolve } from "node:path";
import { createRequire } from "node:module";

export const HERE = import.meta.dirname;
export const ROOT = resolve(HERE, "../../..");
const modules = process.env.DECK_NODE_MODULES; // dossier contenant node_modules
export const req = createRequire(modules ? join(modules, "package.json") : join(HERE, "package.json"));
export const PptxGenJS = req("pptxgenjs");
const sharp = req("sharp");
const React = req("react");
const { renderToStaticMarkup } = req("react-dom/server");
const lucide = req("react-icons/lu");

export const OUT = join(HERE, "build");
mkdirSync(OUT, { recursive: true });

export const THEME = {
  name: "Trans-DIC1",
  headFontFace: "Bahnschrift",
  bodyFontFace: "Calibri",
  colors: {
    dk1: "14212B", lt1: "FFFFFF", dk2: "0E1A24", lt2: "EEF3F4",
    accent1: "00747C", accent2: "E0A11B", accent3: "C0322B", accent4: "1F8A5B",
    accent5: "1F5FA8", accent6: "5B6B76", hlink: "00747C", folHlink: "5B6B76",
  },
};

export const SRC = {
  ecran: (n) => join(ROOT, "docs/rapport-complet/images/ecrans", n + ".png"),
  demo: (n) => join(ROOT, "docs/soutenance/deck/build/app", n + ".png"),
  guide: (n) => join(ROOT, "docs/user-guide/images", n + ".png"),
  diag: (n) => join(HERE, "diagrams", n + ".png"),
  photo: (n) => join(HERE, "photos", n + ".jpg"),
  logo: (n) => join(ROOT, "docs/soutenance/deck/build", `logo-${n}.png`),
};

export async function createDeck() {
  const pres = new PptxGenJS();
  pres.layout = "LAYOUT_WIDE"; // 13,333 x 7,5 pouces
  pres.theme = { headFontFace: THEME.headFontFace, bodyFontFace: THEME.bodyFontFace };
  pres.author = "Boubacar Sidibe, Khadija Dieng";
  pres.title = "Trans-DIC1 : soutenance";
  const C = pres.SchemeColor;
  const title = (extra) => ({
    placeholder: { options: { name: "title", type: "title", x: 0.55, y: 0.32, w: 12.2, h: 0.75, fontSize: 30, bold: true, color: C.text1, align: "left", valign: "middle", margin: 0, ...extra }, text: "" },
  });
  const num = (color) => ({ x: 12.35, y: 7.02, w: 0.7, h: 0.3, fontSize: 11, color, align: "right" });
  const foot = (color) => ({ text: { text: "Trans-DIC1, École Polytechnique de Thiès", options: { x: 0.55, y: 7.02, w: 5, h: 0.3, fontSize: 10, color, margin: 0 } } });
  pres.defineSlideMaster({ title: "CONTENU", background: { color: "FFFFFF" }, objects: [title(), foot(C.accent6)], slideNumber: num(C.accent6) });
  pres.defineSlideMaster({ title: "TEINTE", background: { color: "EEF3F4" }, objects: [title(), foot(C.accent6)], slideNumber: num(C.accent6) });
  pres.defineSlideMaster({ title: "SOMBRE", background: { color: "0E1A24" }, objects: [title({ color: C.background1 }), foot(C.background2)], slideNumber: num(C.background2) });
  pres.defineSlideMaster({ title: "PLEIN", background: { color: "0E1A24" }, objects: [title({ y: 2.75, w: 12.2, h: 1.4, fontSize: 44, color: C.background1 })] });
  pres.defineSlideMaster({ title: "COUVERTURE", background: { color: "0E1A24" }, objects: [title({ y: 1.85, w: 9, h: 1.35, fontSize: 72, color: C.background1 })] });
  return { pres, C };
}

const meta = new Map();
export async function size(path) {
  if (!meta.has(path)) meta.set(path, await sharp(path, { limitInputPixels: false }).metadata());
  return meta.get(path);
}

/** Image entière, ajustée et centrée dans la boîte, sans déformation. */
export async function fit(slide, path, x, y, w, h, alt, shadow = false) {
  const m = await size(path);
  const k = Math.min(w / m.width, h / m.height);
  const iw = m.width * k, ih = m.height * k;
  const o = { path, x: x + (w - iw) / 2, y: y + (h - ih) / 2, w: iw, h: ih, altText: alt };
  if (shadow) o.shadow = { type: "outer", color: "14212B", blur: 14, offset: 5, angle: 90, opacity: 0.22 };
  slide.addImage(o);
  return o;
}

/** Capture d'écran dans une fenêtre de navigateur. */
export async function screen(ctx, slide, path, x, y, w, h, alt) {
  const { pres, C } = ctx;
  const bar = 0.28;
  const m = await size(path);
  const k = Math.min(w / m.width, (h - bar) / m.height);
  const iw = m.width * k, ih = m.height * k;
  const left = x + (w - iw) / 2, top = y + (h - bar - ih) / 2;
  slide.addShape(pres.ShapeType.rect, { x: left, y: top, w: iw, h: ih + bar, fill: { color: C.text2 }, line: { type: "none" }, shadow: { type: "outer", color: "14212B", blur: 16, offset: 6, angle: 90, opacity: 0.28 }, objectName: "fenetre" });
  ["accent3", "accent2", "accent4"].forEach((c, i) =>
    slide.addShape(pres.ShapeType.ellipse, { x: left + 0.12 + i * 0.17, y: top + 0.095, w: 0.09, h: 0.09, fill: { color: C[c] }, line: { type: "none" } }));
  slide.addImage({ path, x: left, y: top + bar, w: iw, h: ih, altText: alt });
  return { x: left, y: top, w: iw, h: ih + bar };
}

const cache = new Map();
export async function icon(name, color = "FFFFFF") {
  const key = name + color;
  if (!cache.has(key)) {
    const C = lucide["Lu" + name];
    if (!C) throw new Error("Icône inconnue : " + name);
    const svg = renderToStaticMarkup(React.createElement(C, { size: 256, color: "#" + color }));
    cache.set(key, "image/png;base64," + (await sharp(Buffer.from(svg)).png().toBuffer()).toString("base64"));
  }
  return cache.get(key);
}

/** Pastille hexagonale (motif de la « carte du parc » de l'application). */
export async function hex(ctx, slide, x, y, d, ico, fill = "accent1") {
  const { pres, C } = ctx;
  slide.addShape(pres.ShapeType.hexagon, { x, y: y + d * 0.04, w: d, h: d * 0.9, fill: { color: C[fill] }, line: { type: "none" } });
  if (ico) slide.addImage({ data: await icon(ico), x: x + d * 0.27, y: y + d * 0.26, w: d * 0.46, h: d * 0.46, altText: "" });
}

export function text(slide, t, x, y, w, h, o = {}) {
  slide.addText(t, { x, y, w, h, fontSize: 15, margin: 0, valign: "top", isTextBox: true, ...o });
}

export function box(ctx, slide, x, y, w, h, fill = "background2", o = {}) {
  const { pres, C } = ctx;
  slide.addShape(pres.ShapeType.rect, { x, y, w, h, fill: { color: C[fill] }, line: { type: "none" }, ...o });
}

/** Liste verticale : hexagone + titre + une phrase. */
export async function points(ctx, slide, items, x, y, w, step, { dark = false } = {}) {
  const { C } = ctx;
  for (let i = 0; i < items.length; i++) {
    const [ico, head, body] = items[i], top = y + i * step;
    await hex(ctx, slide, x, top, 0.62, ico);
    text(slide, head, x + 0.82, top, w - 0.82, 0.34, { fontSize: 17, bold: true, color: dark ? C.background1 : C.text1 });
    text(slide, body, x + 0.82, top + 0.36, w - 0.82, step - 0.44, { fontSize: 14, color: dark ? C.background2 : C.accent6 });
  }
}

/** Chaîne d'étapes numérotées (une vraie séquence). */
export function flow(ctx, slide, steps, y, h = 2.35, { dark = false } = {}) {
  const { pres, C } = ctx;
  const n = steps.length, gap = 0.12, w = (12.23 - gap * (n - 1)) / n;
  steps.forEach(([head, body], i) => {
    const x = 0.55 + i * (w + gap);
    slide.addShape(i === 0 ? pres.ShapeType.homePlate : pres.ShapeType.chevron, { x, y, w: w + 0.12, h: 0.62, fill: { color: i % 2 ? (dark ? C.accent2 : C.text2) : C.accent1 }, line: { type: "none" } });
    text(slide, String(i + 1), x, y, w, 0.62, { fontSize: 20, bold: true, color: C.background1, align: "center", valign: "middle" });
    text(slide, head, x + 0.04, y + 0.8, w - 0.1, 0.55, { fontSize: 16, bold: true, color: dark ? C.background1 : C.text1 });
    text(slide, body, x + 0.04, y + 1.4, w - 0.1, h - 1.4, { fontSize: 13.5, color: dark ? C.background2 : C.accent6 });
  });
}

/** Blocs « comment c'est réalisé ». */
export async function built(ctx, slide, blocks, y, h = 2.2) {
  const { C } = ctx;
  const n = blocks.length, gap = 0.25, w = (12.23 - gap * (n - 1)) / n;
  for (let i = 0; i < n; i++) {
    const [ico, head, lines] = blocks[i], x = 0.55 + i * (w + gap);
    box(ctx, slide, x, y, w, h);
    await hex(ctx, slide, x + 0.2, y + 0.17, 0.5, ico, "text2");
    text(slide, head, x + 0.85, y + 0.17, w - 1, 0.5, { fontSize: 15, bold: true, color: C.text1, valign: "middle" });
    text(slide, lines.map((l, k) => ({ text: l, options: { bullet: { indent: 12 }, breakLine: k < lines.length - 1 } })),
      x + 0.2, y + 0.82, w - 0.35, h - 0.92, { fontSize: 13, color: C.text1, paraSpaceAfter: 3 });
  }
}

/** Diagramme de séquence natif (modifiable dans PowerPoint). */
export function sequence(ctx, slide, actors, msgs, y = 1.3, h = 5.55) {
  const { pres, C } = ctx;
  const n = actors.length, w = 12.23 / n, cx = (i) => 0.55 + w * i + w / 2;
  actors.forEach((a, i) => {
    box(ctx, slide, cx(i) - w / 2 + 0.1, y, w - 0.2, 0.55, i % 2 ? "text2" : "accent1");
    text(slide, a, cx(i) - w / 2 + 0.1, y, w - 0.2, 0.55, { fontSize: 13.5, bold: true, color: C.background1, align: "center", valign: "middle" });
    slide.addShape(pres.ShapeType.line, { x: cx(i), y: y + 0.55, w: 0, h: h - 0.55, line: { color: C.accent6, width: 0.75, dashType: "dash" } });
  });
  const step = (h - 0.75) / msgs.length;
  msgs.forEach(([from, to, label, ret], k) => {
    const yy = y + 0.75 + step * k + step * 0.68;
    if (from === to) {
      const lx = cx(from) + 0.08, right = from < n - 1;
      const bx = right ? lx : cx(from) - w * 0.95 - 0.08;
      box(ctx, slide, bx, yy - step * 0.55, w * 0.95, step * 0.7, "background2");
      text(slide, label, bx + 0.05, yy - step * 0.55, w * 0.95 - 0.1, step * 0.7, { fontSize: 12, color: C.text1, valign: "middle" });
      return;
    }
    const a = cx(from), b = cx(to);
    slide.addShape(pres.ShapeType.line, { x: Math.min(a, b), y: yy, w: Math.abs(b - a), h: 0, flipH: b < a, line: { color: ret ? C.accent6 : C.text1, width: 1.5, endArrowType: "triangle", dashType: ret ? "dash" : "solid" } });
    text(slide, label, Math.min(a, b) + 0.05, yy - 0.31, Math.abs(b - a) - 0.1, 0.28, { fontSize: 12.5, color: C.text1, align: "center", valign: "bottom" });
  });
}

/** Nœud et flèche pour les schémas natifs. */
export function node(ctx, slide, x, y, w, h, head, sub, fill = "background2") {
  const { pres, C } = ctx;
  const light = fill === "background2" || fill === "background1";
  slide.addText(
    [{ text: head, options: { bold: true, fontSize: 15, breakLine: !!sub } }, ...(sub ? [{ text: sub, options: { fontSize: 12 } }] : [])],
    { shape: pres.ShapeType.rect, x, y, w, h, fill: { color: C[fill] }, line: light ? { color: C.accent1, width: 1 } : { type: "none" }, color: light ? C.text1 : C.background1, align: "center", valign: "middle", margin: 4 });
}

export function arrow(ctx, slide, x1, y1, x2, y2, label, lx, ly, lw = 1.4) {
  const { pres, C } = ctx;
  slide.addShape(pres.ShapeType.line, { x: Math.min(x1, x2), y: Math.min(y1, y2), w: Math.abs(x2 - x1), h: Math.abs(y2 - y1), flipH: x2 < x1, flipV: y2 < y1, line: { color: C.accent6, width: 1.5, endArrowType: "triangle" } });
  if (label) text(slide, label, lx ?? (x1 + x2) / 2 - lw / 2, ly ?? (y1 + y2) / 2 - 0.27, lw, 0.25, { fontSize: 11.5, color: C.text1, align: "center" });
}

export function table(ctx, slide, rows, x, y, w, colW, o = {}) {
  const { C } = ctx;
  const data = rows.map((r, i) => r.map((c, j) => ({ text: c, options: i === 0 ? { bold: true, color: C.background1, fill: { color: C.text2 } } : { bold: j === 0, fill: { color: i % 2 ? C.background1 : C.background2 }, color: C.text1 } })));
  slide.addTable(data, { x, y, w, colW, fontSize: 13, valign: "middle", border: { type: "solid", pt: 0.5, color: "D5DFE2" }, rowH: 0.36, margin: 0.06, ...o });
}

/** Photo recadrée au format voulu et assombrie (dégradé), pour les fonds. */
export async function backdrop(name, wIn, hIn, { from = 0.94, to = 0.35, position = "centre" } = {}) {
  const out = join(OUT, `bg-${name}-${Math.round(wIn * 10)}x${Math.round(hIn * 10)}-${from * 100}-${to * 100}.jpg`);
  if (!existsSync(out)) {
    const W = Math.round(wIn * 150), H = Math.round(hIn * 150);
    const veil = `<svg width="${W}" height="${H}"><defs><linearGradient id="g" x1="0" y1="0" x2="1" y2="0"><stop offset="0" stop-color="#0E1A24" stop-opacity="${from}"/><stop offset="0.55" stop-color="#0E1A24" stop-opacity="${(from + to) / 2}"/><stop offset="1" stop-color="#0E1A24" stop-opacity="${to}"/></linearGradient></defs><rect width="100%" height="100%" fill="url(#g)"/></svg>`;
    await sharp(SRC.photo(name)).resize(W, H, { fit: "cover", position }).composite([{ input: Buffer.from(veil) }]).jpeg({ quality: 84 }).toFile(out);
  }
  return out;
}

export const credits = () => JSON.parse(readFileSync(join(HERE, "photos/credits.json"), "utf8"));

/** Transition en fondu sur chaque diapositive. */
export async function addTransitions(file) {
  const JSZip = createRequire(req.resolve("pptxgenjs"))("jszip");
  const { writeFileSync } = await import("node:fs");
  const zip = await JSZip.loadAsync(readFileSync(file));
  for (const name of Object.keys(zip.files).filter((n) => /^ppt\/slides\/slide\d+\.xml$/.test(n))) {
    const xml = await zip.file(name).async("string");
    if (!xml.includes("<p:transition")) zip.file(name, xml.replace("</p:clrMapOvr>", '</p:clrMapOvr><p:transition spd="med"><p:fade/></p:transition>'));
  }
  for (const n of Object.keys(zip.files)) if (zip.files[n].dir) delete zip.files[n];
  writeFileSync(file, await zip.generateAsync({ type: "nodebuffer", compression: "DEFLATE" }));
}

/** Diagramme de classes simplifié, natif : cls = { id: [x, y, w, nom, [attributs]] }, liens = [[a, b, étiquette]]. */
export function classes(ctx, slide, cls, links, shown = Object.keys(cls)) {
  const { pres, C } = ctx;
  const rect = (k) => { const [x, y, w, , at] = cls[k]; return { x, y, w, h: 0.44 + at.length * 0.25 + 0.1 }; };
  // Point d'ancrage sur le bord, en direction de l'autre boîte.
  const edge = (R, cx, cy, tx, ty) => { const dx = tx - cx, dy = ty - cy; const k = Math.min(R.w / 2 / Math.abs(dx || 1e-6), R.h / 2 / Math.abs(dy || 1e-6)); return [cx + dx * k, cy + dy * k]; };
  const labels = [];
  for (const [a, b, label] of links) {
    const A = rect(a), B = rect(b);
    const ax = A.x + A.w / 2, ay = A.y + A.h / 2, bx = B.x + B.w / 2, by = B.y + B.h / 2;
    const [x1, y1] = edge(A, ax, ay, bx, by), [x2, y2] = edge(B, bx, by, ax, ay);
    slide.addShape(pres.ShapeType.line, { x: Math.min(x1, x2), y: Math.min(y1, y2), w: Math.abs(x2 - x1), h: Math.abs(y2 - y1), flipH: x2 < x1, flipV: y2 < y1, line: { color: C.accent6, width: 1.25, endArrowType: "arrow" } });
    if (label) labels.push([label, (x1 + x2) / 2, (y1 + y2) / 2]);
  }
  for (const k of shown) {
    const [, , , name, at] = cls[k], B = rect(k);
    slide.addText(name, { shape: pres.ShapeType.rect, x: B.x, y: B.y, w: B.w, h: 0.44, fill: { color: C.accent1 }, line: { color: C.accent1, width: 1 }, color: C.background1, bold: true, fontSize: 14, align: "center", valign: "middle", margin: 0 });
    slide.addText(at.join("\n"), { shape: pres.ShapeType.rect, x: B.x, y: B.y + 0.44, w: B.w, h: B.h - 0.44, fill: { color: C.background2 }, line: { color: C.accent1, width: 1 }, color: C.text1, fontSize: 12, valign: "middle", margin: 5 });
  }
  for (const [label, x, y] of labels) {
    const w = label.length * 0.085 + 0.1;
    slide.addText(label, { x: x - w / 2, y: y - 0.11, w, h: 0.22, fill: { color: C.background1 }, fontSize: 11, color: C.accent1, align: "center", valign: "middle", margin: 0, isTextBox: true });
  }
}

/** Coupe une image très haute en deux colonnes (haut à gauche, bas à droite). */
export async function halves(name) {
  const m = await size(SRC.diag(name)), h = Math.ceil(m.height / 2);
  const out = [];
  for (const [i, top] of [[0, 0], [1, m.height - h]]) {
    const f = join(OUT, `${name}-${i}.png`);
    await sharp(SRC.diag(name)).extract({ left: 0, top, width: m.width, height: h }).png().toFile(f);
    out.push(f);
  }
  return out;
}
