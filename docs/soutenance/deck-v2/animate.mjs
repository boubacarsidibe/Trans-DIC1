// Animations PowerPoint (apparitions au clic) et transitions, que pptxgenjs ne sait pas écrire.
// Principe : step(slide, n, effet, dessiner) nomme les objets dessinés « anim-n-effet-i » ;
// animate(fichier) transforme ces noms en séquence d'animations : un clic par valeur de n.
import { readFileSync, writeFileSync } from "node:fs";
import { createRequire } from "node:module";
import { req } from "./lib.mjs";

let counter = 0;

/** Tout ce que « draw » ajoute à la diapositive apparaît au clic n (effets : fade, wipe, up, zoom). */
export async function step(slide, n, effect, draw) {
  const saved = {};
  for (const m of ["addShape", "addText", "addImage", "addTable"]) {
    saved[m] = Object.prototype.hasOwnProperty.call(slide, m) ? slide[m] : null;
    const original = slide[m].bind(slide);
    slide[m] = (...args) => {
      const i = m === "addImage" ? 0 : 1;
      args[i] = { ...(args[i] ?? {}), objectName: `anim-${n}-${effect}-${++counter}` };
      return original(...args);
    };
  }
  try { await draw(); } finally {
    for (const [m, f] of Object.entries(saved)) { if (f) slide[m] = f; else delete slide[m]; }
  }
}

const PRESETS = { fade: [10, 0], wipe: [22, 8], up: [42, 0], zoom: [53, 16] };

function behaviours(effect, spid, nextId) {
  const target = `<p:tgtEl><p:spTgt spid="${spid}"/></p:tgtEl>`;
  const show = `<p:set><p:cBhvr><p:cTn id="${nextId()}" dur="1" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst></p:cTn>${target}<p:attrNameLst><p:attrName>style.visibility</p:attrName></p:attrNameLst></p:cBhvr><p:to><p:strVal val="visible"/></p:to></p:set>`;
  const filter = (f, d) => `<p:animEffect transition="in" filter="${f}"><p:cBhvr><p:cTn id="${nextId()}" dur="${d}"/>${target}</p:cBhvr></p:animEffect>`;
  const move = (attr, from, to, d) => `<p:anim calcmode="lin" valueType="num"><p:cBhvr><p:cTn id="${nextId()}" dur="${d}" fill="hold"/>${target}<p:attrNameLst><p:attrName>${attr}</p:attrName></p:attrNameLst></p:cBhvr><p:tavLst><p:tav tm="0"><p:val><p:strVal val="${from}"/></p:val></p:tav><p:tav tm="100000"><p:val><p:strVal val="${to}"/></p:val></p:tav></p:tavLst></p:anim>`;
  if (effect === "wipe") return show + filter("wipe(left)", 500);
  if (effect === "up") return show + filter("fade", 600) + move("ppt_x", "#ppt_x", "#ppt_x", 600) + move("ppt_y", "#ppt_y+.08", "#ppt_y", 600);
  if (effect === "zoom") return show + move("ppt_w", "0", "#ppt_w", 450) + move("ppt_h", "0", "#ppt_h", 450) + filter("fade", 450);
  return show + filter("fade", 600);
}

function timing(shapes) {
  let id = 2;
  const nextId = () => ++id;
  const steps = [...new Set(shapes.map((s) => s.step))].sort((a, b) => a - b);
  const clicks = steps.map((n) => {
    const outer = nextId(), inner = nextId();
    const effects = shapes.filter((s) => s.step === n).map((s, i) => {
      const [preset, subtype] = PRESETS[s.effect];
      const cid = nextId();
      // Léger décalage entre les objets d'un même clic : ils arrivent en cascade.
      const delay = Math.min(i * 45, 600);
      return `<p:par><p:cTn id="${cid}" presetID="${preset}" presetClass="entr" presetSubtype="${subtype}" fill="hold"${s.text ? ' grpId="0"' : ""} nodeType="${i === 0 ? "clickEffect" : "withEffect"}"><p:stCondLst><p:cond delay="${delay}"/></p:stCondLst><p:childTnLst>${behaviours(s.effect, s.spid, nextId)}</p:childTnLst></p:cTn></p:par>`;
    }).join("");
    return `<p:par><p:cTn id="${outer}" fill="hold"><p:stCondLst><p:cond delay="indefinite"/></p:stCondLst><p:childTnLst><p:par><p:cTn id="${inner}" fill="hold"><p:stCondLst><p:cond delay="0"/></p:stCondLst><p:childTnLst>${effects}</p:childTnLst></p:cTn></p:par></p:childTnLst></p:cTn></p:par>`;
  }).join("");
  const build = shapes.filter((s) => s.text).map((s) => `<p:bldP spid="${s.spid}" grpId="0" animBg="1"/>`).join("");
  return `<p:timing><p:tnLst><p:par><p:cTn id="1" dur="indefinite" restart="never" nodeType="tmRoot"><p:childTnLst><p:seq concurrent="1" nextAc="seek"><p:cTn id="2" dur="indefinite" nodeType="mainSeq"><p:childTnLst>${clicks}</p:childTnLst></p:cTn><p:prevCondLst><p:cond evt="onPrev" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:prevCondLst><p:nextCondLst><p:cond evt="onNext" delay="0"><p:tgtEl><p:sldTgt/></p:tgtEl></p:cond></p:nextCondLst></p:seq></p:childTnLst></p:cTn></p:par></p:tnLst>${build ? `<p:bldLst>${build}</p:bldLst>` : ""}</p:timing>`;
}

/** Écrit les transitions (« push » pour les diapositives de pushed, fondu sinon) et les animations. */
export async function animate(file, pushed = new Set()) {
  const JSZip = createRequire(req.resolve("pptxgenjs"))("jszip");
  const zip = await JSZip.loadAsync(readFileSync(file));
  let total = 0;
  for (const name of Object.keys(zip.files).filter((n) => /^ppt\/slides\/slide\d+\.xml$/.test(n))) {
    const number = Number(name.match(/\d+/)[0]);
    const xml = await zip.file(name).async("string");
    const shapes = [];
    for (const [block, tag] of xml.matchAll(/<p:(sp|pic|cxnSp|graphicFrame)>[\s\S]*?<\/p:\1>/g)) {
      const m = block.match(/<p:cNvPr id="(\d+)" name="anim-(\d+)-(\w+)-\d+"/);
      if (m) shapes.push({ spid: m[1], step: Number(m[2]), effect: m[3], text: tag === "sp" && block.includes("<p:txBody>") });
    }
    total += shapes.length;
    const transition = pushed.has(number) ? '<p:transition spd="med"><p:push dir="u"/></p:transition>' : '<p:transition spd="med"><p:fade/></p:transition>';
    zip.file(name, xml.replace("</p:clrMapOvr>", `</p:clrMapOvr>${transition}${shapes.length ? timing(shapes) : ""}`));
  }
  for (const n of Object.keys(zip.files)) if (zip.files[n].dir) delete zip.files[n];
  writeFileSync(file, await zip.generateAsync({ type: "nodebuffer", compression: "DEFLATE" }));
  return total;
}
