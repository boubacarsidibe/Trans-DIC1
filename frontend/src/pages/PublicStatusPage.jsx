import { useEffect } from "react";
import { useParams } from "react-router-dom";
import { REFRESH_MS, fetchPublicStatus } from "../api/statusPages.js";
import { useApi } from "../hooks/useApi.js";
import { COMPONENT_STATE, label } from "../ui/labels.js";
import StatusView from "./StatusView.jsx";

const time = (value) =>
  new Date(value).toLocaleTimeString("fr-FR", { hour: "2-digit", minute: "2-digit" });

const NOT_FOUND = "Cette page de statut n'existe pas ou n'est pas publique.";
const UNAVAILABLE = "La page de statut est momentanément indisponible. Nouvel essai dans une minute.";

/**
 * Page de statut publique (ADR 0026) : hors de la connexion, sans menu, sans aucun appel à l'API
 * authentifiée. Relue toutes les 60 s ; le résumé de l'état est annoncé aux lecteurs d'écran par
 * une région « polite ».
 */
function PublicStatusPage({ fetchImpl }) {
  const { slug } = useParams();
  // Une page inconnue est une réponse (la vue disparaît) ; une panne passagère garde la dernière vue.
  const { data, error: failure, reload } = useApi(
    () =>
      fetchPublicStatus(slug, fetchImpl).then(
        (view) => ({ view, notFound: false }),
        (e) => {
          if (e.status === 404) return { view: null, notFound: true };
          throw e;
        },
      ),
    [slug],
  );
  const view = data?.view ?? null;
  const error = failure ? UNAVAILABLE : data?.notFound ? NOT_FOUND : "";
  // Le message de chargement ne précède que la toute première réponse, pas les relectures.
  const loading = data === undefined && !failure;

  useEffect(() => {
    const timer = setInterval(reload, REFRESH_MS);
    return () => clearInterval(timer);
  }, [reload]);

  useEffect(() => {
    document.title = view ? `${view.title} — état des services` : "État des services";
  }, [view]);

  return (
    <div className="status-public">
      <a href="#contenu-statut" className="skip-link">
        Aller au contenu
      </a>
      <header className="status-public-header">
        <p className="status-public-brand">État des services</p>
        <h1 className="status-public-title">{view?.title ?? "Page de statut"}</h1>
        {view?.description && <p className="status-public-description">{view.description}</p>}
      </header>
      <main id="contenu-statut" className="status-public-main">
        <p className="sr-only" role="status" aria-live="polite" aria-atomic="true">
          {view
            ? `État global : ${label(COMPONENT_STATE, view.overallState)}. Mis à jour à ${time(view.generatedAt)}.`
            : ""}
        </p>
        {loading && !view && <p className="status-empty">Chargement de l&apos;état des services…</p>}
        {error && (
          <p className="status-error" role="alert">
            {error}
          </p>
        )}
        {view && <StatusView view={view} />}
      </main>
      <footer className="status-public-footer">
        {view && (
          <p>
            Mis à jour à <time dateTime={view.generatedAt}>{time(view.generatedAt)}</time> · actualisation
            automatique chaque minute
          </p>
        )}
      </footer>
    </div>
  );
}

export default PublicStatusPage;
