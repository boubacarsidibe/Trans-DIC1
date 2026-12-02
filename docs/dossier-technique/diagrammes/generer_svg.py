"""Génère les diagrammes UML du dossier technique que Mermaid ne sait pas dessiner en notation UML.

  - cas-utilisation.svg : diagramme de cas d'utilisation (acteurs, frontière du système, include/extend,
    généralisation d'acteurs) ;
  - composants.svg : diagramme de composants (composants, interfaces fournies et requises) ;
  - deploiement.svg : diagramme de déploiement (nœuds, environnements d'exécution, artefacts, chemins
    de communication).

Bibliothèque standard seulement. Usage : python docs/dossier-technique/diagrammes/generer_svg.py
Les diagrammes décrivent l'état implémenté (le code de la branche), pas une cible.
"""
import os
from xml.sax.saxutils import escape

HERE = os.path.dirname(os.path.abspath(__file__))
FONT = "Segoe UI, Arial, sans-serif"
INK = "#1d2328"
LINE = "#47606d"
BLUE = "#0f5f7a"
FILL = "#eef5f7"
SOFT = "#f7f9fa"
NOTE = "#fbf3e1"


class Svg:
    def __init__(self, width, height, title):
        self.w, self.h = width, height
        self.parts = []
        self.title = title

    def add(self, s):
        self.parts.append(s)

    def text(self, x, y, s, size=13, anchor="middle", weight="normal", style="normal", fill=INK):
        self.add(
            f'<text x="{x}" y="{y}" font-family="{FONT}" font-size="{size}" text-anchor="{anchor}" '
            f'font-weight="{weight}" font-style="{style}" fill="{fill}">{escape(s)}</text>'
        )

    def lines(self, x, y, rows, size=13, anchor="middle", gap=None, **kw):
        gap = gap or size + 3
        top = y - (len(rows) - 1) * gap / 2
        for i, row in enumerate(rows):
            self.text(x, top + i * gap + size / 3, row, size, anchor, **kw)

    def line(self, x1, y1, x2, y2, dash=False, end=None, width=1.3, color=LINE):
        d = ' stroke-dasharray="6 4"' if dash else ""
        m = f' marker-end="url(#{end})"' if end else ""
        self.add(f'<line x1="{x1}" y1="{y1}" x2="{x2}" y2="{y2}" stroke="{color}" stroke-width="{width}"{d}{m}/>')

    def path(self, d, dash=False, end=None):
        da = ' stroke-dasharray="6 4"' if dash else ""
        m = f' marker-end="url(#{end})"' if end else ""
        self.add(f'<path d="{d}" fill="none" stroke="{LINE}" stroke-width="1.3"{da}{m}/>')

    def rect(self, x, y, w, h, fill=FILL, stroke=BLUE, rx=0, dash=False, width=1.3):
        d = ' stroke-dasharray="6 4"' if dash else ""
        self.add(
            f'<rect x="{x}" y="{y}" width="{w}" height="{h}" rx="{rx}" fill="{fill}" stroke="{stroke}" '
            f'stroke-width="{width}"{d}/>'
        )

    def save(self, name):
        defs = f"""<defs>
  <marker id="open" viewBox="0 0 12 12" refX="11" refY="6" markerWidth="11" markerHeight="11" orient="auto">
    <path d="M1,1 L11,6 L1,11" fill="none" stroke="{LINE}" stroke-width="1.4"/></marker>
  <marker id="hollow" viewBox="0 0 14 14" refX="13" refY="7" markerWidth="15" markerHeight="15" orient="auto">
    <path d="M1,1 L13,7 L1,13 Z" fill="#ffffff" stroke="{LINE}" stroke-width="1.4"/></marker>
</defs>"""
        body = "\n".join(self.parts)
        svg = (
            f'<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 {self.w} {self.h}" width="{self.w}" '
            f'height="{self.h}" role="img" aria-label="{escape(self.title)}">\n<title>{escape(self.title)}</title>\n'
            f'{defs}\n<rect width="100%" height="100%" fill="#ffffff"/>\n{body}\n</svg>\n'
        )
        with open(os.path.join(HERE, name), "w", encoding="utf-8", newline="\n") as handle:
            handle.write(svg)


