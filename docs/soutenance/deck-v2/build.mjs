// Construit deliverables/Trans-DIC1-soutenance-complete.pptx.
// Usage : DECK_NODE_MODULES=<dossier avec pptxgenjs, sharp, react, react-dom, react-icons> node build.mjs
import { join, resolve } from "node:path";
import { existsSync } from "node:fs";
import * as L from "./lib.mjs";
import { GROUPS } from "./features.mjs";
const { SRC, text, box, hex, points, flow, built, sequence, node, arrow, table, fit, screen, backdrop, classes, halves } = L;

const ctx = await L.createDeck();
const { pres, C } = ctx;
let section = "";
const sec = (title) => { section = title; pres.addSection({ title }); };
function slide(title, master = "CONTENU", notes = "") {
  const s = pres.addSlide({ masterName: master, sectionTitle: section });
  if (title) s.addText(title, { placeholder: "title" });
  if (notes) s.addNotes(notes);
  return s;
}
const shotPath = ([kind, n]) => SRC[kind](n);

async function divider(num, title, sub, photo) {
  const s = pres.addSlide({ masterName: "PLEIN", sectionTitle: section });
  s.background = { path: await backdrop(photo, 13.333, 7.5) };
  await hex(ctx, s, 0.55, 1.35, 1.35, null, "accent2");
  text(s, String(num), 0.55, 1.35, 1.35, 1.35, { fontSize: 40, bold: true, color: C.text2, align: "center", valign: "middle", fontFace: "+mj-lt" });
  s.addText(title, { placeholder: "title" });
  text(s, sub, 0.55, 4.8, 8, 1, { fontSize: 18, color: C.background2 });
  s.addNotes(`${title}. ${sub}`);
}

// ───────────────────────── Ouverture
sec("Ouverture");
{
  const s = pres.addSlide({ masterName: "COUVERTURE", sectionTitle: section });
  s.background = { path: await backdrop("racks1", 13.333, 7.5, { from: 0.97, to: 0.2 }) };
  await hex(ctx, s, 0.55, 0.65, 0.8, "RadioTower", "accent1");
  text(s, "École Polytechnique de Thiès\nCentre de Ressources Informatiques", 1.55, 0.7, 6, 0.75, { fontSize: 16, color: C.background1, valign: "middle" });
  s.addText("Trans-DIC1", { placeholder: "title" });
  text(s, "La plateforme de supervision du réseau et des serveurs de l'EPT", 0.55, 3.35, 8.2, 1.2, { fontSize: 28, color: C.background1, fontFace: "+mj-lt" });
  text(s, "Boubacar Sidibe et Khadija Dieng", 0.55, 5.45, 8, 0.45, { fontSize: 22, bold: true, color: C.accent2 });
  text(s, "Soutenance de projet DIC1, année 2026", 0.55, 5.95, 8, 0.4, { fontSize: 16, color: C.background2 });
  s.addNotes("Bonjour. Nous présentons Trans-DIC1, la plateforme de supervision des infrastructures réseau et serveurs de l'École Polytechnique de Thiès.");
}
{
  const s = slide("Plan de la présentation", "SOMBRE", "Cinq temps : pourquoi, comment nous l'avons conçu, ce que fait l'application, avec quelles technologies, puis le bilan.");
  await fit(s, await backdrop("switch2", 5, 5.5, { from: 0.35, to: 0.1 }), 7.8, 1.35, 5, 5.5, "Câbles réseau branchés sur un commutateur");
  const plan = [["Problématique", "Pourquoi ce projet"], ["Conception", "Les diagrammes"], ["Fonctionnalités", "Ce que fait l'application, et comment"], ["Technologies", "Les outils utilisés"], ["Bilan", "Qualité, limites et perspectives"]];
  for (let i = 0; i < plan.length; i++) {
    const y = 1.4 + i * 1.1;
    await hex(ctx, s, 0.55, y, 0.85, null, i % 2 ? "accent1" : "accent2");
    text(s, String(i + 1), 0.55, y, 0.85, 0.85, { fontSize: 22, bold: true, color: C.background1, align: "center", valign: "middle" });
    text(s, plan[i][0], 1.65, y + 0.03, 5.5, 0.45, { fontSize: 24, bold: true, color: C.background1, fontFace: "+mj-lt" });
    text(s, plan[i][1], 1.65, y + 0.5, 5.5, 0.35, { fontSize: 15, color: C.background2 });
  }
}

