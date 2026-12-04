import { useCallback, useState } from "react";
import { Link } from "react-router-dom";
import { apiMessage, createStatusPage, listStatusPages } from "../api/statusPages.js";
import { useAuth } from "../auth/AuthContext.jsx";
import { useApi } from "../hooks/useApi.js";
import { Badge } from "../ui/Badges.jsx";
import PageHeader from "../ui/PageHeader.jsx";
import Modal from "../ui/Modal.jsx";
import { PAGE_VISIBILITY, label } from "../ui/labels.js";
import StatusPageAdmin, { PageForm } from "./StatusPageAdmin.jsx";
import { StateLabel } from "./StatusView.jsx";

/**
 * Pages de statut (ADR 0026) : liste des pages pour tous les comptes connectés ; création et
 * administration (composants, incidents, visibilité) pour les administrateurs.
 */
function StatusPagesPage() {
  const { role } = useAuth();
  const isAdmin = role === "ADMIN";
  const { data, error: loadError, loading: fetching, reload } = useApi(() => listStatusPages(), []);
  const pages = data ?? [];
  // « Chargement… » ne s'affiche qu'avant la première réponse, pas à chaque rechargement.
  const loading = data === undefined && !loadError;
  const [actionError, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [creating, setCreating] = useState(false);
  const [submitting, setSubmitting] = useState(false);
  const [editing, setEditing] = useState(null);

  // Chaque chargement efface l'erreur précédente ; celle d'une action passe avant la sienne.
  const error =
    actionError || (loadError && !fetching ? "Impossible de charger les pages de statut." : "");

  const load = useCallback(() => {
    setError("");
    reload();
  }, [reload]);

  async function create(values) {
    setSubmitting(true);
    setError("");
    try {
      const page = await createStatusPage(values);
      setCreating(false);
      setNotice("Page créée.");
      setEditing(page.id);
      load();
    } catch (e) {
      setError(apiMessage(e, "La page n'a pas pu être créée."));
    } finally {
      setSubmitting(false);
    }
  }

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title="Pages de statut"
          description="L'état des services vu par les usagers : messagerie, ENT, Wi-Fi…"
          actions={
            isAdmin && !creating ? (
              <button type="button" className="btn btn-primary" onClick={() => setCreating(true)}>
                Nouvelle page
              </button>
            ) : null
          }
        />
        {notice && (
          <p role="status" className="notice notice-ok">
            {notice}
          </p>
        )}
        {error && !creating && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}
        {creating && (
          <Modal
            label="Nouvelle page"
            error={error}
            size="lg"
            onClose={() => {
              setCreating(false);
              setError("");
            }}
          >
            <PageForm
              title="Nouvelle page"
              submitLabel="Créer la page"
              submitting={submitting}
              onSubmit={create}
              onCancel={() => {
                setCreating(false);
                setError("");
              }}
            />
          </Modal>
        )}

        <section className="panel" aria-labelledby="liste-pages">
          <div className="panel-head">
            <h2 id="liste-pages">Pages</h2>
          </div>
          {loading && <p className="text-sm text-slate-400">Chargement…</p>}
          {!loading && pages.length === 0 && (
            <p className="text-sm text-slate-400">Aucune page de statut pour le moment.</p>
          )}
          <ul className="status-page-list" aria-label="Pages de statut">
            {pages.map((page) => (
              <li key={page.id} className="status-page-item">
                <div className="min-w-0">
                  <Link to={`/pages-statut/${page.id}`} className="status-page-link">
                    {page.title}
                  </Link>
                  <p className="text-sm text-slate-400">
                    {page.componentCount} service{page.componentCount > 1 ? "s" : ""}
                    {page.visibility === "PUBLIC" && (
                      <>
                        {" "}
                        · adresse publique <code>/statut/{page.slug}</code>
                      </>
                    )}
                  </p>
                </div>
                <div className="flex flex-wrap items-center gap-2">
                  <StateLabel state={page.overallState} />
                  <Badge tone={page.visibility === "PUBLIC" ? "warn" : "info"}>
                    {label(PAGE_VISIBILITY, page.visibility)}
                  </Badge>
                  {!page.active && <Badge tone="muted">Inactive</Badge>}
                  {isAdmin && (
                    <button
                      type="button"
                      className="btn btn-secondary btn-sm"
                      aria-expanded={editing === page.id}
                      onClick={() => setEditing(editing === page.id ? null : page.id)}
                    >
                      {editing === page.id ? "Fermer" : `Gérer ${page.title}`}
                    </button>
                  )}
                </div>
              </li>
            ))}
          </ul>
        </section>

        {isAdmin && editing && (
          <StatusPageAdmin
            key={editing}
            pageId={editing}
            onChanged={load}
            onDeleted={() => {
              setEditing(null);
              setNotice("Page supprimée.");
              load();
            }}
          />
        )}
      </div>
    </main>
  );
}

export default StatusPagesPage;
