// Version de soutenance : peu de texte, diagrammes essentiels, apparitions au clic.
// Construit deliverables/Trans-DIC1-soutenance-finale.pptx. Même prérequis que build.mjs.
import { join, resolve } from "node:path";
import { existsSync } from "node:fs";
import * as L from "./lib.mjs";
import { step, animate } from "./animate.mjs";
const { SRC, text, box, hex, node, arrow, fit, screen, backdrop } = L;

const ctx = await L.createDeck();
const { pres, C } = ctx;
let section = "", count = 0;
const pushed = new Set(), photos = new Set();
const sec = (t) => { section = t; pres.addSection({ title: t }); };
const photo = (name, ...a) => { photos.add(name); return backdrop(name, ...a); };
function add(master, title, notes) {
  const s = pres.addSlide({ masterName: master, sectionTitle: section });
  count++;
  if (title) s.addText(title, { placeholder: "title" });
  if (notes) s.addNotes(notes);
  return s;
}

async function divider(num, title, name, notes) {
  const s = add("PLEIN", null, notes);
  pushed.add(count);
  s.background = { path: await photo(name, 13.333, 7.5) };
  s.addText(title, { placeholder: "title" });
  await step(s, 1, "zoom", async () => {
    await hex(ctx, s, 0.55, 1.15, 1.35, null, "accent2");
    text(s, String(num), 0.55, 1.15, 1.35, 1.35, { fontSize: 40, bold: true, color: C.text2, align: "center", valign: "middle" });
  });
}

/** Rangée de grands hexagones avec un repère court : un clic chacun. */
async function pillars(s, items, y, { dark = false, from = 1 } = {}) {
  const w = 12.23 / items.length;
  for (let i = 0; i < items.length; i++) {
    const [ico, word] = items[i], x = 0.55 + i * w;
    await step(s, from + i, "up", async () => {
      await hex(ctx, s, x + w / 2 - 0.8, y, 1.6, ico, i % 2 ? (dark ? "accent2" : "text1") : "accent1");
      text(s, word, x + 0.1, y + 1.8, w - 0.2, 0.9, { fontSize: 21, bold: true, align: "center", color: dark ? C.background1 : C.text1, fontFace: "+mj-lt" });
    });
  }
}

// ───────── Ouverture
sec("Ouverture");
{
  const s = add("COUVERTURE", null, "Bonjour. Nous vous présentons Trans-DIC1, la plateforme de supervision du réseau et des serveurs de l'École Polytechnique de Thiès, réalisée pour le Centre de Ressources Informatiques.");
  s.background = { path: await photo("racks1", 13.333, 7.5, { from: 0.97, to: 0.2 }) };
  s.addText("Trans-DIC1", { placeholder: "title" });
  await step(s, 1, "wipe", () => text(s, "Voir les pannes avant les utilisateurs", 0.55, 3.4, 9, 0.7, { fontSize: 30, color: C.background1, fontFace: "+mj-lt" }));
  await step(s, 2, "up", () => {
    text(s, "Boubacar Sidibe et Khadija Dieng", 0.55, 5.45, 8, 0.45, { fontSize: 22, bold: true, color: C.accent2 });
    text(s, "École Polytechnique de Thiès, soutenance DIC1, 2026", 0.55, 5.95, 8, 0.4, { fontSize: 16, color: C.background2 });
  });
}
{
  const s = add("SOMBRE", "Plan", "Notre présentation suit cinq temps : la problématique, la conception, les fonctionnalités, les technologies, puis le bilan.");
  await fit(s, await photo("switch2", 5, 5.5, { from: 0.35, to: 0.1 }), 7.8, 1.35, 5, 5.5, "Câbles réseau branchés sur un commutateur");
  const plan = ["Problématique", "Conception", "Fonctionnalités", "Technologies", "Bilan"];
  for (let i = 0; i < plan.length; i++) {
    const y = 1.45 + i * 1.08;
    await step(s, i + 1, "wipe", async () => {
      await hex(ctx, s, 0.55, y, 0.82, null, i % 2 ? "accent1" : "accent2");
      text(s, String(i + 1), 0.55, y, 0.82, 0.82, { fontSize: 22, bold: true, color: C.background1, align: "center", valign: "middle" });
      text(s, plan[i], 1.65, y, 5.5, 0.82, { fontSize: 28, bold: true, color: C.background1, valign: "middle", fontFace: "+mj-lt" });
    });
  }
}