// ───────────────────────── 1. Problématique
sec("Problématique");
await divider(1, "Problématique", "Pourquoi le CRI a besoin d'une plateforme de supervision", "closet");
{
  const s = slide("Le contexte : l'EPT et son CRI", "CONTENU", "L'École Polytechnique de Thiès s'appuie sur son réseau pour l'enseignement et l'administration. Le CRI, petite équipe, en est responsable.");
  await fit(s, SRC.photo("ept2"), 6.55, 1.35, 6.25, 4.9, "Vue aérienne ancienne de l'École Polytechnique de Thiès", true);
  text(s, "École Polytechnique de Thiès, vue aérienne (photo d'archive, Wikimedia Commons)", 6.55, 6.35, 6.25, 0.3, { fontSize: 10.5, color: C.accent6, align: "center" });
  await points(ctx, s, [["School", "Un campus, plusieurs bâtiments", "Salles, laboratoires, salle serveurs : des équipements dispersés."], ["Network", "Un réseau devenu indispensable", "Messagerie, intranet, Wi-Fi, serveurs pédagogiques."], ["Users", "Une petite équipe", "Le Centre de Ressources Informatiques fait tourner l'ensemble."], ["Server", "Des moyens mesurés", "Un seul serveur de supervision : la solution doit rester simple."]], 0.55, 1.5, 5.5, 1.25);
}
{
  const s = slide("Aujourd'hui, la panne est signalée par ses victimes", "CONTENU", "Scénario type : le CRI apprend la panne par un appel, puis cherche la cause à tâtons.");
  await fit(s, await backdrop("closet", 5.6, 4.0, { from: 0.1, to: 0.05 }), 0.55, 1.35, 5.6, 4.0, "Baie réseau aux nombreux câbles emmêlés");
  text(s, "Scénario type d'un lundi matin", 6.6, 1.35, 6, 0.4, { fontSize: 18, bold: true, color: C.accent1 });
  [["8 h 00", "Le routeur central tombe", "accent3"], ["8 h 20", "Un enseignant appelle le CRI", "accent2"], ["8 h 35", "On teste les équipements un par un", "accent2"], ["9 h 10", "La cause est enfin trouvée", "accent4"]].forEach(([h, t, c], i) => {
    const y = 1.95 + i * 0.86;
    node(ctx, s, 6.6, y, 1.35, 0.66, h, null, c);
    text(s, t, 8.2, y, 4.6, 0.66, { fontSize: 18, color: C.text1, valign: "middle" });
  });
  [["70 minutes", "entre la panne et sa cause"], ["0 écran", "pour voir l'état du réseau"], ["0 historique", "pour justifier un achat"]].forEach(([a, b], i) => {
    const x = 0.55 + i * 4.16;
    box(ctx, s, x, 5.6, 3.9, 1.2);
    text(s, a, x + 0.2, 5.65, 3.5, 0.62, { fontSize: 32, bold: true, color: C.accent3, align: "center", fontFace: "+mj-lt" });
    text(s, b, x + 0.2, 6.3, 3.5, 0.4, { fontSize: 14, color: C.text1, align: "center" });
  });
}
{
  const s = slide("La problématique", "SOMBRE", "Notre question : comment rendre le CRI proactif, avec peu de fausses alertes, à deux développeurs et sur un seul serveur ?");
  text(s, "Comment permettre au CRI de voir les pannes avant les utilisateurs, avec peu de fausses alertes, à deux développeurs et sur un seul serveur ?", 0.55, 1.35, 12.2, 1.5, { fontSize: 28, color: C.accent2, fontFace: "+mj-lt" });
  const q = [["Boxes", "Qu'avons-nous ?", "Inventaire des sites, équipements, services et dépendances."], ["Activity", "Est-ce que ça marche ?", "Mesures et événements relevés en continu."], ["BellRing", "Qui doit le savoir ?", "Alertes regroupées, bonne personne, bon canal."], ["SearchCheck", "Pourquoi, et que faire ?", "Diagnostic, cause racine, actions et rapports."]];
  for (let i = 0; i < 4; i++) {
    const x = 0.55 + i * 3.1;
    box(ctx, s, x, 3.2, 2.9, 3.5, "text1");
    await hex(ctx, s, x + 0.25, 3.45, 0.9, q[i][0]);
    text(s, q[i][1], x + 0.25, 4.55, 2.45, 0.85, { fontSize: 19, bold: true, color: C.background1 });
    text(s, q[i][2], x + 0.25, 5.45, 2.45, 1.1, { fontSize: 14, color: C.background2 });
  }
}
{
  const s = slide("Des objectifs mesurables", "TEINTE", "Quatre objectifs chiffrés traduisent la problématique.");
  const o = [["Moins de 5 min", "pour détecter une panne et prévenir"], ["10 min", "avant de prévenir les administrateurs si une alerte critique n'est pas prise en charge"], ["4 h au plus", "pour remettre la plateforme en service après un incident grave"], ["80 %", "de couverture de tests au minimum, sinon la construction échoue"]];
  o.forEach(([a, b], i) => {
    const x = 0.55 + (i % 2) * 6.22, y = 1.45 + Math.floor(i / 2) * 2.7;
    box(ctx, s, x, y, 6.0, 2.45, "background1");
    text(s, a, x + 0.35, y + 0.3, 5.3, 0.95, { fontSize: 48, bold: true, color: C.accent1, fontFace: "+mj-lt" });
    text(s, b, x + 0.35, y + 1.4, 5.3, 0.85, { fontSize: 17, color: C.text1 });
  });
}
{
  const s = slide("Les outils existants, et notre choix", "CONTENU", "Nous avons comparé les références libres. Zabbix reste la référence pour les très grands parcs ; nous développons ce qui compte pour le CRI et réutilisons l'éprouvé.");
  const y = "✓", p = "◐", n = "✗";
  table(ctx, s, [["Besoin du CRI", "Zabbix", "LibreNMS", "Prometheus + Grafana", "Uptime Kuma", "Trans-DIC1"], ["Agent et SNMP", y, p, p, n, y], ["Sondes ping, HTTP, TLS", y, y, p, y, y], ["Prise en charge, escalade, audit", p, p, n, n, y], ["Alerte racine par la topologie", p, y, n, n, y], ["Détection d'anomalies", p, n, p, n, y], ["Disponibilité par site hors maintenances", y, p, n, p, y], ["Périmètre d'accès par site", y, y, p, p, y], ["Interface pensée en français", p, p, p, p, y], ["Très grands parcs", y, y, y, n, p]], 0.55, 1.35, 12.23, [4.18, 1.5, 1.5, 2.05, 1.5, 1.5], { fontSize: 15, rowH: 0.44, align: "center" });
  text(s, "✓ présent    ◐ partiel    ✗ absent. Source : benchmark du projet, novembre 2026.", 0.55, 5.9, 12, 0.3, { fontSize: 12, color: C.accent6 });
  text(s, "Développer le métier du CRI, réutiliser les briques éprouvées : SNMP, PostgreSQL, Spring Security.", 0.55, 6.35, 12.2, 0.45, { fontSize: 18, bold: true, color: C.accent1 });
}
{
  const s = slide("Notre démarche", "CONTENU", "Développement itératif, chaque décision d'architecture écrite, qualité vérifiée automatiquement.");
  flow(ctx, s, [["Socle", "Dépôt, conteneurs, intégration continue."], ["Accès et inventaire", "Authentification, sites, équipements."], ["Collecte", "Agent, SNMP, sondes."], ["Alertes", "Règles, notifications, incidents."], ["Exploitation", "Topologie, rapports, déploiement."], ["Évolutions CRI", "Diagnostic, astreinte, sécurité, EDR."]], 1.5, 2.6);
  await built(ctx, s, [["GitBranch", "Une décision, un document", ["58 décisions d'architecture écrites (ADR)", "Options écartées et limites consignées"]], ["TestTube", "Qualité à chaque commit", ["Format, analyse statique, messages normalisés", "Tests et contrat d'API à la construction"]], ["UsersRound", "Travail à deux", ["Branches et revues sur GitHub", "Backlog suivi par tickets"]]], 4.55, 2.2);
}

