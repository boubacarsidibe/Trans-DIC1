import { ChevronLeft } from "lucide-react";
import { Link, useInRouterContext, useLocation } from "react-router-dom";
import { SETTINGS_ENTRY, isSettingsPage } from "../auth/navigation.js";

function BackLink({ to, label }) {
  return (
    <Link to={to} className="page-back">
      <ChevronLeft size={16} aria-hidden="true" />
      {label}
    </Link>
  );
}

/** Une page rangée dans le paramétrage propose d'y revenir, sans que chaque page ait à le dire. */
function SettingsBack() {
  const { pathname } = useLocation();
  return isSettingsPage(pathname) ? <BackLink to={SETTINGS_ENTRY.to} label={SETTINGS_ENTRY.label} /> : null;
}

/**
 * En-tête commun des pages : lien de retour facultatif, titre, phrase d'aide courte, actions à
 * droite. Sans lien de retour explicite, une page de réglage renvoie au paramétrage.
 */
function PageHeader({ title, description, actions, aside, back }) {
  const routed = useInRouterContext();
  return (
    <header className="page-header">
      <div className="min-w-0">
        {back ? <BackLink to={back.to} label={back.label} /> : routed && <SettingsBack />}
        <div className="flex flex-wrap items-center gap-3">
          <h1 className="page-title">{title}</h1>
          {aside}
        </div>
        {description && <p className="page-description">{description}</p>}
      </div>
      {actions && <div className="page-actions">{actions}</div>}
    </header>
  );
}

export default PageHeader;
