import {
  Activity,
  Bell,
  BellRing,
  BrainCircuit,
  Building2,
  CalendarClock,
  CalendarCog,
  FileBarChart2,
  Funnel,
  Gauge,
  GitBranch,
  HardDrive,
  Wifi,
  KeyRound,
  KeySquare,
  LayoutDashboard,
  LayoutTemplate,
  Layers,
  LibraryBig,
  Megaphone,
  Network,
  PhoneCall,
  Radar,
  ScanSearch,
  ScrollText,
  Send,
  Server,
  Settings,
  ShieldAlert,
  ShieldCheck,
  SlidersHorizontal,
  Timer,
  Upload,
  Users,
  Waypoints,
  Wrench,
} from "lucide-react";

/*
 * Navigation de l'application, en un seul endroit : le menu principal (le travail de tous les
 * jours), puis le paramétrage, ouvert depuis une entrée unique en bas du menu. `roles` reprend
 * exactement les droits des routes d'App.jsx : un rôle ne voit que ce qu'il peut ouvrir.
 */

const OPERATORS = ["ADMIN", "NOC_OPERATOR"];
const ADMINS = ["ADMIN"];

export const MAIN_SECTIONS = [
  {
    title: "Supervision",
    links: [
      { to: "/tableau-de-bord", label: "Tableau de bord", icon: LayoutDashboard },
      { to: "/alertes", label: "Alertes", icon: BellRing },
      { to: "/incidents", label: "Incidents", icon: Layers },
      { to: "/evenements", label: "Événements", icon: Activity },
      { to: "/astreinte", label: "Astreinte", icon: PhoneCall },
      { to: "/pages-statut", label: "Pages de statut", icon: Gauge },
    ],
  },
  {
    title: "Parc",
    links: [
      { to: "/equipements", label: "Équipements", icon: Server },
      { to: "/topologie", label: "Topologie", icon: Network },
      { to: "/wifi", label: "Wi-Fi", icon: Wifi },
      { to: "/maintenances", label: "Maintenances", icon: Wrench },
    ],
  },
  {
    title: "Analyse",
    links: [
      { to: "/indicateurs", label: "Indicateurs", icon: Timer },
      { to: "/risques", label: "Risque de panne", icon: BrainCircuit },
      { to: "/securite", label: "Sécurité", icon: ShieldAlert, end: true },
      { to: "/securite/postes", label: "Sécurité des postes", icon: ScanSearch },
      { to: "/trafic", label: "Trafic", icon: Waypoints },
      { to: "/rapports", label: "Rapports", icon: FileBarChart2 },
    ],
  },
];

export const SETTINGS_ENTRY = { to: "/parametrage", label: "Paramétrage", icon: Settings };