// ───────────────────────── 2. Conception
sec("Conception");
await divider(2, "Conception", "Acteurs, cas d'utilisation, architecture, classes, séquences et données", "pcb");
{
  const s = slide("Les acteurs et le système", "CONTENU", "Trois profils humains, des agents qui poussent leurs mesures, des équipements interrogés, des canaux de notification.");
  node(ctx, s, 5.0, 3.05, 3.35, 1.7, "Trans-DIC1", "Collecter, détecter, prévenir, rendre compte", "accent1");
  [["Lecteur", "consulte", 1.5], ["Opérateur NOC", "traite les alertes", 3.45], ["Administrateur", "configure", 5.4]].forEach(([a, b, y]) => {
    node(ctx, s, 0.55, y, 2.5, 0.95, a, null, "text2");
    arrow(ctx, s, 3.05, y + 0.47, 5.0, 3.9, b, 3.05, y + (y < 3 ? 0.1 : y > 4 ? 0.55 : 0.1), 1.8);
  });
  [["Agents (serveurs)", "poussent les mesures", 1.35], ["Équipements réseau", "SNMP, syslog, flux", 2.75], ["Services distants", "sondes", 4.15], ["Canaux et annuaire", "e-mail, Telegram, LDAP", 5.55]].forEach(([a, b, y]) => {
    node(ctx, s, 10.28, y, 2.5, 0.95, a, b);
    arrow(ctx, s, 10.28, y + 0.47, 8.35, 3.9);
  });
}
{
  const s = slide("Cas d'utilisation : vue globale", "CONTENU", "L'opérateur NOC hérite du lecteur ; l'administrateur hérite de l'opérateur.");
  const actors = [["Lecteur", 1.45, ["Accéder à son compte", "Consulter la supervision", "Consulter les rapports"]], ["Opérateur NOC", 3.35, ["Traiter les alertes", "Gérer les maintenances", "Corriger et diagnostiquer"]], ["Administrateur", 5.25, ["Gérer inventaire et collecte", "Gérer comptes et périmètres", "Configurer règles et astreinte"]]];
  for (const [name, y, cases] of actors) {
    await hex(ctx, s, 0.75, y + 0.1, 0.9, "UserRound", "text2");
    text(s, name, 1.8, y + 0.28, 2, 0.5, { fontSize: 17, bold: true, color: C.text1, valign: "middle" });
    arrow(ctx, s, 3.75, y + 0.55, 4.35, y + 0.55);
    cases.forEach((c, k) => s.addText(c, { shape: pres.ShapeType.ellipse, x: 4.45 + k * 2.8, y, w: 2.65, h: 1.1, fill: { color: C.background2 }, line: { color: C.accent1, width: 1.25 }, fontSize: 14, color: C.text1, align: "center", valign: "middle", margin: 2 }));
  }
  for (const y of [3.4, 5.3]) { arrow(ctx, s, 1.2, y, 1.2, y - 0.8); text(s, "hérite", 1.32, y - 0.55, 0.9, 0.25, { fontSize: 11.5, color: C.accent6 }); }
}
async function useCases(title, actor, cases, notes) {
  const s = slide(title, "CONTENU", notes);
  await hex(ctx, s, 0.75, 3.0, 1.5, "UserRound", "text2");
  text(s, actor, 0.45, 4.6, 2.1, 0.8, { fontSize: 18, bold: true, align: "center", color: C.text1 });
  box(ctx, s, 3.7, 1.3, 9.08, 5.55);
  const rows = Math.ceil(cases.length / 2);
  cases.forEach((c, i) => {
    const col = Math.floor(i / rows), r = i % rows, h = 5.2 / rows;
    const x = 4.0 + col * 4.35, y = 1.48 + r * h;
    s.addText(c, { shape: pres.ShapeType.ellipse, x, y, w: 4.1, h: h - 0.14, fill: { color: C.background1 }, line: { color: C.accent1, width: 1.25 }, fontSize: 13.5, color: C.text1, align: "center", valign: "middle", margin: 2 });
    arrow(ctx, s, 2.35, 3.7, 3.7, 3.7);
  });
}
await useCases("Cas d'utilisation : supervision", "Opérateur NOC", ["Consulter le tableau de bord", "Consulter un équipement et son historique", "Prendre en charge une alerte", "Assigner et commenter", "Résoudre une alerte", "Planifier une maintenance", "Analyser un diagnostic", "Confirmer une cause", "Approuver une action corrective", "Produire un rapport"], "Les cas d'utilisation du quotidien au NOC.");
await useCases("Cas d'utilisation : administration", "Administrateur", ["Gérer sites et équipements", "Configurer la collecte et les agents", "Lancer une découverte", "Définir les règles d'alerte", "Organiser l'astreinte", "Créer comptes et rôles", "Attribuer les périmètres", "Gérer les jetons d'API", "Publier une page de statut", "Consulter l'audit"], "Les cas d'utilisation de configuration et de gouvernance.");
{
  const s = slide("Architecture : les conteneurs", "CONTENU", "Un seul point d'entrée, Nginx en HTTPS. Le serveur Spring porte la logique métier ; PostgreSQL stocke tout.");
  box(ctx, s, 3.35, 1.3, 7.1, 5.55);
  text(s, "Serveur de supervision du CRI", 3.55, 1.42, 4, 0.3, { fontSize: 13, color: C.accent6 });
  node(ctx, s, 3.7, 3.0, 2.0, 1.2, "Proxy Nginx", "TLS, seul point d'entrée", "text2");
  node(ctx, s, 3.7, 1.9, 2.0, 0.75, "Interface React", "fichiers statiques");
  node(ctx, s, 6.9, 3.0, 3.2, 1.2, "Serveur Spring Boot", "Java 21 : API REST, collecte, alertes", "accent1");
  node(ctx, s, 6.9, 5.35, 1.55, 1.1, "PostgreSQL 16", "données");
  node(ctx, s, 8.55, 5.35, 1.55, 1.1, "Sauvegarde", "chiffrée");
  node(ctx, s, 3.7, 5.35, 2.65, 1.1, "Observabilité", "Prometheus, Grafana, Jaeger");
  node(ctx, s, 0.55, 2.0, 2.0, 0.9, "Navigateur", "personnel EPT");
  node(ctx, s, 0.55, 4.4, 2.0, 0.9, "Agents", "Linux, Windows");
  node(ctx, s, 11.0, 1.9, 1.8, 1.0, "Équipements", "SNMP, flux");
  node(ctx, s, 11.0, 3.15, 1.8, 0.9, "Services", "sondes");
  node(ctx, s, 11.0, 4.35, 1.8, 1.0, "Canaux", "SMTP, Telegram, Teams");
  arrow(ctx, s, 2.55, 2.45, 3.7, 3.35, "HTTPS, SSE", 2.45, 3.05, 1.15);
  arrow(ctx, s, 2.55, 4.85, 3.7, 3.95, "HTTPS", 2.55, 4.05, 0.8);
  arrow(ctx, s, 4.7, 3.0, 4.7, 2.65);
  arrow(ctx, s, 5.7, 3.6, 6.9, 3.6, "/api", 5.75, 3.3, 1.1);
  arrow(ctx, s, 7.65, 4.2, 7.65, 5.35, "JDBC", 7.7, 4.65, 0.8);
  arrow(ctx, s, 9.35, 5.35, 8.0, 4.2);
  arrow(ctx, s, 6.35, 5.5, 6.95, 4.2);
  arrow(ctx, s, 10.1, 3.2, 11.0, 2.4); arrow(ctx, s, 10.1, 3.6, 11.0, 3.6); arrow(ctx, s, 10.1, 4.0, 11.0, 4.85);
}
{
  const s = slide("Un monolithe modulaire", "CONTENU", "Un seul programme, découpé en modules métier dont les dépendances sont vérifiées par ArchUnit.");
  const fam = [["Socle", ["security", "access", "audit", "common"], "text2"], ["Superviser", ["inventory", "collection", "monitoring", "events", "flow", "overview"], "accent1"], ["Réagir", ["alerting", "reporting", "oncall", "chatops", "remediation"], "accent5"], ["Comprendre", ["diagnostic", "impact", "postmortem", "risk"], "accent4"], ["Protéger et publier", ["threat", "statuspage"], "accent3"]];
  fam.forEach(([name, mods, c], i) => {
    const x = 0.55 + i * 2.47;
    text(s, name, x, 1.3, 2.3, 0.35, { fontSize: 15, bold: true, color: C.text1, align: "center" });
    mods.forEach((m, k) => node(ctx, s, x, 1.75 + k * 0.58, 2.3, 0.5, m, null, c));
  });
  await built(ctx, s, [["Blocks", "Pourquoi pas des microservices ?", ["Petite équipe, un seul serveur", "Moins de réseau, de pannes et d'exploitation"]], ["ShieldCheck", "Frontières tenues", ["42 règles ArchUnit", "Une frontière franchie fait échouer les tests"]], ["Waypoints", "Communication", ["Événements applicatifs", "Ports définis par le module demandeur"]]], 5.15, 1.7);
}
{
  const s = slide("Les couches d'un module", "TEINTE", "Chaque module suit la même organisation en couches.");
  [["controller", "Reçoit la requête, vérifie le rôle, valide les données", "AlertController"], ["dto", "Contrats échangés avec l'interface, jamais les entités", "AlertResponse"], ["service", "Règles métier : ouvrir une alerte, calculer un débit", "AlertEvaluationService"], ["domain", "Entités persistantes et leurs invariants", "Alert, Equipment"], ["repository", "Accès aux données (Spring Data JPA, JDBC)", "AlertRepository"]].forEach(([a, b, c], i) => {
    const y = 1.4 + i * 1.08;
    node(ctx, s, 0.55, y, 2.5, 0.88, a, null, i % 2 ? "text2" : "accent1");
    box(ctx, s, 3.2, y, 9.58, 0.88, "background1");
    text(s, b, 3.45, y, 6.2, 0.88, { fontSize: 16, color: C.text1, valign: "middle" });
    text(s, c, 9.8, y, 2.8, 0.88, { fontSize: 14, color: C.accent6, valign: "middle", align: "right" });
  });
}
{
  const s = slide("Modèle du domaine", "CONTENU", "Le cœur du métier. Le modèle complet figure en annexe.");
  classes(ctx, s, {
    site: [0.55, 1.4, 2.5, "Site", ["code, nom", "objectif SLA"]],
    eq: [5.35, 1.4, 2.6, "Equipement", ["code d'inventaire", "adresse, type", "statut"]],
    srv: [10.2, 1.4, 2.6, "ServiceSupervisé", ["type de sonde", "dépendances"]],
    met: [10.2, 3.3, 2.6, "Metric", ["clé, valeur", "qualité, date"]],
    rule: [0.55, 3.4, 2.5, "RegleAlerte", ["seuil, retour", "durée, sévérité"]],
    al: [5.35, 3.55, 2.6, "Alerte", ["type, sévérité", "état", "alerte racine"]],
    user: [0.55, 5.45, 2.5, "Utilisateur", ["rôle", "périmètre de sites"]],
    inc: [5.35, 5.7, 2.6, "Incident", ["sévérité", "date d'ouverture"]],
    not: [10.2, 5.35, 2.6, "Notification", ["canal", "état, tentatives"]],
  }, [["site", "eq", "regroupe"], ["eq", "srv", "héberge"], ["eq", "met", "produit"], ["eq", "al", "concerne"], ["rule", "al", "déclenche"], ["user", "al", "traite"], ["inc", "al", "regroupe"], ["al", "not", "annonce"]]);
}
{
  const s = slide("Classes : inventaire et collecte", "CONTENU", "Vue simplifiée de l'inventaire et de la collecte ; le diagramme complet est en annexe.");
  classes(ctx, s, {
    site: [0.55, 1.4, 2.7, "Site", ["code", "statut"]],
    eq: [5.3, 2.9, 2.75, "Equipment", ["inventoryCode", "managementAddress", "type, status", "monitoringEnabled"]],
    itf: [10.1, 1.4, 2.7, "EquipmentInterface", ["ifIndex, name", "speedBps"]],
    cfg: [0.55, 3.15, 2.7, "CollectionConfiguration", ["mode", "secretReference", "interval"]],
    ag: [0.55, 5.25, 2.7, "CollectionAgent", ["tokenHash", "lastCommunicationAt"]],
    met: [5.3, 5.45, 2.75, "Metric", ["key, value", "quality, collectedAt"]],
    mon: [10.1, 3.25, 2.7, "MonitoredService", ["type, intervalSeconds", "consecutiveFailures"]],
    hyp: [5.3, 1.25, 2.75, "HypervisorConnector", ["apiUrl", "secretReference"]],
    dep: [10.1, 5.35, 2.7, "ServiceDependency", ["service", "dépend de"]],
  }, [["site", "eq", "regroupe"], ["eq", "itf", "ports"], ["eq", "cfg", "collecte"], ["ag", "eq", "mesure"], ["eq", "met", "produit"], ["eq", "mon", "services"], ["hyp", "eq", "découvre"], ["dep", "mon", "relie"]]);
}
{
  const s = slide("Classes : alertes et réaction", "CONTENU", "Vue simplifiée ; le diagramme complet est en annexe.");
  classes(ctx, s, {
    rule: [0.55, 1.4, 2.7, "AlertRule", ["metricType, operator", "threshold, recovery", "confirmationDuration"]],
    al: [5.3, 2.75, 2.75, "Alert", ["type, state, severity", "triggeredAt, resolvedAt", "parentAlertId", "correlationReason"]],
    ev: [10.1, 1.4, 2.7, "AlertEvent", ["previousState, newState", "comment, occurredAt"]],
    pol: [0.55, 3.55, 2.7, "RemediationPolicy", ["actionName, mode", "verifyMinutes"]],
    job: [0.55, 5.4, 2.7, "RemediationJob", ["state", "exitCode"]],
    asg: [10.1, 3.25, 2.7, "AlertAssignment", ["assignedAt", "endedAt"]],
    not: [10.1, 5.25, 2.7, "Notification", ["channel, state", "dedupKey"]],
    inc: [5.3, 5.35, 2.75, "Incident", ["severity, state", "openedAt"]],
    mt: [5.3, 1.15, 2.75, "Maintenance", ["startAt, endAt"]],
  }, [["rule", "al", "ouvre"], ["al", "ev", "historique"], ["rule", "pol", "politique"], ["pol", "job", "exécute"], ["job", "al", "corrige"], ["al", "asg", "assignée"], ["al", "not", "notifie"], ["inc", "al", "regroupe"], ["mt", "al", "silence"]]);
}
{
  const s = slide("Classes : comptes, accès et astreinte", "CONTENU", "Vue simplifiée ; le diagramme complet est en annexe.");
  classes(ctx, s, {
    ses: [0.55, 1.4, 2.7, "UserSession", ["tokenHash, familyId", "expiresAt"]],
    u: [5.3, 2.85, 2.75, "AppUser", ["username, email", "passwordHash, role", "totpEnabled", "mustChangePassword"]],
    tok: [10.1, 1.4, 2.7, "ApiToken", ["tokenHash", "expiresAt"]],
    sa: [0.55, 3.35, 2.7, "SiteAccess", ["compte", "site autorisé"]],
    aud: [0.55, 5.35, 2.7, "AuditEntry", ["action, targetType", "detail, correlationId"]],
    pref: [10.1, 3.25, 2.7, "NotificationPreference", ["channel", "minimumSeverity"]],
    sh: [10.1, 5.35, 2.7, "OnCallShift", ["level", "startsAt, endsAt"]],
    sch: [5.3, 5.55, 2.75, "OnCallSchedule", ["name, timezone"]],
  }, [["ses", "u", "session de"], ["tok", "u", "jeton de"], ["sa", "u", "périmètre"], ["aud", "u", "auteur"], ["u", "pref", "préfère"], ["u", "sh", "de garde"], ["sch", "sh", "planifie"]]);
}
{
  const s = slide("Séquence : de la mesure à l'alerte", "CONTENU", "L'agent pousse ses mesures ; l'alerte ne s'ouvre que si le dépassement est confirmé.");
  sequence(ctx, s, ["Agent", "API", "Ingestion", "PostgreSQL", "Moteur d'alertes", "Notification"], [[0, 1, "mesures + jeton"], [1, 2, "transmettre"], [2, 2, "valider, noter la qualité"], [2, 3, "enregistrer"], [2, 4, "évaluer les règles"], [4, 3, "durée dépassée ?"], [3, 4, "historique", true], [4, 3, "créer l'alerte"], [4, 5, "AlertChangedEvent"]]);
}
{
  const s = slide("Séquence : de l'alerte à la personne d'astreinte", "CONTENU", "Corrélation, regroupement en incident, une seule notification, puis escalade et prise en charge.");
  sequence(ctx, s, ["Alertes", "Incidents", "Astreinte", "Outbox", "Personne de garde", "Écran NOC"], [[0, 1, "rattacher"], [1, 0, "alerte racine", true], [0, 2, "qui est de garde ?"], [2, 3, "notifier"], [3, 4, "message"], [0, 5, "signal SSE"], [2, 2, "délai dépassé : niveau 2"], [4, 0, "je prends en charge"], [0, 5, "état « en cours »"]]);
}
{
  const s = slide("Séquence : connexion et renouvellement", "CONTENU", "Jeton d'accès court en mémoire, cookie de renouvellement, détection de rejeu.");
  sequence(ctx, s, ["Navigateur", "API", "Sessions", "Audit"], [[0, 1, "identifiants (et code TOTP)"], [1, 2, "créer la session"], [1, 0, "jeton d'accès 15 min + cookie HttpOnly", true], [0, 1, "renouveler avec le cookie"], [1, 2, "jeton déjà remplacé ?"], [1, 2, "si oui : révoquer la famille"], [1, 3, "journaliser la réutilisation"], [1, 0, "sinon : nouveaux jetons", true]]);
}
{
  const s = slide("États d'une alerte", "CONTENU", "Ouverte, en cours, résolue, archivée, avec réouverture en cas de rechute.");
  node(ctx, s, 0.9, 3.0, 2.3, 1.0, "Ouverte", "OPEN", "accent3");
  node(ctx, s, 4.35, 1.5, 2.3, 1.0, "En cours", "IN_PROGRESS", "accent5");
  node(ctx, s, 7.8, 3.0, 2.3, 1.0, "Résolue", "RESOLVED", "accent4");
  node(ctx, s, 10.5, 3.0, 2.3, 1.0, "Archivée", "ARCHIVED", "text2");
  node(ctx, s, 5.5, 5.55, 2.3, 0.9, "Supprimée", "DELETED");
  arrow(ctx, s, 2.6, 3.0, 4.35, 2.05, "prise en charge", 1.9, 2.05, 1.8);
  arrow(ctx, s, 6.65, 2.05, 8.4, 3.0, "retour normal ou manuel", 7.35, 2.05, 2.5);
  arrow(ctx, s, 3.2, 3.35, 7.8, 3.35, "retour sous le seuil ou résolution manuelle", 3.45, 3.0, 4.1);
  arrow(ctx, s, 7.8, 3.75, 3.2, 3.75, "rechute avant archivage : réouverture", 3.45, 3.85, 4.1);
  arrow(ctx, s, 10.1, 3.5, 10.5, 3.5);
  text(s, "archiver", 9.9, 4.1, 0.9, 0.3, { fontSize: 11.5, align: "center", color: C.text1 });
  arrow(ctx, s, 2.05, 4.0, 5.5, 5.9, "suppression autorisée", 2.2, 5.2, 2.2);
  arrow(ctx, s, 8.9, 4.0, 7.8, 5.9, "suppression autorisée", 8.55, 5.0, 2.2);
}
{
  const s = slide("Les données", "CONTENU", "Modèle entité-association cible ; la table des mesures est partitionnée par mois.");
  classes(ctx, s, {
    si: [0.55, 1.4, 2.3, "sites", ["id (PK)", "code (unique)"]],
    eq: [3.55, 2.55, 2.3, "equipments", ["id (PK)", "site_id (FK)", "address, type"]],
    me: [6.4, 1.4, 2.3, "metric", ["equipment_id (FK)", "value, collected_at", "partition mensuelle"]],
    ru: [0.55, 4.2, 2.3, "alert_rules", ["id (PK)", "threshold"]],
    al: [3.55, 5.2, 2.3, "alerts", ["equipment_id (FK)", "rule_id (FK)", "status, severity"]],
    no: [6.4, 4.2, 2.3, "notification", ["alert_id (FK)", "delivery_status"]],
  }, [["si", "eq"], ["eq", "me"], ["eq", "al"], ["ru", "al"], ["al", "no"]]);
  await points(ctx, s, [["Database", "60 entités", "PostgreSQL 16, schéma versionné par 65 migrations Flyway."], ["CalendarRange", "Mesures partitionnées", "Une partition par mois, purge instantanée."], ["Fingerprint", "Intégrité en base", "Index uniques partiels contre les doublons simultanés."], ["Radio", "LISTEN / NOTIFY", "Relais temps réel entre instances."]], 9.0, 1.5, 3.8, 1.3);
}
{
  const s = slide("Déploiement", "CONTENU", "Docker Compose en production, chart Helm pour Kubernetes, agents déployés par Ansible.");
  await fit(s, SRC.diag("130-18"), 0.4, 1.25, 7.6, 5.6, "Diagramme de déploiement");
  await points(ctx, s, [["Container", "Docker Compose", "Conteneurs sans privilège, en lecture seule quand c'est possible."], ["Ship", "Kubernetes", "Chart Helm fourni."], ["Undo2", "Retour arrière", "Test de fumée puis retour automatique à la version précédente."], ["Rocket", "Parc d'agents", "Ansible par vagues, cloud-init."]], 8.35, 1.5, 4.45, 1.3);
}