// ───────── 1. Problématique
sec("Problématique");
await divider(1, "Problématique", "closet", "Pourquoi ce projet ?");
{
  const s = add("CONTENU", "Un lundi matin au CRI", "Scénario type. [CLIC] À 8 h, le routeur central tombe. [CLIC] Personne ne le voit : c'est un enseignant qui appelle. [CLIC] On teste les équipements un par un. [CLIC] La cause n'est trouvée qu'à 9 h 10.");
  await fit(s, await photo("closet", 5.6, 5.2, { from: 0.1, to: 0.05 }), 0.55, 1.4, 5.6, 5.2, "Baie réseau aux câbles emmêlés", true);
  const t = [["8 h 00", "Le routeur tombe", "accent3"], ["8 h 20", "Un enseignant appelle", "accent2"], ["8 h 35", "Tests un par un", "accent2"], ["9 h 10", "Cause trouvée", "accent4"]];
  for (let i = 0; i < t.length; i++) {
    const y = 1.55 + i * 1.3;
    await step(s, i + 1, "wipe", () => {
      node(ctx, s, 6.65, y, 1.7, 1.0, t[i][0], null, t[i][2]);
      text(s, t[i][1], 8.65, y, 4.2, 1.0, { fontSize: 26, color: C.text1, valign: "middle", fontFace: "+mj-lt" });
    });
  }
}
{
  const s = add("SOMBRE", "La problématique", "Notre question : comment permettre au CRI de voir les pannes avant les utilisateurs ? Elle se décompose en quatre besoins. [CLIC] Savoir ce que l'on a. [CLIC] Savoir si cela fonctionne. [CLIC] Prévenir la bonne personne. [CLIC] Comprendre et agir.");
  text(s, "Comment voir les pannes avant les utilisateurs ?", 0.55, 1.5, 12.2, 0.9, { fontSize: 34, color: C.accent2, align: "center", fontFace: "+mj-lt" });
  await pillars(s, [["Boxes", "Inventorier"], ["Activity", "Mesurer"], ["BellRing", "Alerter"], ["Wrench", "Comprendre et agir"]], 3.2, { dark: true });
}
{
  const s = add("TEINTE", "Nos objectifs", "Quatre objectifs mesurables. [CLIC] Détecter une panne en moins de cinq minutes. [CLIC] Prévenir les administrateurs au bout de dix minutes si une alerte critique reste sans réponse. [CLIC] Remettre la plateforme en service en quatre heures au plus. [CLIC] Au moins 80 % de couverture de tests.");
  const o = [["< 5 min", "détection"], ["10 min", "escalade critique"], ["4 h", "remise en service"], ["80 %", "couverture minimale"]];
  for (let i = 0; i < 4; i++) {
    const x = 0.55 + i * 3.1;
    await step(s, i + 1, "zoom", () => {
      box(ctx, s, x, 2.1, 2.9, 3.4, "background1");
      text(s, o[i][0], x, 2.7, 2.9, 1.3, { fontSize: 54, bold: true, color: C.accent1, align: "center", valign: "middle", fontFace: "+mj-lt" });
      text(s, o[i][1], x + 0.1, 4.35, 2.7, 0.6, { fontSize: 20, color: C.text1, align: "center" });
    });
  }
}
{
  const s = add("CONTENU", "Pourquoi pas un outil existant ?", "Nous avons comparé les références libres. [CLIC] Aucune ne couvre seule l'ensemble de ces besoins ; Zabbix reste la référence pour les très grands parcs. [CLIC] Notre choix : développer le métier, réutiliser les briques éprouvées.");
  const y = "✓", p = "◐", n = "✗";
  const rows = [["", "Zabbix", "LibreNMS", "Prometheus", "Uptime Kuma", "Trans-DIC1"], ["Escalade et audit", p, p, n, n, y], ["Alerte racine", p, y, n, n, y], ["Anomalies", p, n, p, n, y], ["Périmètre par site", y, y, p, p, y], ["En français", p, p, p, p, y], ["Très grands parcs", y, y, y, n, p]];
  const data = rows.map((r, i) => r.map((c, j) => ({ text: c, options: i === 0 ? { bold: true, color: C.background1, fill: { color: j === 5 ? C.accent1 : C.text2 } } : { bold: j === 0 || j === 5, color: C.text1, fill: { color: j === 5 ? C.background2 : C.background1 } } })));
  await step(s, 1, "fade", () => s.addTable(data, { x: 0.55, y: 1.35, w: 12.23, colW: [3.48, 1.75, 1.75, 1.75, 1.75, 1.75], fontSize: 19, rowH: 0.62, align: "center", valign: "middle", border: { type: "solid", pt: 0.5, color: "D5DFE2" } }));
  await step(s, 2, "up", () => text(s, "Développer le métier, réutiliser l'éprouvé", 0.55, 6.1, 12.23, 0.6, { fontSize: 26, bold: true, color: C.accent1, align: "center", fontFace: "+mj-lt" }));
}