export const SETTINGS_GROUPS = [
  {
    id: "compte",
    title: "Mon compte",
    links: [
      {
        to: "/notifications",
        label: "Mes notifications",
        icon: Bell,
        description: "Le canal et la sévérité des alertes que vous recevez.",
      },
      {
        to: "/double-authentification",
        label: "Double authentification",
        icon: ShieldCheck,
        description: "Un code à six chiffres en plus du mot de passe, à chaque connexion.",
      },
      {
        to: "/jetons",
        label: "Jetons d'API",
        icon: KeyRound,
        description: "Laisser un outil appeler l'API en votre nom, sans votre mot de passe.",
      },
      {
        to: "/vues",
        label: "Mes vues",
        icon: LayoutTemplate,
        description: "Composer vos tableaux de bord et les afficher sur le mur d'écran.",
      },
    ],
  },
  {
    id: "acces",
    title: "Comptes et accès",
    links: [
      {
        to: "/utilisateurs",
        label: "Utilisateurs",
        icon: Users,
        roles: ADMINS,
        description: "Créer les comptes, leur donner un rôle et des sites.",
      },
      {
        to: "/audit",
        label: "Journal d'audit",
        icon: ScrollText,
        roles: ADMINS,
        description: "Qui a fait quoi : les actions sensibles, en lecture seule.",
      },
    ],
  },
  {
    id: "parc",
    title: "Parc et collecte",
    links: [
      {
        to: "/sites",
        label: "Sites",
        icon: Building2,
        description: "Les emplacements qui regroupent les équipements, et leurs relais.",
      },
      {
        to: "/modeles",
        label: "Modèles",
        icon: LibraryBig,
        description: "Indicateurs, règles et sondes prêts à appliquer à un équipement.",
      },
      {
        to: "/dependances",
        label: "Dépendances",
        icon: GitBranch,
        description: "Qui dépend de qui, pour remonter à la cause d'une panne.",
      },
      {
        to: "/import",
        label: "Import CSV",
        icon: Upload,
        roles: OPERATORS,
        description: "Ajouter des équipements en nombre, vérifiés ligne par ligne.",
      },
      {
        to: "/decouverte",
        label: "Découverte",
        icon: Radar,
        roles: ADMINS,
        description: "Chercher les équipements SNMP d'une plage d'adresses autorisée.",
      },
      {
        to: "/inscription-agents",
        label: "Inscription des agents",
        icon: KeySquare,
        roles: ADMINS,
        description: "Les jetons qui laissent chaque agent s'inscrire seul.",
      },
      {
        to: "/hyperviseurs",
        label: "Hyperviseurs",
        icon: HardDrive,
        roles: ADMINS,
        description: "Voir les VM et leurs hôtes Proxmox sans installer d'agent.",
      },
    ],
  },
  {
    id: "alertes",
    title: "Alertes et notifications",
    links: [
      {
        to: "/regles",
        label: "Règles d'alerte",
        icon: SlidersHorizontal,
        description: "Les seuils et la portée des alertes automatiques.",
      },
      {
        to: "/regles-evenements",
        label: "Règles d'événements",
        icon: Funnel,
        description: "Les traps et syslog qui ouvrent une alerte, et ceux qui la résolvent.",
      },
      {
        to: "/canaux",
        label: "Canaux de notification",
        icon: Send,
        roles: ADMINS,
        description: "E-mail, Telegram, SIEM : historique d'envoi, test et messages.",
      },
      {
        to: "/astreinte",
        label: "Plannings d'astreinte",
        icon: CalendarCog,
        roles: ADMINS,
        description: "Les rotations et les gardes : qui est prévenu, et quand.",
      },
    ],
  },
  {
    id: "publication",
    title: "Rapports et publication",
    links: [
      {
        to: "/rapports-planifies",
        label: "Rapports planifiés",
        icon: CalendarClock,
        roles: ADMINS,
        description: "Le rapport de disponibilité, envoyé par e-mail en PDF.",
      },
      {
        to: "/pages-statut",
        label: "Gestion des pages de statut",
        icon: Megaphone,
        roles: ADMINS,
        description: "Créer les pages vues par les usagers et y publier un incident.",
      },
    ],
  },
];

/** Vrai quand le rôle peut ouvrir cette page (même règle que les routes protégées). */
export function canOpen(link, role) {
  return !link.roles || link.roles.includes(role);
}

/** Le menu principal, réduit à ce que le rôle peut ouvrir. */
export function mainSectionsFor(role) {
  return MAIN_SECTIONS.map((section) => ({
    ...section,
    links: section.links.filter((link) => canOpen(link, role)),
  })).filter((section) => section.links.length > 0);
}

/** Les réglages du rôle, par thème ; un thème sans réglage ouvrable disparaît. */
export function settingsFor(role) {
  return SETTINGS_GROUPS.map((group) => ({
    ...group,
    links: group.links.filter((link) => canOpen(link, role)),
  })).filter((group) => group.links.length > 0);
}

/** Toutes les pages du rôle pour la recherche globale, chacune une seule fois. */
export function searchablePagesFor(role) {
  const seen = new Set();
  return [
    ...mainSectionsFor(role).flatMap((section) => section.links),
    SETTINGS_ENTRY,
    ...settingsFor(role).flatMap((group) => group.links),
  ].filter((link) => !seen.has(link.to) && seen.add(link.to));
}

const MAIN_PATHS = new Set(MAIN_SECTIONS.flatMap((section) => section.links.map((link) => link.to)));
const SETTINGS_ONLY_PATHS = SETTINGS_GROUPS.flatMap((group) => group.links.map((link) => link.to)).filter(
  (path) => !MAIN_PATHS.has(path),
);

/**
 * Vrai pour une page rangée seulement dans le paramétrage (jetons, règles, sites…) : le menu y
 * allume l'entrée « Paramétrage » et l'en-tête propose d'y revenir. Une page aussi présente dans
 * le menu principal (astreinte, pages de statut) garde son entrée à elle.
 */
export function isSettingsPage(pathname) {
  return SETTINGS_ONLY_PATHS.some((path) => pathname === path || pathname.startsWith(`${path}/`));
}