// ───────────────────────── 3. Fonctionnalités
sec("Fonctionnalités");
await divider(3, "Fonctionnalités", "Pour chacune : ce qu'elle permet, comment elle marche, comment elle est réalisée", "noc2");
{
  const s = slide("Les fonctionnalités en un coup d'œil", "SOMBRE", "Huit familles, que nous parcourons dans l'ordre de vie d'une information.");
  const ic = ["KeyRound", "Boxes", "Activity", "LayoutDashboard", "BellRing", "Send", "ChartColumn", "ShieldCheck"];
  for (let i = 0; i < GROUPS.length; i++) {
    const x = 0.55 + (i % 4) * 3.1, y = 1.4 + Math.floor(i / 4) * 2.8;
    box(ctx, s, x, y, 2.9, 2.6, "text1");
    await hex(ctx, s, x + 0.2, y + 0.2, 0.75, ic[i]);
    text(s, GROUPS[i].name, x + 0.2, y + 1.05, 2.55, 0.6, { fontSize: 16, bold: true, color: C.background1 });
    text(s, GROUPS[i].features.map((f) => f.t).join("\n"), x + 0.2, y + 1.68, 2.6, 0.9, { fontSize: 10.5, color: C.background2 });
  }
}
for (const g of GROUPS) {
  sec(g.name);
  {
    const s = pres.addSlide({ masterName: "PLEIN", sectionTitle: section });
    s.background = { path: await backdrop(g.photo, 13.333, 7.5) };
    s.addText(g.name, { placeholder: "title", y: 2.5 });
    for (let i = 0; i < g.features.length; i++) {
      await hex(ctx, s, 0.55, 4.25 + i * 0.5, 0.32, null, "accent2");
      text(s, g.features[i].t, 1.05, 4.25 + i * 0.5, 7, 0.32, { fontSize: 17, color: C.background1, valign: "middle" });
    }
    s.addNotes(`Famille : ${g.name}.`);
  }
  for (const f of g.features) {
    const notes = [...(f.use ?? []).map((u) => `${u[1]} : ${u[2]}`), ...(f.steps ?? []).map((st, i) => `Étape ${i + 1}, ${st[0]} : ${st[1]}`), ...(f.made ?? []).map((m) => `${m[1]} : ${m[2].join(" ; ")}.`)].join("\n");
    if (f.table) {
      const s = slide(f.t, "CONTENU", f.note);
      table(ctx, s, f.table, 0.55, 1.3, 12.23, [3.2, 5.2, 3.83], { fontSize: 14, rowH: 0.46 });
      text(s, f.note, 0.55, 6.2, 12.2, 0.6, { fontSize: 17, bold: true, color: C.accent1 });
      continue;
    }
    if (f.shot && f.use?.length) {
      const s = slide(f.t, "TEINTE", notes);
      if (f.wide) {
        await screen(ctx, s, shotPath(f.shot), 0.55, 1.2, 12.23, 4.55, `Capture : ${f.t}`);
        for (let i = 0; i < f.use.length; i++) await points(ctx, s, [f.use[i]], 0.55 + i * 4.15, 5.95, 3.95, 0.95);
      } else {
        await screen(ctx, s, shotPath(f.shot), 0.45, 1.3, 8.55, 5.55, `Capture : ${f.t}`);
        await points(ctx, s, f.use, 9.2, 1.55, 3.65, 1.75);
      }
    }
    if (!f.shot && f.photo) {
      const s = slide(f.t, "TEINTE", notes);
      await fit(s, await backdrop(f.photo, 7.4, 5.4, { from: 0.15, to: 0.05 }), 0.55, 1.35, 7.4, 5.4, `Illustration : ${f.t}`, true);
      await points(ctx, s, f.use, 8.35, 1.65, 4.45, 1.7);
    }
    if (f.steps) {
      const s = slide(f.use?.length ? `${f.t} : fonctionnement` : f.t, "CONTENU", notes);
      flow(ctx, s, f.steps, 1.45, 2.65);
      text(s, "Comment c'est réalisé", 0.55, 4.25, 8, 0.4, { fontSize: 19, bold: true, color: C.accent1, fontFace: "+mj-lt" });
      await built(ctx, s, f.made, 4.75, 2.1);
    }
  }
}