// ───────── 2. Conception : les cinq diagrammes essentiels
sec("Conception");
await divider(2, "Conception", "pcb", "Cinq diagrammes essentiels.");
{
  const s = add("CONTENU", "Qui fait quoi", "Diagramme de cas d'utilisation. [CLIC] Le lecteur consulte. [CLIC] L'opérateur NOC hérite du lecteur et agit sur les alertes. [CLIC] L'administrateur hérite de l'opérateur et configure.");
  const actors = [["Lecteur", 1.45, ["Consulter l'état", "Voir l'historique", "Lire les rapports"]], ["Opérateur NOC", 3.35, ["Traiter les alertes", "Planifier une maintenance", "Diagnostiquer et corriger"]], ["Administrateur", 5.25, ["Gérer le parc", "Gérer les comptes", "Régler les alertes"]]];
  for (let i = 0; i < 3; i++) {
    const [name, y, cases] = actors[i];
    await step(s, i + 1, "wipe", async () => {
      await hex(ctx, s, 0.75, y + 0.1, 0.9, "UserRound", "text2");
      text(s, name, 1.8, y + 0.28, 2, 0.5, { fontSize: 18, bold: true, color: C.text1, valign: "middle" });
      arrow(ctx, s, 3.75, y + 0.55, 4.35, y + 0.55);
      cases.forEach((c, k) => s.addText(c, { shape: pres.ShapeType.ellipse, x: 4.45 + k * 2.8, y, w: 2.65, h: 1.1, fill: { color: C.background2 }, line: { color: C.accent1, width: 1.5 }, fontSize: 16, color: C.text1, align: "center", valign: "middle", margin: 2 }));
      if (i) { arrow(ctx, s, 1.2, y + 0.05, 1.2, y - 0.75); text(s, "hérite", 1.32, y - 0.5, 0.9, 0.25, { fontSize: 12, color: C.accent6 }); }
    });
  }
}
{
  const s = add("CONTENU", "Architecture", "Vue des conteneurs. [CLIC] Utilisateurs et agents entrent par un seul point : Nginx, en HTTPS. [CLIC] Le serveur Spring Boot porte la logique. [CLIC] PostgreSQL stocke tout. [CLIC] Vers l'extérieur : équipements, services et canaux. C'est un monolithe modulaire : 21 modules dont les frontières sont vérifiées par des tests.");
  await step(s, 1, "wipe", () => {
    node(ctx, s, 0.55, 2.0, 2.0, 1.0, "Navigateur", "personnel EPT");
    node(ctx, s, 0.55, 4.5, 2.0, 1.0, "Agents", "Linux, Windows");
    node(ctx, s, 3.8, 3.1, 2.0, 1.3, "Nginx", "point d'entrée", "text2");
    arrow(ctx, s, 2.55, 2.5, 3.8, 3.5, "HTTPS", 2.7, 2.6, 0.9);
    arrow(ctx, s, 2.55, 5.0, 3.8, 4.0, "HTTPS", 2.7, 4.75, 0.9);
  });
  await step(s, 2, "zoom", () => {
    node(ctx, s, 6.85, 3.0, 3.0, 1.5, "Serveur Spring Boot", "21 modules métier", "accent1");
    arrow(ctx, s, 5.8, 3.75, 6.85, 3.75, "API, SSE", 5.8, 3.4, 1.05);
  });
  await step(s, 3, "up", () => {
    node(ctx, s, 7.1, 5.6, 2.5, 1.1, "PostgreSQL 16", "toutes les données", "text2");
    arrow(ctx, s, 8.35, 4.5, 8.35, 5.6);
  });
  await step(s, 4, "wipe", () => {
    [["Équipements", "SNMP, syslog, flux", 1.6], ["Services", "sondes", 3.25], ["Canaux", "e-mail, Telegram", 4.9]].forEach(([a, b, y]) => {
      node(ctx, s, 10.75, y, 2.05, 1.05, a, b);
      arrow(ctx, s, 9.85, 3.75, 10.75, y + 0.52);
    });
  });
}
{
  const s = add("CONTENU", "Modèle du domaine", "Diagramme de classes du domaine. [CLIC] Le site regroupe les équipements. [CLIC] Chaque équipement produit des mesures et porte des services. [CLIC] Une règle déclenche une alerte. [CLIC] L'alerte est regroupée en incident, traitée par un utilisateur et notifiée.");
  const K = {
    site: [0.55, 1.5, 2.6, "Site", ["nom", "objectif SLA"]], eq: [5.35, 1.5, 2.6, "Equipement", ["adresse, type", "statut"]],
    srv: [10.15, 1.5, 2.6, "Service", ["sonde", "dépendances"]], met: [10.15, 3.45, 2.6, "Mesure", ["valeur", "date"]],
    rule: [0.55, 3.7, 2.6, "Règle", ["seuil", "durée"]], al: [5.35, 3.7, 2.6, "Alerte", ["sévérité", "état"]],
    user: [0.55, 5.6, 2.6, "Utilisateur", ["rôle", "périmètre"]], inc: [5.35, 5.75, 2.6, "Incident", ["alerte racine"]],
    not: [10.15, 5.5, 2.6, "Notification", ["canal", "état"]],
  };
  // [boîtes à montrer, boîtes déjà là auxquelles elles se relient, liens]
  const stages = [
    [["site", "eq"], [], [["site", "eq", "regroupe"]]],
    [["srv", "met"], ["eq"], [["eq", "srv", "héberge"], ["eq", "met", "produit"]]],
    [["rule", "al"], ["eq"], [["eq", "al", "concerne"], ["rule", "al", "déclenche"]]],
    [["user", "inc", "not"], ["al"], [["user", "al", "traite"], ["inc", "al", "regroupe"], ["al", "not", "annonce"]]],
  ];
  for (let i = 0; i < stages.length; i++) {
    const [show, known, links] = stages[i];
    await step(s, i + 1, "fade", () => {
      // Les boîtes déjà affichées (known) servent à ancrer les liens sans être redessinées.
      L.classes(ctx, s, Object.fromEntries([...known, ...show].map((k) => [k, K[k]])), links, show);
    });
  }
}
{
  const s = add("CONTENU", "De la mesure à la notification", "Diagramme de séquence principal. [CLIC] L'agent envoie ses mesures. [CLIC] Elles sont enregistrées. [CLIC] Les règles sont évaluées. [CLIC] Le moteur vérifie que le dépassement dure. [CLIC] L'alerte est créée et la personne de garde est prévenue.");
  const actors = ["Agent", "Serveur", "PostgreSQL", "Moteur d'alertes", "Personne de garde"], w = 12.23 / actors.length, cx = (i) => 0.55 + w * i + w / 2;
  actors.forEach((a, i) => {
    node(ctx, s, cx(i) - w / 2 + 0.15, 1.35, w - 0.3, 0.7, a, null, i % 2 ? "text2" : "accent1");
    s.addShape(pres.ShapeType.line, { x: cx(i), y: 2.05, w: 0, h: 4.75, line: { color: C.accent6, width: 0.75, dashType: "dash" } });
  });
  const msgs = [[0, 1, "mesures"], [1, 2, "enregistrer"], [1, 3, "évaluer"], [3, 2, "dépassement durable ?"], [3, 4, "alerte, notification"]];
  for (let k = 0; k < msgs.length; k++) {
    const [f, t, label] = msgs[k], y = 2.8 + k * 0.85, a = cx(f), b = cx(t);
    await step(s, k + 1, "wipe", () => {
      s.addShape(pres.ShapeType.line, { x: Math.min(a, b), y, w: Math.abs(b - a), h: 0, flipH: b < a, line: { color: C.text1, width: 2.25, endArrowType: "triangle" } });
      text(s, label, Math.min(a, b), y - 0.42, Math.abs(b - a), 0.36, { fontSize: 17, bold: true, color: C.accent1, align: "center", valign: "bottom" });
    });
  }
}
{
  const s = add("CONTENU", "La vie d'une alerte", "Diagramme d'états. [CLIC] Une alerte s'ouvre. [CLIC] Un opérateur la prend en charge. [CLIC] Elle est résolue, automatiquement ou à la main. [CLIC] En cas de rechute, elle est rouverte. [CLIC] Enfin elle est archivée.");
  await step(s, 1, "zoom", () => node(ctx, s, 0.8, 3.4, 2.4, 1.2, "Ouverte", null, "accent3"));
  await step(s, 2, "wipe", () => { node(ctx, s, 4.2, 1.55, 2.4, 1.2, "En cours", null, "accent5"); arrow(ctx, s, 2.6, 3.4, 4.2, 2.15, "prise en charge", 1.5, 2.35, 2); });
  await step(s, 3, "wipe", () => {
    node(ctx, s, 7.3, 3.4, 2.4, 1.2, "Résolue", null, "accent4");
    arrow(ctx, s, 6.6, 2.15, 7.9, 3.4, "résolution", 7.3, 2.45, 1.8);
    arrow(ctx, s, 3.2, 3.75, 7.3, 3.75, "retour à la normale", 3.9, 3.35, 2.7);
  });
  await step(s, 4, "up", () => arrow(ctx, s, 7.3, 4.25, 3.2, 4.25, "rechute", 3.9, 4.35, 2.7));
  await step(s, 5, "wipe", () => { node(ctx, s, 10.4, 3.4, 2.35, 1.2, "Archivée", null, "text2"); arrow(ctx, s, 9.7, 4.0, 10.4, 4.0); });
}

