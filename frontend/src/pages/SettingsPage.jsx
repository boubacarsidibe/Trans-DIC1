import { ChevronRight } from "lucide-react";
import { Link } from "react-router-dom";
import { useAuth } from "../auth/AuthContext.jsx";
import { settingsFor } from "../auth/navigation.js";
import PageHeader from "../ui/PageHeader.jsx";

/**
 * Accueil du paramétrage : tous les réglages que le rôle peut ouvrir, rangés par thème, chacun
 * avec une phrase qui dit à quoi il sert. Les pages gardent leur adresse d'avant.
 */
function SettingsPage() {
  const { role } = useAuth();
  const groups = settingsFor(role);

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader title="Paramétrage" description="Tous les réglages de la plateforme, rangés par thème." />

        <div className="settings">
          {groups.map((group) => (
            <section key={group.id} aria-labelledby={`theme-${group.id}`} className="settings-group">
              <h2 id={`theme-${group.id}`} className="settings-title">
                {group.title}
              </h2>
              <ul className="settings-grid">
                {group.links.map(({ to, label, description, icon: Icon }) => (
                  <li key={`${group.id}-${to}`}>
                    <Link to={to} className="settings-card">
                      <span className="settings-icon" aria-hidden="true">
                        <Icon size={20} strokeWidth={1.9} />
                      </span>
                      <span className="settings-text">
                        <span className="settings-label">{label}</span>
                        <span className="settings-description">{description}</span>
                      </span>
                      <ChevronRight size={18} className="settings-chevron" aria-hidden="true" />
                    </Link>
                  </li>
                ))}
              </ul>
            </section>
          ))}
        </div>
      </div>
    </main>
  );
}

export default SettingsPage;