// ───────────────────────── 4. Technologies
sec("Technologies");
await divider(4, "Technologies", "Les outils utilisés, et le rôle de chacun", "fibre");
async function tech(title, items, notes) {
  const s = slide(title, "TEINTE", notes);
  const rows = Math.ceil(items.length / 2), h = Math.min(1.38, 5.5 / rows);
  for (let i = 0; i < items.length; i++) {
    const [logo, ico, name, role] = items[i];
    const x = 0.55 + (i % 2) * 6.22, y = 1.35 + Math.floor(i / 2) * h;
    box(ctx, s, x, y, 6.0, h - 0.16, "background1");
    if (logo && existsSync(SRC.logo(logo))) await fit(s, SRC.logo(logo), x + 0.22, y + (h - 0.16 - 0.66) / 2, 0.66, 0.66, `Logo ${name}`);
    else await hex(ctx, s, x + 0.2, y + (h - 0.16 - 0.7) / 2, 0.7, ico);
    text(s, name, x + 1.1, y + 0.1, 4.75, 0.34, { fontSize: 17, bold: true, color: C.text1 });
    text(s, role, x + 1.1, y + 0.46, 4.75, h - 0.68, { fontSize: 13, color: C.accent6 });
  }
}
await tech("Le serveur", [["openjdk", "", "Java 21", "Langage du serveur, version à support long."], ["springboot", "", "Spring Boot 4.1", "API REST, injection de dépendances, tâches planifiées."], ["springsecurity", "", "Spring Security", "Quatre chaînes de sécurité, rôles par point d'entrée."], ["hibernate", "", "Spring Data JPA et Hibernate", "60 entités ; JdbcTemplate pour les requêtes massives."], [null, "Router", "SNMP4J 3.13", "Collecte, découverte et réception des traps SNMP."], ["swagger", "", "OpenAPI (springdoc)", "Contrat d'API versionné, types de l'interface générés."], [null, "FileText", "OpenPDF et Spring Mail", "Rapports PDF et envoi d'e-mails."], ["apachemaven", "", "Maven", "Compilation, tests, couverture, format."]], "Côté serveur.");
await tech("Les données", [["postgresql", "", "PostgreSQL 16", "Toutes les données : inventaire, mesures, alertes, audit."], ["flyway", "", "Flyway", "65 migrations appliquées au démarrage."], [null, "CalendarRange", "Partitionnement natif", "Un mois de mesures par partition."], [null, "Radio", "LISTEN / NOTIFY", "Messagerie intégrée pour le temps réel."], [null, "GitFork", "Requêtes récursives", "Parcours de la topologie en SQL."], [null, "Fingerprint", "Index partiels", "Unicité garantie même sous concurrence."]], "La base de données fait une partie du travail.");
await tech("L'interface web", [["react", "", "React 19", "Une soixantaine d'écrans et de panneaux."], ["vite", "", "Vite 8", "Développement instantané, construction optimisée."], ["tailwindcss", "", "Tailwind CSS 4", "Mise en page et thème."], [null, "ChartLine", "Recharts 3", "Courbes d'historique et graphiques."], [null, "Route", "React Router 7 et Axios", "Navigation protégée et appels à l'API."], [null, "Radio", "EventSource (SSE)", "Mise à jour sans recharger la page."]], "Côté navigateur.");
await tech("L'agent", [["python", "", "Python 3.8 et plus", "Bibliothèque standard seulement, aucune dépendance."], [null, "Terminal", "/proc et API Win32", "Mesures sous Linux et Windows (ctypes)."], [null, "Lock", "ssl, hashlib, hmac", "HTTPS vérifié et empreinte de la machine."], [null, "Cog", "systemd et tâches planifiées", "Démarrage avec la machine, compte durci."]], "L'agent installé sur les serveurs.");
await tech("Déploiement et exploitation", [["docker", "", "Docker et Compose", "Environnement de production décrit en fichiers."], ["nginx", "", "Nginx 1.27", "TLS, en-têtes de sécurité, proxy inverse."], ["kubernetes", "", "Kubernetes et Helm", "Chart de déploiement."], [null, "Rocket", "Ansible et cloud-init", "Installation des agents sur tout un parc."], ["prometheus", "", "Prometheus 3.5 et Alertmanager", "Surveillance de la plateforme elle-même."], ["grafana", "", "Grafana 12.1", "Tableaux d'exploitation."], [null, "Waypoints", "OpenTelemetry et Jaeger", "Traces d'une requête jusqu'à la base."], ["openid", "", "OpenID Connect", "Connexion unique avec le compte de l'école."]], "Mettre en production et exploiter.");
await tech("Qualité et collaboration", [["junit5", "", "JUnit 5 et Mockito", "Tests du serveur sur un vrai PostgreSQL embarqué."], ["vitest", "", "Vitest et Testing Library", "Tests des écrans, du point de vue de l'utilisateur."], [null, "MousePointerClick", "Playwright", "Parcours de bout en bout."], [null, "ShieldCheck", "ArchUnit et JaCoCo", "Architecture et couverture imposées."], [null, "ScanSearch", "Trivy, gitleaks, Dependabot", "Images, secrets et dépendances analysés."], ["github", "", "Git et GitHub", "Historique, revues et tickets."]], "Les garde-fous de qualité.");