# ---------------------------------------------------------------------------- cas d'utilisation
def actor(svg, x, y, rows, stereotype=None):
    """Acteur UML (bonhomme) ; y = centre de la tête. Renvoie les points d'accroche."""
    svg.add(f'<circle cx="{x}" cy="{y}" r="11" fill="#ffffff" stroke="{INK}" stroke-width="1.4"/>')
    svg.line(x, y + 11, x, y + 44, color=INK, width=1.4)
    svg.line(x - 18, y + 22, x + 18, y + 22, color=INK, width=1.4)
    svg.line(x, y + 44, x - 14, y + 68, color=INK, width=1.4)
    svg.line(x, y + 44, x + 14, y + 68, color=INK, width=1.4)
    labels = ([f"«{stereotype}»"] if stereotype else []) + rows
    for i, row in enumerate(labels):
        italic = "italic" if i == 0 and stereotype else "normal"
        svg.text(x, y + 86 + i * 15, row, 12.5, weight="normal" if italic == "italic" else "600", style=italic)
    return {"top": (x, y - 11), "bottom": (x, y + 70), "mid": (x, y + 30)}


def usecase(svg, cx, cy, rows, rx=150, ry=27):
    svg.add(f'<ellipse cx="{cx}" cy="{cy}" rx="{rx}" ry="{ry}" fill="{FILL}" stroke="{BLUE}" stroke-width="1.3"/>')
    svg.lines(cx, cy, rows, 12.5)
    return {"l": (cx - rx, cy), "r": (cx + rx, cy), "t": (cx, cy - ry), "b": (cx, cy + ry)}