// ───────── 3. Fonctionnalités
sec("Fonctionnalités");
await divider(3, "Fonctionnalités", "noc2", "Pour chaque fonctionnalité : ce qu'on voit, comment elle marche, comment elle est réalisée.");

/**
 * Une fonctionnalité : une diapositive « voir » (capture et trois repères) puis une diapositive
 * « comment » (étapes au clic, puis les briques de réalisation).
 */
async function feature({ title, shot, picture, keys, steps, made, say }) {
  {
    const s = add("TEINTE", title, `[CLIC] ${say[0]} ${keys.map((k) => `[CLIC] ${k[1]}.`).join(" ")}`);
    await step(s, 1, "zoom", async () => {
      if (shot) await screen(ctx, s, SRC[shot[0]](shot[1]), 0.45, 1.3, 9.0, 5.55, `Capture : ${title}`);
      else await fit(s, await photo(picture, 9, 5.4, { from: 0.1, to: 0.05 }), 0.45, 1.35, 9, 5.4, `Illustration : ${title}`, true);
    });
    for (let i = 0; i < keys.length; i++) {
      const y = 1.65 + i * 1.75;
      await step(s, i + 2, "up", async () => {
        await hex(ctx, s, 10.55, y, 0.95, keys[i][0]);
        text(s, keys[i][1], 9.65, y + 1.03, 2.75, 0.55, { fontSize: 18, bold: true, color: C.text1, align: "center" });
      });
    }
  }
  {
    const s = add("CONTENU", `${title} : comment ça marche`, `${say[1]}
${steps.map((x) => `[CLIC] ${x[1]}.`).join(" ")} [CLIC] Réalisation : ${made.join(", ")}.`);
    const n = steps.length, w = 12.23 / n;
    for (let i = 0; i < n; i++) {
      const [ico, word] = steps[i], x = 0.55 + i * w;
      await step(s, i + 1, "wipe", async () => {
        await hex(ctx, s, x + w / 2 - 0.65, 1.75, 1.3, ico, i % 2 ? "text2" : "accent1");
        text(s, word, x + 0.05, 3.25, w - 0.1, 0.9, { fontSize: 19, bold: true, color: C.text1, align: "center", fontFace: "+mj-lt" });
        if (i < n - 1) arrow(ctx, s, x + w / 2 + 0.78, 2.4, x + w * 1.5 - 0.78, 2.4);
      });
    }
    await step(s, n + 1, "up", () => {
      box(ctx, s, 0.55, 4.75, 12.23, 1.85);
      text(s, "Réalisation", 0.85, 4.95, 4, 0.4, { fontSize: 17, bold: true, color: C.accent1 });
      const cw = 11.65 / made.length;
      made.forEach((m, i) => node(ctx, s, 0.85 + i * cw, 5.5, cw - 0.2, 0.8, m, null, "background1"));
    });
  }
}