// ───────────────────────── 5. Bilan
sec("Bilan");
await divider(5, "Bilan", "Qualité, sécurité, limites et perspectives", "racks2");
{
  const s = slide("Le projet en chiffres", "CONTENU", "Chiffres du rapport complet, état du 27 novembre 2026. La couverture a été mesurée avant l'ajout de l'EDR.");
  [["21", "modules métier du serveur"], ["60", "entités persistantes"], ["65", "migrations de base"], ["58", "décisions d'architecture"], ["1 551", "tests du serveur"], ["423", "tests de l'interface"], ["197", "tests de l'agent"], ["42", "règles d'architecture"]].forEach(([a, b], i) => {
    const x = 0.55 + (i % 4) * 3.1, y = 1.4 + Math.floor(i / 4) * 2.0;
    box(ctx, s, x, y, 2.9, 1.8);
    text(s, a, x, y + 0.2, 2.9, 0.85, { fontSize: 48, bold: true, color: C.accent1, align: "center", fontFace: "+mj-lt" });
    text(s, b, x + 0.1, y + 1.15, 2.7, 0.4, { fontSize: 14, color: C.text1, align: "center" });
  });
  text(s, "Couverture du serveur : 90,7 % des lignes et 75,4 % des branches, pour des seuils imposés de 80 % et 60 % (mesure faite avant l'ajout de l'EDR).", 0.55, 5.75, 12.2, 0.8, { fontSize: 17, color: C.text1 });
}
{
  const s = slide("La sécurité, couche par couche", "CONTENU", "La plateforme voit tout le réseau : sa sécurité est traitée comme une fonction.");
  await points(ctx, s, [["Globe", "Exposition", "Nginx est le seul point d'entrée, en HTTPS ; les sondes refusent les cibles sensibles."], ["KeyRound", "Identité", "BCrypt, jetons courts, double authentification, LDAP et OIDC, verrouillage."], ["UserCheck", "Droits", "Trois rôles et un périmètre par site, vérifiés à chaque requête."], ["Bot", "Machines", "Quatre chaînes de sécurité séparées : utilisateurs, agents, inscription, proxys."], ["ScrollText", "Traces et secrets", "Journal d'audit ; aucun secret dans la base ni dans Git."]], 0.55, 1.4, 7.4, 1.08);
  await fit(s, await backdrop("fibre", 4.5, 5.35, { from: 0.15, to: 0.05 }), 8.3, 1.35, 4.5, 5.35, "Fibre optique éclairée");
}
{
  const s = slide("Exploiter et garantir la qualité", "CONTENU", "La plateforme se surveille elle-même et se déploie avec retour arrière.");
  await built(ctx, s, [["Gauge", "Superviser la supervision", ["Sondes de vie et métriques métier", "Alerte si la file de notifications se bloque", "Traces avec identifiant de corrélation"]], ["Rocket", "Déployer", ["Flyway au démarrage", "Test de fumée et retour arrière", "Sauvegardes planifiées et restauration"]], ["TestTube", "Vérifier", ["Hooks avant chaque commit", "Contrat OpenAPI comparé à l'API réelle", "Script de vérification globale"]]], 1.5, 3.0);
  text(s, "Une plateforme de supervision en panne est pire qu'aucune : on croit que tout va bien.", 0.55, 5.2, 12.2, 1, { fontSize: 24, color: C.accent1, fontFace: "+mj-lt", align: "center" });
}
{
  const s = slide("Scénario de démonstration", "SOMBRE", "Prévoir une vidéo de secours en cas de problème en salle.");
  flow(ctx, s, [["Se connecter", "Opérateur NOC, tableau de bord en direct."], ["Couper", "Arrêt d'équipements de démonstration."], ["Observer", "Alerte racine et alertes rattachées."], ["Traiter", "Prise en charge et diagnostic."], ["Rétablir", "Résolution automatique."], ["Rendre compte", "Post-mortem et rapport PDF."]], 2.3, 3.0, { dark: true });
}
{
  const s = slide("Ce qui reste à valider", "TEINTE", "Dire honnêtement ce qui n'a pas été vérifié.");
  await points(ctx, s, [["Network", "Réseau réel de l'EPT", "Aucun essai sur ses équipements, faute d'autorisation écrite."], ["Server", "Connecteur Proxmox", "Vérifié contre un faux serveur."], ["Bug", "EDR et déploiement", "EDR Linux testé sur des arborescences construites ; partie Windows du rôle Ansible non exécutée."], ["ShieldAlert", "Durcissement", "Pas encore de politique de sécurité de contenu (CSP)."], ["FlaskConical", "Modèle de risque", "Appris sur des pannes simulées."]], 0.55, 1.4, 12, 1.08);
}
{
  const s = slide("Perspectives", "CONTENU", "La suite : valider avec le CRI, puis étendre.");
  await points(ctx, s, [["ClipboardCheck", "Valider avec le CRI", "Essais sur un échantillon réel du parc."], ["Server", "Autres hyperviseurs", "vSphere ou Hyper-V selon celui de l'école."], ["ArrowLeftRight", "Autres flux", "IPFIX et sFlow."]], 0.55, 1.6, 5.9, 1.7);
  await points(ctx, s, [["Copy", "Haute disponibilité", "Répartiteur de charge et réplication de la base."], ["Lock", "Sécurité", "Politique de contenu et codes de secours."], ["Sparkles", "Assistant local", "Un modèle de langage local qui propose sans jamais agir seul."]], 6.85, 1.6, 5.9, 1.7);
}
{
  const s = slide("Conclusion", "SOMBRE", "Revenir au lundi matin : le CRI est prévenu avant les utilisateurs.");
  [["8 h 00", "Le routeur central tombe"], ["En quelques minutes", "La personne de garde est prévenue"], ["Une seule notification", "La cause probable est désignée"], ["Ensuite", "L'incident est documenté"]].forEach(([a, b], i) => {
    const y = 1.45 + i * 1.02;
    node(ctx, s, 0.55, y, 3.3, 0.82, a, null, "accent1");
    text(s, b, 4.15, y, 8.5, 0.82, { fontSize: 22, color: C.background1, valign: "middle" });
  });
  text(s, "Trans-DIC1 donne au CRI une vue unique de son réseau, des alertes utiles et les moyens d'agir.", 0.55, 5.8, 12.2, 0.9, { fontSize: 20, color: C.accent2, fontFace: "+mj-lt" });
}
{
  const s = pres.addSlide({ masterName: "PLEIN", sectionTitle: section });
  s.background = { path: await backdrop("fibre", 13.333, 7.5, { from: 0.92, to: 0.15 }) };
  s.addText("Merci de votre attention", { placeholder: "title", y: 2.3, w: 10 });
  text(s, "Nous sommes prêts pour vos questions.", 0.55, 4.15, 9, 0.6, { fontSize: 24, color: C.accent2 });
  text(s, "Boubacar Sidibe et Khadija Dieng", 0.55, 5.6, 8, 0.4, { fontSize: 16, color: C.background1 });
  s.addNotes("Merci. Nous sommes prêts pour vos questions.");
}