def use_cases():
    s = Svg(1140, 1080, "Diagramme de cas d'utilisation de Trans-DIC1")
    s.text(570, 26, "UC-01 · Cas d'utilisation de Trans-DIC1 (grands blocs, état implémenté)", 15, weight="700")
    s.rect(232, 44, 700, 1000, fill=SOFT, stroke=LINE)
    s.text(582, 66, "Trans-DIC1", 14, weight="700")

    L, R = 422, 782
    uc = {}
    left = [
        ("auth", 104, ["S'authentifier"]),
        ("consulter", 184, ["Consulter la supervision", "(tableau de bord, historique, alertes)"]),
        ("rapports", 264, ["Consulter rapports", "et indicateurs (MTTA, MTTR)"]),
        ("traiter", 354, ["Traiter une alerte", "(prendre en charge, résoudre)"]),
        ("diag", 434, ["Diagnostiquer un incident", "(cause racine)"]),
        ("action", 514, ["Lancer ou approuver", "une action corrective"]),
        ("maint", 594, ["Planifier une maintenance"]),
        ("inventaire", 674, ["Gérer l'inventaire", "et la topologie"]),
        ("decouvrir", 754, ["Découvrir les équipements"]),
        ("collecte", 834, ["Configurer la collecte", "(agent, SNMP, sondes, hyperviseur)"]),
        ("admin", 914, ["Administrer règles, astreinte,", "comptes et pages de statut"]),
        ("vm", 994, ["Approuver le redémarrage", "d'une VM"]),
    ]
    for key, y, rows in left:
        uc[key] = usecase(s, L, y, rows)
    right = [
        ("annuaire", 104, ["Vérifier l'identité", "auprès de l'annuaire"]),
        ("inscrire", 264, ["S'inscrire", "automatiquement"]),
        ("remonter", 394, ["Remonter mesures", "et événements"]),
        ("executer", 514, ["Exécuter l'action", "corrective"]),
        ("notifier", 654, ["Notifier l'astreinte"]),
    ]
    for key, y, rows in right:
        uc[key] = usecase(s, R, y, rows, rx=135)

    # Acteurs humains et généralisations (Administrateur ⊂ Opérateur NOC ⊂ Lecteur).
    lect = actor(s, 110, 150, ["Lecteur"])
    noc = actor(s, 110, 470, ["Opérateur NOC"])
    adm = actor(s, 110, 800, ["Administrateur"])
    s.line(110, noc["top"][1] - 2, 110, lect["bottom"][1] + 36, end="hollow")
    s.line(110, adm["top"][1] - 2, 110, noc["bottom"][1] + 36, end="hollow")

    def assoc(a, b):
        s.line(a[0], a[1], b[0], b[1])

    hand = lambda a: (a["mid"][0] + 22, a["mid"][1])
    for k in ("auth", "consulter", "rapports"):
        assoc(hand(lect), uc[k]["l"])
    for k in ("traiter", "action", "maint"):
        assoc(hand(noc), uc[k]["l"])
    for k in ("inventaire", "decouvrir", "collecte", "admin", "vm"):
        assoc(hand(adm), uc[k]["l"])

    # Acteurs système.
    X = 1050
    ann = actor(s, X, 70, ["Annuaire", "LDAP / OIDC"], "système")
    agt = actor(s, X, 300, ["Agent", "Trans-DIC1"], "système")
    eqp = actor(s, X, 470, ["Équipement", "réseau"], "système")
    can = actor(s, X, 630, ["Canaux de", "notification"], "système")
    hyp = actor(s, X, 830, ["Hyperviseur", "Proxmox VE"], "système")
    rhand = lambda a: (a["mid"][0] - 22, a["mid"][1])
    assoc(rhand(ann), uc["annuaire"]["r"])
    for k in ("inscrire", "remonter", "executer"):
        assoc(rhand(agt), uc[k]["r"])
    assoc(rhand(eqp), uc["remonter"]["r"])
    assoc(rhand(hyp), uc["remonter"]["r"])
    assoc(rhand(hyp), uc["vm"]["r"])
    assoc(rhand(can), uc["notifier"]["r"])

    # «extend» et «include» : flèche pointillée ouverte, du cas qui étend vers le cas étendu.
    s.line(R - 135, 104, L + 150 + 2, 104, dash=True, end="open")
    s.text(597, 96, "«extend»", 11, style="italic")
    s.line(L, uc["diag"]["t"][1], L, uc["traiter"]["b"][1] + 1, dash=True, end="open")
    s.text(L + 8, 398, "«extend»", 11, anchor="start", style="italic")
    s.path(f"M{L + 150},{519} C{L + 185},519 {L + 185},359 {L + 151},359", dash=True, end="open")
    s.text(L + 186, 444, "«extend»", 11, anchor="start", style="italic")
    s.line(L + 150, 514, R - 135 - 1, 514, dash=True, end="open")
    s.text(602, 506, "«include»", 11, style="italic")

    # Note attachée.
    s.rect(650, 712, 268, 58, fill=NOTE, stroke="#b8892f")
    s.lines(784, 741, ["Déclenché par l'ouverture d'une alerte,", "hors maintenance (ADR 0025)"], 11.5)
    s.line(784, 712, 784, 681, dash=True)
    s.rect(650, 790, 268, 74, fill=NOTE, stroke="#b8892f")
    s.lines(784, 827, ["Tout cas humain exige d'être", "authentifié ; l'Administrateur hérite",
                       "des cas de l'Opérateur NOC et du Lecteur."], 11.5)
    s.save("cas-utilisation.svg")


