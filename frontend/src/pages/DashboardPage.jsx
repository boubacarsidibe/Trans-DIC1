import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { AlertTriangle, CheckCircle2, MonitorPlay } from "lucide-react";
import apiClient from "../api/client.js";
import { useLiveUpdates } from "../hooks/useLiveUpdates.js";
import { LiveIndicator } from "../ui/Badges.jsx";
import PageHeader from "../ui/PageHeader.jsx";
import ActivityChart from "../ui/dashboard/ActivityChart.jsx";
import Honeycomb from "../ui/dashboard/Honeycomb.jsx";
import ProblemsTable from "../ui/dashboard/ProblemsTable.jsx";
import TopHosts from "../ui/dashboard/TopHosts.jsx";
import { hostState } from "../ui/dashboard/hostState.js";

// Ordre de la barre d'état du parc : du pire au meilleur, comme une rangée de voyants.
const FLEET_SEGMENTS = [
  { id: "critical" },
  { id: "warning" },
  { id: "silent" },
  { id: "maintenance" },
  { id: "info" },
  { id: "unknown" },
  { id: "ok" },
];

/** Indicateur cliquable : un clic réduit tout l'écran à cet état, un second clic rétablit tout. */
function Tile({ id, active, onToggle, label, value, tone }) {
  return (
    <button
      type="button"
      aria-pressed={active === id}
      onClick={() => onToggle(active === id ? "" : id)}
      className={`tile tile-${tone}${id && active === id ? " tile-on" : ""}`}
    >
      <span className="tile-value">{value}</span>
      <span className="tile-label">{label}</span>
    </button>
  );
}

function DashboardPage() {
  const [board, setBoard] = useState(null);
  const [error, setError] = useState("");
  const [site, setSite] = useState("");
  const [state, setState] = useState("");

  const load = useCallback(() => {
    apiClient
      .get("/vue-ensemble/tableau")
      .then(({ data }) => {
        setBoard(data?.hosts ? data : null);
        setError("");
      })
      .catch(() => setError("Le tableau de bord est temporairement indisponible."));
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  // Les alertes arrivent en direct ; le rafraîchissement régulier couvre les mesures et un flux coupé.
  const live = useLiveUpdates(load);
  useEffect(() => {
    const timer = setInterval(load, 30_000);
    return () => clearInterval(timer);
  }, [load]);

  const sites = useMemo(() => {
    const found = new Map((board?.hosts ?? []).map((h) => [h.siteId, h.site]));
    return [...found].sort((a, b) => a[1].localeCompare(b[1], "fr"));
  }, [board]);

  const onSite = useMemo(
    () => (board?.hosts ?? []).filter((h) => !site || h.siteId === site),
    [board, site],
  );
  const hosts = useMemo(
    () =>
      onSite.filter(
        (h) => !state || (state === "down" ? h.status === "DOWN" : hostState(h) === state),
      ),
    [onSite, state],
  );
  const visible = useMemo(() => new Set(hosts.map((h) => h.id)), [hosts]);
  const problems = useMemo(
    () => (board?.problems ?? []).filter((p) => visible.has(p.equipmentId)),
    [board, visible],
  );

  const count = (wanted) => onSite.filter((h) => hostState(h) === wanted).length;
  const critical = problems.filter((p) => p.severity === "CRITICAL").length;
  const down = onSite.filter((h) => h.status === "DOWN").length;
  const tile = { active: state, onToggle: setState };

  return (
    <main className="app-shell page">
      <div className="page-inner page-wide">
        <PageHeader
          title="Tableau de bord"
          description="Tout le parc de l’École Polytechnique de Thiès, d’un coup d’œil."
          aside={live ? <LiveIndicator /> : <span className="badge badge-muted">Hors ligne</span>}
          actions={
            <div className="dash-actions">
              {sites.length > 1 && (
                <label className="dash-filter">
                  <span className="sr-only">Site</span>
                  <select value={site} onChange={(e) => setSite(e.target.value)} aria-label="Site">
                    <option value="">Tous les sites</option>
                    {sites.map(([id, name]) => (
                      <option key={id} value={id}>
                        {name}
                      </option>
                    ))}
                  </select>
                </label>
              )}
              <Link to="/mur" className="btn btn-secondary">
                <MonitorPlay size={16} aria-hidden="true" />
                Mur d'écran
              </Link>
            </div>
          }
        />

        {error && (
          <p role="alert" className="notice notice-bad">
            {error}
          </p>
        )}

        <div className="dash-now">
          {board && (
            <Link to="/alertes?actives=1" className={`dash-alarm ${critical > 0 ? "dash-alarm-bad" : "dash-alarm-ok"}`}>
              {critical > 0 ? (
                <AlertTriangle size={22} aria-hidden="true" />
              ) : (
                <CheckCircle2 size={22} aria-hidden="true" />
              )}
              <span>{critical > 0 ? `${critical} alerte(s) critique(s)` : "Aucune alerte critique"}</span>
            </Link>
          )}
        </div>

        {board && (
          <>
            <section aria-label="Chiffres clés" className="fleet">
              <div className="fleet-bar" aria-hidden="true">
                {FLEET_SEGMENTS.map(({ id }) =>
                  count(id) > 0 ? (
                    <span key={id} className={`fleet-seg fleet-${id}`} style={{ flexGrow: count(id) }} />
                  ) : null,
                )}
              </div>
              <div className="tiles">
                <Tile {...tile} id="" label="Équipements" value={onSite.length} tone="plain" />
                {/* Un zéro ne se colore jamais : la couleur d'état est réservée à ce qui existe. */}
                <Tile {...tile} id="ok" label="Normaux" value={count("ok")} tone={count("ok") ? "ok" : "plain"} />
                <Tile {...tile} id="warning" label="Avertissements" value={count("warning")} tone={count("warning") ? "warn" : "plain"} />
                <Tile {...tile} id="critical" label="Critiques" value={count("critical")} tone={count("critical") ? "bad" : "plain"} />
                <Tile {...tile} id="down" label="Hors service" value={down} tone={down ? "bad" : "plain"} />
                <Tile {...tile} id="silent" label="Sans données" value={count("silent")} tone={count("silent") ? "silent" : "plain"} />
              </div>
            </section>

            <div className="dash-grid">
              <section aria-labelledby="carte" className="panel dash-wide">
                <div className="panel-head">
                  <h2 id="carte">Carte du parc</h2>
                  <Link to="/equipements" className="panel-link">
                    Voir le parc
                  </Link>
                </div>
                <Honeycomb hosts={hosts} />
              </section>

              <section aria-labelledby="problemes" className="panel dash-wide">
                <div className="panel-head">
                  <h2 id="problemes">Problèmes en cours</h2>
                  <Link to="/alertes?actives=1" className="panel-link">
                    Tout voir
                  </Link>
                </div>
                <ProblemsTable problems={problems} />
              </section>

              <section aria-labelledby="activite" className="panel">
                <div className="panel-head">
                  <h2 id="activite">Activité des alertes</h2>
                </div>
                <ActivityChart activity={board.activity} />
              </section>

              <section aria-labelledby="charges" className="panel">
                <div className="panel-head">
                  <h2 id="charges">Les plus chargés</h2>
                </div>
                <TopHosts hosts={hosts} />
              </section>
            </div>
          </>
        )}
      </div>
    </main>
  );
}

export default DashboardPage;
