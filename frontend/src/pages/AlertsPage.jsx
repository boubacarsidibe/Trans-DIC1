import { Link, Navigate, useSearchParams } from "react-router-dom";
import { useState } from "react";
import {
  ALERT_STATES,
  STATE_LABELS,
  archiveAlert,
  listAlerts,
  resolveAlert,
  takeAlert,
} from "../api/alerts.js";
import { useAuth } from "../auth/AuthContext.jsx";
import { canAdministerAlerts, canHandleAlerts } from "../auth/permissions.js";
import { Archive, BellOff, CheckCircle2, History } from "lucide-react";
import { useApi } from "../hooks/useApi.js";
import { useLiveUpdates } from "../hooks/useLiveUpdates.js";
import { AlertStateBadge, LiveIndicator } from "../ui/Badges.jsx";
import { ALERT_TYPE, SEVERITY, label } from "../ui/labels.js";
import { humanMessage } from "../ui/metricCatalog.js";
import PageHeader from "../ui/PageHeader.jsx";
import Pagination from "../ui/Pagination.jsx";
import ShortList from "../ui/ShortList.jsx";

const EMPTY_PAGE = { content: [], page: { totalPages: 0 } };

const formatDate = (value) =>
  value
    ? new Date(value).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" })
    : "—";

function AlertsPage() {
  const { role } = useAuth();
  const canHandle = canHandleAlerts(role);
  const canAdminister = canAdministerAlerts(role);
  const [state, setState] = useState("");
  const [page, setPage] = useState(0);
  // Erreur d'une action ou d'un détail ; celle du chargement de la liste vient de useApi.
  const [actionError, setActionError] = useState("");
  const [notice, setNotice] = useState("");

  // Filtres dans l'adresse : un clic sur le tableau de bord ouvre la liste déjà filtrée.
  const [params, setParams] = useSearchParams();
  const severity = params.get("severite") ?? "";
  const active = params.get("actives") === "1";
  const equipmentId = params.get("equipement") ?? "";
  const openedAlert = params.get("alerte");

  const {
    data = EMPTY_PAGE,
    error: loadError,
    loading,
    reload,
  } = useApi(
    () => listAlerts({ page, state, severity, active, equipmentId }),
    [page, state, severity, active, equipmentId],
  );
  // Comme avant : toute nouvelle lecture de la liste efface le message d'erreur précédent.
  const error = actionError || (loadError && !loading ? "Impossible de charger les alertes." : "");

  function refreshList() {
    setActionError("");
    reload();
  }

  function changePage(next) {
    setActionError("");
    setPage(next);
  }

  function filter(name, value) {
    changePage(0);
    const next = new URLSearchParams(params);
    if (value) next.set(name, value);
    else next.delete(name);
    setParams(next);
  }

  // Une alerte change ailleurs : la liste et l'historique ouvert se rechargent sans action.
  const live = useLiveUpdates(refreshList);

  async function act(action, alert, success) {
    setNotice("");
    setActionError("");
    try {
      await action(alert.id);
      setNotice(success);
      refreshList();
    } catch (e) {
      const message =
        e?.response?.status === 409
          ? "Cette alerte a changé d'état entre-temps : la liste est rechargée."
          : "L'action a échoué. Vérifiez vos droits.";
      // Le rechargement efface les messages : on affiche l'erreur après.
      refreshList();
      setActionError(message);
    }
  }

  const items = data.content;
  // Ancien lien direct (?alerte=…) : il mène désormais à la page de l'alerte.
  if (openedAlert) return <Navigate to={`/alertes/${openedAlert}`} replace />;
  const totalPages = data.page?.totalPages ?? 0;

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title="Alertes"
          description="Alertes des équipements, de la plus récente à la plus ancienne."
          aside={
            live ? (
              <LiveIndicator />
            ) : (
              <span className="badge badge-muted" title="Reconnexion au flux en direct…">
                Hors ligne
              </span>
            )
          }
        />

        <div className="toolbar">
          <label className="toolbar-field">
            État
            <select
              value={state}
              onChange={(event) => {
                changePage(0);
                setState(event.target.value);
              }}
            >
              <option value="">Toutes (hors supprimées)</option>
              {ALERT_STATES.map((value) => (
                <option key={value} value={value}>
                  {STATE_LABELS[value]}
                </option>
              ))}
            </select>
          </label>
          <label className="toolbar-field">
            Sévérité
            <select value={severity} onChange={(event) => filter("severite", event.target.value)}>
              <option value="">Toutes</option>
              {Object.entries(SEVERITY).map(([value, text]) => (
                <option key={value} value={value}>
                  {text}
                </option>
              ))}
            </select>
          </label>
          <label className="toolbar-check">
            <input
              type="checkbox"
              checked={active}
              onChange={(event) => filter("actives", event.target.checked ? "1" : "")}
            />
            En cours seulement
          </label>
        </div>

        {notice && (
          <p role="status" className="notice notice-ok">
            {notice}
          </p>
        )}
        {error && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}

        <div className="panel panel-flush overflow-x-auto">
          <table className="data-table">
            <caption className="sr-only">Liste des alertes</caption>
            <thead>
              <tr>
                <th scope="col">Sévérité</th>
                <th scope="col">Équipement</th>
                <th scope="col">Message</th>
                <th scope="col">État</th>
                <th scope="col">Assignée à</th>
                <th scope="col">Déclenchée</th>
                <th scope="col">
                  <span className="sr-only">Actions</span>
                </th>
              </tr>
            </thead>
            <tbody>
              {!loading && items.length === 0 && (
                <tr>
                  <td colSpan={7}>
                    <div className="empty-state">
                      <BellOff size={28} aria-hidden="true" />
                      Aucune alerte.
                    </div>
                  </td>
                </tr>
              )}
              {items.map((alert) => (
                <tr key={alert.id}>
                  <td className="sev-cell">
                    <span className={`sev sev-${alert.severity}`}>{label(SEVERITY, alert.severity)}</span>
                  </td>
                  <td className="cell-strong">{alert.equipmentName}</td>
                  <td className="cell-message">
                    {alert.type && alert.type !== "THRESHOLD" && (
                      <span className="cell-type">{`${label(ALERT_TYPE, alert.type)} · `}</span>
                    )}
                    {humanMessage(alert.message)}
                    {alert.correlationReason && (
                      <span className="cell-grouped">Regroupée, sans notification : {alert.correlationReason}</span>
                    )}
                    {alert.flappingSince && (
                      <span className="cell-grouped">
                        Alerte instable : elle s’ouvre et se referme sans arrêt, les notifications sont suspendues
                      </span>
                    )}
                  </td>
                  <td>
                    <AlertStateBadge state={alert.state} />
                  </td>
                  <td>{alert.assignees?.length ? (
                    <ShortList title={`Responsables de l'alerte`} items={alert.assignees} />
                  ) : (
                    (alert.assignee ?? "—")
                  )}</td>
                  <td className="whitespace-nowrap">{formatDate(alert.triggeredAt)}</td>
                  <td>
                    <div className="row-actions">
                      <Link
                        to={`/alertes/${alert.id}`}
                        aria-label={`Détail de l'alerte ${alert.equipmentName}`}
                        className="btn btn-secondary btn-sm"
                      >
                        <History size={15} aria-hidden="true" />
                        Détail
                      </Link>
                      {canHandle && alert.state === "OPEN" && (
                        <button
                          type="button"
                          onClick={() => act(takeAlert, alert, "Alerte prise en charge.")}
                          aria-label={`Prendre en charge l'alerte ${alert.equipmentName}`}
                          className="btn btn-primary btn-sm"
                        >
                          Prendre en charge
                        </button>
                      )}
                      {canHandle && (alert.state === "OPEN" || alert.state === "IN_PROGRESS") && (
                        <button
                          type="button"
                          onClick={() => act(resolveAlert, alert, "Alerte résolue.")}
                          aria-label={`Résoudre l'alerte ${alert.equipmentName}`}
                          className="btn btn-secondary btn-sm"
                        >
                          <CheckCircle2 size={15} aria-hidden="true" />
                          Résoudre
                        </button>
                      )}
                      {canAdminister && alert.state === "RESOLVED" && (
                        <button
                          type="button"
                          onClick={() => act(archiveAlert, alert, "Alerte archivée.")}
                          aria-label={`Archiver l'alerte ${alert.equipmentName}`}
                          className="btn btn-secondary btn-sm"
                        >
                          <Archive size={15} aria-hidden="true" />
                          Archiver
                        </button>
                      )}
                    </div>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>

        <Pagination page={page} totalPages={totalPages} onChange={changePage} />
      </div>
    </main>
  );
}

export default AlertsPage;