# ---------------------------------------------------------------------------- composants
def component(s, x, y, w, h, name, sub=None, fill=FILL):
    s.rect(x, y, w, h, fill=fill, rx=2)
    # Icône de composant UML (petit rectangle à deux tenons).
    ix, iy = x + w - 26, y + 8
    s.rect(ix, iy, 16, 20, fill="#ffffff", stroke=BLUE, width=1.1)
    s.rect(ix - 5, iy + 4, 10, 4, fill="#ffffff", stroke=BLUE, width=1.1)
    s.rect(ix - 5, iy + 12, 10, 4, fill="#ffffff", stroke=BLUE, width=1.1)
    s.text(x + w / 2 - 8, y + 20, "«component»", 10.5, style="italic")
    s.text(x + w / 2 - 8, y + 37, name, 12.5, weight="700")
    if sub:
        for i, row in enumerate(sub if isinstance(sub, list) else [sub]):
            s.text(x + w / 2, y + 54 + i * 14, row, 10.5, fill="#47606d")


def lollipop(s, x, y, label, up=True):
    """Interface fournie (rond) au bout d'une tige verticale partant de (x, y)."""
    end = y - 26 if up else y + 26
    s.line(x, y, x, end, color=BLUE)
    cy = end - 9 if up else end + 9
    s.add(f'<circle cx="{x}" cy="{cy}" r="9" fill="#ffffff" stroke="{BLUE}" stroke-width="1.4"/>')
    s.text(x + 16, cy + 4, label, 11.5, anchor="start", weight="600")
    return (x, cy)


def socket(s, x, y, ball_y):
    """Interface requise (demi-cercle) tournée vers le rond fourni situé plus bas en ball_y."""
    s.line(x, y, x, ball_y - 16, color=BLUE)
    s.path(f"M{x - 14},{ball_y - 13} A14,14 0 0 0 {x + 14},{ball_y - 13}")


def components():
    s = Svg(1200, 900, "Diagramme de composants de Trans-DIC1")
    s.text(600, 26, "CP-01 · Composants de Trans-DIC1 (état implémenté)", 15, weight="700")

    component(s, 120, 50, 300, 78, "Interface web", ["SPA React 19 · Vite · Recharts"])
    component(s, 780, 50, 300, 78, "Agent Trans-DIC1", ["Python 3.8+, bibliothèque standard"])

    # Serveur et ses modules.
    s.rect(30, 230, 1140, 470, fill=SOFT, stroke=BLUE, width=1.6)
    s.text(600, 252, "«component»  Serveur Trans-DIC1 — monolithe modulaire Spring Boot 4 · Java 21", 13, weight="700")
    rows = [
        ("Accès et sécurité", [("security", "JWT, TOTP, LDAP, OIDC"), ("access", "périmètre par site"),
                               ("audit", "journal inaltérable"), ("overview", "tableau de bord, SSE")]),
        ("Inventaire et collecte", [("inventory", "sites, équipements, topologie"), ("collection", "agent, SNMP, sondes, hyperviseur"),
                                    ("flow", "NetFlow v5/v9"), ("events", "Syslog, traps SNMP")]),
        ("Analyse", [("monitoring", "mesures, agrégats"), ("alerting", "règles, incidents, détection"),
                     ("diagnostic", "causes, cause racine"), ("remediation", "actions correctives")]),
        ("Exploitation et communication", [("oncall", "astreinte, escalade"), ("reporting", "notifications, rapports PDF"),
                                           ("statuspage", "pages de statut"), ("threat", "sécurité des journaux")]),
    ]
    y = 270
    for title, mods in rows:
        s.text(48, y + 12, title, 11.5, anchor="start", weight="700", fill=BLUE)
        for i, (name, sub) in enumerate(mods):
            component(s, 48 + i * 280, y + 20, 262, 70, name, sub, fill="#ffffff")
        y += 106
    s.text(600, 690, "Modules complémentaires : common, impact, postmortem, risk, chatops · dépendances internes vérifiées par ArchUnit",
           11, fill="#47606d")

    # Interfaces fournies par le serveur et requises par les clients.
    ball1 = lollipop(s, 270, 230, "API REST /api/v1 (HTTPS, JSON, JWT)")
    socket(s, 270, 128, ball1[1])
    ball2 = lollipop(s, 930, 230, "API agent /api/v1/agent/** (jeton d'agent)")
    socket(s, 930, 128, ball2[1])

    # Base et systèmes externes.
    component(s, 450, 770, 300, 80, "PostgreSQL 16", ["tables partitionnées, LISTEN/NOTIFY", "migrations Flyway V1 à V64"])
    s.line(600, 700, 600, 768, dash=True, end="open")
    s.text(606, 740, "«use» JDBC", 11, anchor="start", style="italic")
    component(s, 40, 770, 330, 80, "Équipements réseau", ["SNMP 161 · traps 1162", "Syslog 1514 · NetFlow 2055 (UDP)"])
    s.line(205, 768, 205, 702, dash=True, end="open")
    s.text(211, 740, "«use» UDP", 11, anchor="start", style="italic")
    component(s, 830, 770, 330, 80, "Services externes", ["Proxmox VE, SMTP, Telegram, Teams,", "Slack, SIEM, annuaire LDAP / OIDC"])
    s.line(995, 702, 995, 768, dash=True, end="open")
    s.text(1001, 740, "«use» HTTPS, SMTP, LDAPS", 11, anchor="start", style="italic")
    s.save("composants.svg")


