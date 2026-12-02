import { useEffect, useState } from "react";
import { NavLink, Outlet, useLocation } from "react-router-dom";
import { LogOut, Menu, X } from "lucide-react";
import { useAuth } from "./AuthContext.jsx";
import { SETTINGS_ENTRY, isSettingsPage, mainSectionsFor, searchablePagesFor } from "./navigation.js";
import CommandPalette from "../ui/CommandPalette.jsx";

const ROLE_LABELS = {
  ADMIN: "Administrateur",
  NOC_OPERATOR: "Opérateur NOC",
  VIEWER: "Lecteur",
};

function Brand() {
  return (
    <div className="rail-brand">
      <svg width="26" height="26" viewBox="0 0 26 26" aria-hidden="true">
        <circle cx="13" cy="13" r="12" fill="none" stroke="#f2b705" strokeWidth="2" />
        <circle cx="13" cy="13" r="4" fill="#f2b705" />
      </svg>
      Trans-DIC1
    </div>
  );
}

function AppLayout() {
  const { role, username, logout } = useAuth();
  const { pathname } = useLocation();
  const [open, setOpen] = useState(false);

  // Sur téléphone, le menu se referme après un choix (clic sur un lien) ou avec Échap.
  useEffect(() => {
    if (!open) return undefined;
    const onKey = (event) => event.key === "Escape" && setOpen(false);
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, [open]);

  const initials = (username ?? "?").slice(0, 2).toUpperCase();
  const sections = mainSectionsFor(role);
  const pages = searchablePagesFor(role);
  // Sur une page de réglage (jetons, règles, sites…), c'est l'entrée « Paramétrage » qui s'allume.
  const inSettings = isSettingsPage(pathname);
  const SettingsIcon = SETTINGS_ENTRY.icon;

  return (
    <div className="shell">
      <div className="topbar">
        <Brand />
        <button
          type="button"
          className="topbar-toggle"
          aria-expanded={open}
          aria-controls="navigation-principale"
          onClick={() => setOpen((value) => !value)}
        >
          {open ? <X size={20} aria-hidden="true" /> : <Menu size={20} aria-hidden="true" />}
          {open ? "Fermer" : "Menu"}
        </button>
      </div>

      <nav
        id="navigation-principale"
        aria-label="Navigation principale"
        className={`rail${open ? " rail-open" : ""}`}
      >
        <div className="rail-head">
          <Brand />
        </div>
        <CommandPalette pages={pages} />

        {sections.map((section) => (
          <div key={section.title} className="rail-section">
            <p className="rail-group">{section.title}</p>
            {section.links.map(({ to, label, icon: Icon, end }) => (
              <NavLink key={to} to={to} end={end} className="rail-link" onClick={() => setOpen(false)}>
                <Icon size={18} strokeWidth={1.9} aria-hidden="true" />
                {label}
              </NavLink>
            ))}
          </div>
        ))}

        <div className="rail-bottom">
          <NavLink
            to={SETTINGS_ENTRY.to}
            className={`rail-link rail-settings${inSettings ? " rail-link-here" : ""}`}
            onClick={() => setOpen(false)}
          >
            <SettingsIcon size={18} strokeWidth={1.9} aria-hidden="true" />
            {SETTINGS_ENTRY.label}
          </NavLink>

          <div className="rail-foot">
            <div className="rail-user">
              <span className="rail-avatar" aria-hidden="true">
                {initials}
              </span>
              <div className="min-w-0">
                <p className="rail-user-name">{username ?? "Compte"}</p>
                <p className="rail-user-role">{ROLE_LABELS[role] ?? role}</p>
              </div>
            </div>
            <button type="button" onClick={logout} className="rail-logout">
              <LogOut size={16} aria-hidden="true" />
              Se déconnecter
            </button>
          </div>
        </div>
      </nav>

      <div className="min-w-0">
        <Outlet />
      </div>
    </div>
  );
}

export default AppLayout;