const F = [
  { title: "Se connecter et agir selon son rôle", shot: ["ecran", "00-connexion"], keys: [["KeyRound", "Local, LDAP, OIDC"], ["Smartphone", "Double facteur"], ["UserCheck", "Rôle et périmètre"]],
    steps: [["LogIn", "Identifiants"], ["ShieldCheck", "Vérification"], ["Ticket", "Jetons"], ["Filter", "Droits par site"]], made: ["Spring Security", "JWT et cookie", "BCrypt, TOTP"],
    say: ["La connexion accepte un compte local, l'annuaire de l'école ou la connexion unique.", "La personne s'identifie, le serveur vérifie, délivre un jeton court et un cookie de renouvellement, puis filtre chaque requête selon le rôle et les sites."] },
  { title: "Connaître son parc", shot: ["demo", "equipements"], keys: [["Boxes", "Inventaire"], ["Radar", "Découverte"], ["Network", "Topologie"]],
    steps: [["FileSpreadsheet", "Saisir ou importer"], ["Radar", "Découvrir"], ["Rocket", "Inscrire l'agent"], ["Network", "Relier"]], made: ["Module inventory", "SNMP4J, LLDP", "PostgreSQL"],
    say: ["L'inventaire est le socle : tout est rattaché à un équipement connu.", "Les équipements sont saisis, importés, découverts par SNMP ou inscrits par leur agent, puis reliés dans la topologie."] },
  { title: "Collecter les mesures", shot: ["ecran", "17-historique"], keys: [["Terminal", "Agent"], ["Router", "SNMP"], ["Activity", "Sondes"]],
    steps: [["Cpu", "Relever"], ["ArrowUpFromLine", "Envoyer"], ["CheckCheck", "Valider"], ["Database", "Stocker"], ["BellRing", "Évaluer"]], made: ["Agent Python sans dépendance", "Point d'entrée unique", "Partitions mensuelles"],
    say: ["Trois sources principales : l'agent sur les serveurs, SNMP pour le réseau, des sondes pour les services.", "Toutes les mesures passent par le même point d'entrée : validation, stockage, puis évaluation des règles."] },
  { title: "Voir le réseau en direct", shot: ["demo", "tableau-de-bord"], keys: [["Hexagon", "Carte du parc"], ["Radio", "Temps réel"], ["Maximize", "Mur NOC"]],
    steps: [["Zap", "Changement"], ["Inbox", "Outbox"], ["Share2", "LISTEN / NOTIFY"], ["Radio", "SSE"], ["Monitor", "Écran à jour"]], made: ["Server-Sent Events", "React 19", "Score de santé"],
    say: ["Le tableau de bord montre l'état de tout le parc.", "Un changement est écrit dans la base, relayé, puis poussé aux navigateurs sans recharger la page."] },
  { title: "Détecter sans fausses alertes", shot: ["ecran", "06-regles"], keys: [["SlidersHorizontal", "Seuils"], ["History", "Essai sur l'historique"], ["Sparkles", "Anomalies"]],
    steps: [["Activity", "Mesure"], ["Timer", "Confirmation"], ["BellRing", "Ouverture"], ["ArrowDownUp", "Hystérésis"], ["CircleCheck", "Résolution"]], made: ["Règles et seuils adaptatifs", "Index uniques", "Statistiques écrites à la main"],
    say: ["Les règles définissent quand ouvrir une alerte ; des détections avancées complètent les seuils.", "Le dépassement doit durer, une seule alerte est active, et elle ne se ferme que sous un seuil de retour."] },
  { title: "Une panne, une seule notification", shot: ["demo", "alertes"], keys: [["GitMerge", "Alerte racine"], ["Layers", "Incident"], ["BellOff", "Anti-tempête"]],
    steps: [["Unplug", "Panne"], ["Network", "Topologie"], ["Target", "Racine"], ["Layers", "Regroupement"], ["BellRing", "Une notification"]], made: ["Corrélation déterministe", "Requêtes récursives", "Fenêtre de 10 min"],
    say: ["Quand un commutateur tombe, tout ce qui est derrière tombe aussi.", "La plateforme remonte la topologie, désigne la cause, regroupe les alertes et ne notifie qu'une fois."] },
  { title: "Prévenir la bonne personne", shot: ["ecran", "10-astreinte"], keys: [["Send", "Six canaux"], ["CalendarClock", "Astreinte"], ["MessageCircle", "Telegram"]],
    steps: [["UserRound", "Principal"], ["UsersRound", "Secondaire"], ["Crown", "Administrateurs"], ["Hand", "Prise en charge"]], made: ["Motif outbox", "Plannings et rotations", "Bot Telegram"],
    say: ["E-mail, Telegram, Teams, Slack, webhook et syslog ; la personne de garde d'abord.", "Sans réponse, l'alerte monte d'un niveau. La prise en charge arrête l'escalade, même depuis le téléphone."] },
  { title: "Diagnostiquer et corriger", shot: ["demo", "topologie"], keys: [["SearchCheck", "Causes probables"], ["Unplug", "Impact"], ["Wrench", "Action corrective"]],
    steps: [["SearchCheck", "Indices"], ["ListOrdered", "Causes classées"], ["ShieldCheck", "Approbation"], ["Terminal", "Action par l'agent"], ["CircleCheck", "Vérification"]], made: ["Diagnostic expliqué", "Cause racine", "Actions déclarées sur la machine"],
    say: ["La plateforme explique une alerte et mesure ce qu'une panne entraîne.", "Les causes sont classées avec leurs preuves ; une action autorisée est exécutée par l'agent puis vérifiée."] },
  { title: "Rendre compte et anticiper", shot: ["demo", "rapports"], keys: [["Percent", "Disponibilité"], ["ClipboardList", "Post-mortem"], ["CircleGauge", "Risque à 24 h"]],
    steps: [["Database", "Historique"], ["Calculator", "Indicateurs"], ["FileText", "PDF et CSV"], ["TrendingUp", "Prévision"]], made: ["SLA, MTTA, MTTR", "OpenPDF", "Régression logistique"],
    say: ["Les rapports mesurent la disponibilité par site et documentent les incidents.", "L'historique produit les indicateurs et les documents ; un modèle simple et expliqué estime le risque de panne, testé pour l'instant sur des pannes simulées."] },
  { title: "Protéger le parc", shot: ["ecran", "08-securite"], keys: [["Bug", "Attaques web"], ["MonitorCheck", "Postes (EDR)"], ["ScrollText", "Audit"]],
    steps: [["FileSearch", "Journaux"], ["Fingerprint", "Signatures"], ["GitCompareArrows", "Écarts"], ["Crosshair", "MITRE ATT&CK"], ["Siren", "Alerte"]], made: ["Module threat", "EDR léger dans l'agent", "Journal d'audit"],
    say: ["La plateforme surveille aussi la sécurité : journaux, postes et actions des utilisateurs.", "Les journaux et la description des postes sont comparés à des signatures et à une ligne de base."] },
];
{
  const s = add("SOMBRE", "Dix fonctionnalités", "Voici les dix fonctionnalités que nous allons parcourir, dans l'ordre de vie d'une information.");
  for (let i = 0; i < F.length; i++) {
    const col = Math.floor(i / 5), y = 1.45 + (i % 5) * 1.08, x = 0.55 + col * 6.2;
    await step(s, col + 1, "wipe", async () => {
      await hex(ctx, s, x, y, 0.75, F[i].keys[0][0], col ? "accent1" : "accent2");
      text(s, F[i].title, x + 0.95, y, 5, 0.75, { fontSize: 20, color: C.background1, valign: "middle", fontFace: "+mj-lt" });
    });
  }
}
for (const f of F) await feature(f);