# ---------------------------------------------------------------------------- déploiement
def node(s, x, y, w, h, stereo, name, fill="#ffffff"):
    d = 12
    s.add(f'<path d="M{x},{y} L{x + d},{y - d} L{x + w + d},{y - d} L{x + w + d},{y + h - d} L{x + w},{y + h} Z" '
          f'fill="#dce8ec" stroke="{BLUE}" stroke-width="1.3"/>')
    s.add(f'<path d="M{x + w},{y} L{x + w + d},{y - d}" stroke="{BLUE}" stroke-width="1.3"/>')
    s.rect(x, y, w, h, fill=fill)
    s.text(x + w / 2, y + 18, f"«{stereo}»", 10.5, style="italic")
    s.text(x + w / 2, y + 35, name, 12.5, weight="700")


def artifact(s, x, y, w, name, sub=None):
    h = 44 if sub else 32
    s.rect(x, y, w, h, fill=FILL)
    s.add(f'<path d="M{x + w - 16},{y + 6} h7 l5,5 v12 h-12 Z" fill="#ffffff" stroke="{BLUE}" stroke-width="1"/>')
    s.text(x + 10, y + 14, "«artifact»", 9.5, anchor="start", style="italic")
    s.text(x + 10, y + 27, name, 11.5, anchor="start", weight="600")
    if sub:
        s.text(x + 10, y + 40, sub, 10, anchor="start", fill="#47606d")


def env(s, x, y, w, h, name):
    s.rect(x, y, w, h, fill=SOFT, stroke=LINE)
    s.text(x + 8, y + 15, "«executionEnvironment»", 9.5, anchor="start", style="italic")
    s.text(x + 8, y + 29, name, 11.5, anchor="start", weight="700")


