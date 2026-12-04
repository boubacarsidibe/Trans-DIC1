import { useCallback, useEffect, useState } from "react";
import { Link, useNavigate, useParams } from "react-router-dom";
import { ArrowLeft } from "lucide-react";
import { EVENT_LABELS, getAlert } from "../api/alerts.js";
import { useAuth } from "../auth/AuthContext.jsx";
import { canAdministerAlerts, canHandleAlerts } from "../auth/permissions.js";
import { useLiveUpdates } from "../hooks/useLiveUpdates.js";
import { AlertStateBadge, LiveIndicator } from "../ui/Badges.jsx";
import { ProcessTable } from "../ui/EquipmentInsight.jsx";
import { SEVERITY, label } from "../ui/labels.js";
import { humanMessage } from "../ui/metricCatalog.js";
import PageHeader from "../ui/PageHeader.jsx";
import AssigneesEditor from "./AssigneesEditor.jsx";
import DiagnosticPanel from "./DiagnosticPanel.jsx";
import RemediationPanel from "./RemediationPanel.jsx";

const formatDate = (value) =>
  value
    ? new Date(value).toLocaleString("fr-FR", { dateStyle: "short", timeStyle: "short" })
    : "—";

/** Le coupable au moment de l'alerte : l'agent a noté les processus les plus gourmands. */
function AlertContext({ context }) {
  if (!context) return null;
  let snapshot;
  try {
    snapshot = JSON.parse(context);
  } catch {
    return null;
  }
  return (
    <section aria-label="Processus au moment de l'alerte" className="alert-context">
      <h3 className="insight-title">Processus au moment de l’alerte</h3>
      <div className="insight-grid">
        <ProcessTable title="Les plus gourmands en CPU" rows={snapshot.processes?.byCpu} />
        <ProcessTable title="Les plus gourmands en mémoire" rows={snapshot.processes?.byMemory} />
      </div>
    </section>
  );
}

/** Une alerte sur sa propre page : diagnostic, remédiation, responsables et historique. */
function AlertDetailPage() {
  const { id } = useParams();
  const navigate = useNavigate();
  const { role } = useAuth();
  const canHandle = canHandleAlerts(role);
  const canAdminister = canAdministerAlerts(role);
  const [detail, setDetail] = useState(null);
  const [error, setError] = useState("");

  const load = useCallback(async () => {
    try {
      setDetail(await getAlert(id));
      setError("");
    } catch {
      setError("Cette alerte n'existe plus.");
    }
  }, [id]);

  useEffect(() => {
    setDetail(null);
    load();
  }, [load]);

  // Une alerte change ailleurs : la page se recharge sans action.
  const live = useLiveUpdates(load);

  const alert = detail?.alert;
  const alertOpen = alert?.state === "OPEN" || alert?.state === "IN_PROGRESS";

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <Link to="/alertes" className="btn btn-secondary btn-sm mb-4">
          <ArrowLeft size={15} aria-hidden="true" />
          Toutes les alertes
        </Link>
        <PageHeader
          title={alert ? `Alerte : ${alert.equipmentName}` : "Alerte"}
          description={alert ? humanMessage(alert.message) : undefined}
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

        {error && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}

        {alert && (
          <>
            <p className="mb-4 flex flex-wrap items-center gap-3">
              <span className={`sev sev-${alert.severity}`}>{label(SEVERITY, alert.severity)}</span>
              <AlertStateBadge state={alert.state} />
              <span className="text-slate-500">Déclenchée le {formatDate(alert.triggeredAt)}</span>
            </p>
            <DiagnosticPanel
              key={alert.id}
              alertId={alert.id}
              onOpenAlert={(other) => navigate(`/alertes/${other}`)}
              canConfirm={canHandle}
            />
            <RemediationPanel
              key={`remediation-${alert.id}`}
              alertId={alert.id}
              canAct={canHandle}
              alertOpen={alertOpen}
            />
            {canAdminister && <AssigneesEditor alert={alert} onChanged={load} />}
            <AlertContext context={alert.context} />
            <section aria-label="Historique de l'alerte" className="panel mt-5">
              <div className="panel-head">
                <h2>Historique</h2>
              </div>
              <ol className="timeline">
                {detail.events.map((event, index) => (
                  <li key={`${event.type}-${event.occurredAt}-${index}`}>
                    <span className="timeline-date">{formatDate(event.occurredAt)}</span>
                    <span className="timeline-text">
                      <strong>{EVENT_LABELS[event.type] ?? event.type}</strong>
                      {event.author ? ` par ${event.author}` : " (automatique)"}
                      {event.comment ? ` : ${event.comment}` : ""}
                    </span>
                  </li>
                ))}
              </ol>
            </section>
          </>
        )}
      </div>
    </main>
  );
}

export default AlertDetailPage;