// ───────── 4. Technologies
sec("Technologies");
await divider(4, "Technologies", "fibre", "Les outils utilisés.");
{
  const s = add("CONTENU", "Nos technologies", "[CLIC] Côté serveur : Java 21, Spring Boot et Spring Security. [CLIC] Données : PostgreSQL et Flyway. [CLIC] Interface : React, Vite et Tailwind ; agent en Python. [CLIC] Exploitation : Docker, Nginx, Prometheus, Grafana, Kubernetes. [CLIC] Qualité : JUnit, Vitest, GitHub.");
  const rows = [
    ["Serveur", [["openjdk", "Java 21"], ["springboot", "Spring Boot"], ["springsecurity", "Spring Security"], ["hibernate", "Hibernate"], ["apachemaven", "Maven"]]],
    ["Données", [["postgresql", "PostgreSQL"], ["flyway", "Flyway"], ["openid", "OpenID Connect"], ["swagger", "OpenAPI"]]],
    ["Interface et agent", [["react", "React"], ["vite", "Vite"], ["tailwindcss", "Tailwind CSS"], ["python", "Python"]]],
    ["Exploitation", [["docker", "Docker"], ["nginx", "Nginx"], ["prometheus", "Prometheus"], ["grafana", "Grafana"], ["kubernetes", "Kubernetes"]]],
    ["Qualité", [["junit5", "JUnit 5"], ["vitest", "Vitest"], ["github", "GitHub"]]],
  ];
  for (let i = 0; i < rows.length; i++) {
    const [name, items] = rows[i], y = 1.32 + i * 1.12;
    await step(s, i + 1, "wipe", async () => {
      node(ctx, s, 0.55, y, 2.5, 0.95, name, null, i % 2 ? "text2" : "accent1");
      for (let k = 0; k < items.length; k++) {
        const x = 3.25 + k * 1.92;
        box(ctx, s, x, y, 1.82, 0.95);
        if (existsSync(SRC.logo(items[k][0]))) await fit(s, SRC.logo(items[k][0]), x + 0.66, y + 0.06, 0.5, 0.5, `Logo ${items[k][1]}`);
        text(s, items[k][1], x, y + 0.6, 1.82, 0.3, { fontSize: 13.5, bold: true, color: C.text1, align: "center" });
      }
    });
  }
}