def deployment():
    s = Svg(1240, 830, "Diagramme de déploiement de Trans-DIC1")
    s.text(620, 26, "DP-01 · Déploiement de Trans-DIC1 (production, docker-compose.prod.yml)", 15, weight="700")

    node(s, 30, 70, 260, 170, "device", "Poste de l'utilisateur")
    env(s, 45, 115, 230, 110, "Navigateur web")
    artifact(s, 58, 160, 205, "interface (SPA)", "HTML, CSS, JavaScript")

    node(s, 380, 70, 470, 590, "device", "Serveur Trans-DIC1 (Linux)")
    env(s, 395, 112, 440, 535, "Docker Engine (conteneurs)")
    artifact(s, 410, 152, 410, "proxy Nginx 1.27", "TLS, en-têtes de sécurité, sert l'interface")
    artifact(s, 410, 206, 410, "frontend Nginx", "fichiers statiques de la SPA")
    env(s, 410, 262, 410, 86, "JVM Eclipse Temurin 21")
    artifact(s, 422, 296, 386, "trans-dic1-backend.jar", "Spring Boot 4, ports UDP 1162 / 1514 / 2055")
    env(s, 410, 358, 410, 86, "PostgreSQL 16")
    artifact(s, 422, 392, 386, "base trans_dic1", "schéma migré par Flyway (V1 à V64)")
    artifact(s, 410, 454, 410, "backup", "sauvegardes pg_dump planifiées")
    artifact(s, 410, 508, 200, "Prometheus 3.5", "métriques")
    artifact(s, 620, 508, 200, "Alertmanager 0.28", "alertes d'exploitation")
    artifact(s, 410, 562, 200, "Grafana 12.1", "tableaux d'exploitation")
    artifact(s, 620, 562, 200, "Jaeger 2.9", "traces OpenTelemetry")

    node(s, 950, 70, 260, 170, "device", "Serveurs supervisés")
    env(s, 965, 115, 230, 110, "Python 3.8+ (Linux, Windows)")
    artifact(s, 978, 160, 205, "trans_dic1_agent", "service systemd / tâche planifiée")

    node(s, 950, 320, 260, 110, "device", "Équipements réseau")
    s.lines(1080, 392, ["routeurs, commutateurs, bornes :", "agent SNMP, export NetFlow, syslog"], 11, fill="#47606d")
    node(s, 950, 510, 260, 110, "device", "Hyperviseur Proxmox VE")
    s.lines(1080, 582, ["API REST /api2/json", "jeton PVEAuditor (lecture)"], 11, fill="#47606d")
    node(s, 30, 360, 260, 110, "device", "Annuaire de l'école")
    s.lines(160, 432, ["LDAP / Active Directory", "ou Keycloak (OIDC)"], 11, fill="#47606d")
    node(s, 30, 560, 260, 120, "device", "Services externes")
    s.lines(160, 636, ["SMTP, Telegram, Teams, Slack,", "webhooks, SIEM (syslog)"], 11, fill="#47606d")

    def path(x1, y1, x2, y2, label, lx, ly, anchor="middle"):
        s.line(x1, y1, x2, y2)
        s.text(lx, ly, label, 11, anchor=anchor, weight="600", fill=BLUE)

    path(290, 165, 380, 165, "HTTPS 443", 335, 157)
    path(950, 165, 850, 165, "HTTPS 443", 900, 157)
    s.text(900, 182, "/api/v1/agent/**", 10, fill="#47606d")
    path(850, 360, 950, 360, "SNMP UDP 161", 900, 352)
    path(950, 395, 850, 395, "traps 1162", 900, 412)
    s.text(900, 425, "syslog 1514", 11, weight="600", fill=BLUE)
    s.text(900, 438, "NetFlow 2055", 11, weight="600", fill=BLUE)
    s.text(900, 451, "(UDP, entrant)", 10, fill="#47606d")
    path(850, 565, 950, 565, "HTTPS 8006", 900, 557)
    path(290, 415, 380, 415, "LDAPS / HTTPS", 335, 407)
    path(290, 620, 380, 600, "SMTP, HTTPS", 335, 598)
    s.rect(380, 690, 830, 110, fill=NOTE, stroke="#b8892f")
    s.lines(795, 745, [
        "Le serveur n'ouvre aucune connexion vers les serveurs supervisés : l'agent envoie ses mesures et relève ses",
        "actions sur la même connexion HTTPS sortante. Les ports UDP ne reçoivent que des équipements inventoriés",
        "(adresse source contrôlée). Un proxy de collecte par site (ADR 0047) peut relayer et mettre en tampon les",
        "mesures d'un bâtiment. En développement, le même ensemble tourne en natif (scripts/run-backend-parallel.ps1).",
    ], 11.5)
    s.save("deploiement.svg")


if __name__ == "__main__":
    use_cases()
    components()
    deployment()
    print("cas-utilisation.svg, composants.svg, deploiement.svg générés dans", HERE)