// ───────────────────────── Annexes
sec("Annexes");
await divider("+", "Annexes", "Diagrammes détaillés, pour répondre aux questions", "install");
for (const [id, title] of [["130-01", "Cas d'utilisation complet"], ["130-02", "Cas d'utilisation : héritage des acteurs"], ["130-05", "Modèle conceptuel du domaine complet"], ["140-01", "Classes complètes : inventaire et collecte"], ["140-02", "Classes complètes : alertes et réaction"], ["140-03", "Classes complètes : comptes et communication"], ["130-20", "Modèle entité-association"], ["130-06", "Modèle de conception : interfaces, contrôle, entités, ports"], ["310-01", "Les trois briques et leurs liens"], ["310-02", "Communication entre modules"], ["130-16", "Composants"], ["130-19", "Paquets et dépendances"], ["270-01", "Séquence : ajouter un équipement"], ["270-02", "Séquence : inscription automatique d'un agent"], ["280-01", "Séquence : découverte d'une plage d'adresses"], ["290-01", "Séquence : un cycle de l'agent"], ["290-02", "Séquence : la collecte SNMP"], ["290-03", "Séquence : syslog et traps SNMP"], ["290-04", "Séquence : les flux NetFlow"], ["130-08", "Séquence : prise en charge et résolution"], ["295-02", "Séquence : de la mesure à l'astreinte"], ["295-03", "Séquence : les actions correctives"], ["130-12", "Activité : un cycle de collecte"], ["130-13", "Activité : de la collecte à la clôture"], ["140-04", "États d'une action corrective"], ["140-05", "États d'une demande d'inscription"]]) {
  const s = slide(title, "CONTENU", "Annexe : " + title);
  if (["130-01", "130-12", "130-13", "140-03"].includes(id)) {
    const [a, b] = await halves(id);
    await fit(s, a, 0.4, 1.2, 6.15, 5.75, title + " (partie haute)");
    await fit(s, b, 6.8, 1.2, 6.15, 5.75, title + " (partie basse)");
  } else await fit(s, SRC.diag(id), 0.4, 1.2, 12.5, 5.75, title);
}
{
  const s = slide("Crédits photographiques", "CONTENU", "Photos sous licence libre, issues de Wikimedia Commons.");
  const cr = L.credits();
  const used = ["racks1", "racks2", "racks3", "switch2", "closet", "ept2", "pcb", "noc1", "noc2", "fibre", "install", "switch1"];
  table(ctx, s, [["Photo (Wikimedia Commons)", "Auteur", "Licence"], ...used.map((k) => [
    cr[k].title, (cr[k].author || "Non précisé").slice(0, 60), cr[k].license])], 0.55, 1.25, 12.23, [6.6, 3.8, 1.83], { fontSize: 11, rowH: 0.38 });
  text(s, "Les photos ont été recadrées et assombries. Elles illustrent le propos et ne montrent pas les installations actuelles de l'EPT.", 0.55, 6.6, 12.2, 0.35, { fontSize: 12, color: C.accent6 });
}

const file = resolve(L.ROOT, "deliverables/Trans-DIC1-soutenance-complete.pptx");
await pres.writeFile({ fileName: file, compression: true });
const { applyTheme } = L.req(join(L.ROOT, ".claude/skills/pptx/scripts/apply_theme.js"));
await applyTheme(file, L.THEME);
await L.addTransitions(file);
console.log(file);