// ───────── 5. Bilan
sec("Bilan");
await divider(5, "Bilan", "racks2", "Le bilan.");
{
  const s = add("CONTENU", "Le projet en chiffres", "Chiffres au 27 novembre 2026. [CLIC] 21 modules métier. [CLIC] Plus de 2 100 tests automatisés : 1 551 pour le serveur, 423 pour l'interface, 197 pour l'agent. [CLIC] 90,7 % des lignes du serveur couvertes, mesure faite avant l'ajout de l'EDR. [CLIC] 58 décisions d'architecture écrites.");
  const n = [["21", "modules métier"], ["2 171", "tests automatisés"], ["90,7 %", "lignes couvertes"], ["58", "décisions écrites"]];
  for (let i = 0; i < 4; i++) {
    const x = 0.55 + i * 3.1;
    await step(s, i + 1, "zoom", () => {
      box(ctx, s, x, 2.0, 2.9, 3.5);
      text(s, n[i][0], x, 2.55, 2.9, 1.4, { fontSize: 52, bold: true, color: C.accent1, align: "center", valign: "middle", fontFace: "+mj-lt" });
      text(s, n[i][1], x + 0.1, 4.3, 2.7, 0.6, { fontSize: 20, color: C.text1, align: "center" });
    });
  }
}
{
  const s = add("SOMBRE", "Démonstration", "Démonstration en direct. [CLIC] Se connecter. [CLIC] Couper un équipement. [CLIC] Observer l'alerte racine. [CLIC] La prendre en charge. [CLIC] Rétablir et montrer le rapport. Prévoir une vidéo de secours.");
  await pillars(s, [["LogIn", "Se connecter"], ["Unplug", "Couper"], ["Target", "Observer"], ["Hand", "Traiter"], ["CircleCheck", "Rétablir"]], 2.6, { dark: true });
}
{
  const s = add("TEINTE", "Les limites", "Ce qui n'est pas encore validé. [CLIC] Aucun essai sur le réseau réel de l'EPT, faute d'autorisation écrite. [CLIC] Le connecteur Proxmox a été testé contre un faux serveur. [CLIC] Le modèle de risque n'a vu que des pannes simulées. [CLIC] La politique de sécurité de contenu reste à ajouter.");
  await pillars(s, [["Network", "Réseau réel non testé"], ["Server", "Proxmox simulé"], ["FlaskConical", "Pannes simulées"], ["ShieldAlert", "CSP à ajouter"]], 2.4);
}
{
  const s = add("CONTENU", "Les perspectives", "La suite. [CLIC] Valider avec le CRI sur un échantillon réel. [CLIC] Ajouter d'autres hyperviseurs. [CLIC] La haute disponibilité. [CLIC] Un assistant local qui propose sans jamais agir seul.");
  await pillars(s, [["ClipboardCheck", "Valider avec le CRI"], ["Server", "Autres hyperviseurs"], ["Copy", "Haute disponibilité"], ["Sparkles", "Assistant local"]], 2.4);
}
{
  const s = add("PLEIN", null, "Revenons à lundi : le CRI est désormais prévenu avant les utilisateurs. Merci de votre attention, nous sommes prêts pour vos questions.");
  pushed.add(count);
  s.background = { path: await photo("fibre", 13.333, 7.5, { from: 0.92, to: 0.15 }) };
  s.addText("Merci", { placeholder: "title" });
  await step(s, 1, "up", () => text(s, "Vos questions ?", 0.55, 4.3, 9, 0.8, { fontSize: 36, color: C.accent2, fontFace: "+mj-lt" }));
}
{
  const s = add("CONTENU", "Crédits photographiques", "Photos sous licence libre, issues de Wikimedia Commons.");
  const cr = L.credits();
  const rows = [["Photo (Wikimedia Commons)", "Auteur", "Licence"], ...[...photos].map((k) => [cr[k].title, (cr[k].author || "Non précisé").slice(0, 60), cr[k].license])];
  L.table(ctx, s, rows, 0.55, 1.3, 12.23, [6.6, 3.8, 1.83], { fontSize: 11, rowH: 0.4 });
  text(s, "Photos recadrées et assombries, à titre d'illustration : elles ne montrent pas les installations de l'EPT.", 0.55, 6.5, 12.2, 0.35, { fontSize: 12, color: C.accent6 });
}

const file = resolve(L.ROOT, "deliverables/Trans-DIC1-soutenance-finale.pptx");
await pres.writeFile({ fileName: file, compression: true });
const { applyTheme } = L.req(join(L.ROOT, ".claude/skills/pptx/scripts/apply_theme.js"));
await applyTheme(file, L.THEME);
const animated = await animate(file, pushed);
console.log(file, `${count} diapositives, ${animated} objets animés`);
