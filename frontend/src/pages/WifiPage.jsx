import { useState } from "react";
import { Link } from "react-router-dom";
import { listSites } from "../api/equipment.js";
import {
  approveAccessPointRestart,
  getWifiReport,
  listAccessPointRestarts,
  listAccessPoints,
  listWifiReviews,
  listWifiZones,
  rejectAccessPointRestart,
  requestAccessPointRestart,
} from "../api/wifi.js";
import { useAuth } from "../auth/AuthContext.jsx";
import { useApi } from "../hooks/useApi.js";
import PageHeader from "../ui/PageHeader.jsx";

/** État d'une zone, en clair (ADR 0062). */
const ZONE_STATES = {
  OK: { text: "Bon", badge: "badge-ok" },
  DEGRADED: { text: "Perturbé", badge: "badge-warn" },
  DOWN: { text: "En panne", badge: "badge-bad" },
  UNKNOWN: { text: "Inconnu", badge: "badge-muted" },
};

const NO_LIST = [];
const formatDate = (value) => (value ? new Date(value).toLocaleString("fr-FR") : "aucun relevé récent");
const unit = (value, suffix, digits = 0) =>
  value === null || value === undefined ? "—" : `${Number(value).toFixed(digits)} ${suffix}`;

function SensorLinks({ sensors }) {
  if (!sensors?.length) return <span className="cell-sub">aucun capteur</span>;
  return (
    <ul className="cell-sub">
      {sensors.map((s) => (
        <li key={s.id}>
          <Link to={`/equipements/${s.id}/historique`}>{s.name}</Link>
          {s.ok === false && " · en échec"}
          {s.ok === null && " · muet"}
        </li>
      ))}
    </ul>
  );
}

function ZonesTab({ siteId, reloadKey }) {
  const { data: zones, error } = useApi(() => listWifiZones(siteId), [siteId, reloadKey]);
  return (
    <>
      {error && (
        <p role="alert" className="notice notice-bad mt-4">
          L'état du Wi-Fi n'a pas pu être chargé.
        </p>
      )}

      {zones && zones.length === 0 && (
        <p className="notice mt-4">
          Aucun capteur Wi-Fi. Déclarez un équipement de type « Capteur Wi-Fi » avec sa zone, puis activez la
          section [wifi] de son agent.
        </p>
      )}

      {zones && zones.length > 0 && (
        <table className="data-table mt-4">
          <thead>
            <tr>
              <th>Zone</th>
              <th>État</th>
              <th>Capteurs</th>
              <th>Signal (médiane)</th>
              <th>Obtention d'adresse</th>
              <th>Pertes (max.)</th>
              <th>Dernier relevé</th>
            </tr>
          </thead>
          <tbody>
            {zones.map((z) => {
              const state = ZONE_STATES[z.state] ?? ZONE_STATES.UNKNOWN;
              return (
                <tr key={z.id}>
                  <td>
                    <strong>{z.zone}</strong>
                    <div className="cell-sub">{z.siteName}</div>
                  </td>
                  <td>
                    <span className={`badge ${state.badge}`}>{state.text}</span>
                  </td>
                  <td>
                    {z.sensorsFailing > 0
                      ? `${z.sensorsFailing} en échec sur ${z.sensorsMeasured}`
                      : `${z.sensorsMeasured} sur ${z.sensors} mesuré(s)`}
                    <SensorLinks sensors={z.sensorList} />
                  </td>
                  <td>{unit(z.signalMedian, "dBm")}</td>
                  <td>{unit(z.dhcpTimeMedian, "ms")}</td>
                  <td>{unit(z.lossMax, "%", 1)}</td>
                  <td className="cell-sub">{formatDate(z.lastMeasureAt)}</td>
                </tr>
              );
            })}
          </tbody>
        </table>
      )}
    </>
  );
}

const WEEKDAYS = ["lun.", "mar.", "mer.", "jeu.", "ven.", "sam.", "dim."];

function formatUptime(seconds) {
  if (seconds === null || seconds === undefined) return "—";
  const days = Math.floor(seconds / 86400);
  const hours = Math.floor((seconds % 86400) / 3600);
  return days > 0 ? `${days} j ${hours} h` : `${hours} h`;
}

const RESTART_STATES = {
  PENDING_APPROVAL: "à approuver",
  QUEUED: "en file",
  WAITING_CONTROLLER: "attend le contrôleur",
  SENT: "envoyée, vérification en cours",
  VERIFIED: "efficace",
  INEFFECTIVE: "inefficace",
  FAILED: "refusée par le contrôleur",
  REJECTED: "refusée",
};
const OPERATORS = ["ADMIN", "NOC_OPERATOR"];

function RestartList({ siteId, reloadKey, role, onChanged }) {
  const { data: restarts } = useApi(() => listAccessPointRestarts(siteId), [siteId, reloadKey]);
  const [problem, setProblem] = useState(null);
  if (!restarts?.length) return null;
  const decide = async (action, id) => {
    setProblem(null);
    try {
      await action(id);
      onChanged();
    } catch (e) {
      setProblem(e?.response?.data?.detail ?? "La décision n'a pas pu être enregistrée.");
    }
  };
  return (
    <section className="mt-4">
      <h2 className="text-lg">Relances des bornes</h2>
      {problem && (
        <p role="alert" className="notice notice-bad mt-2">
          {problem}
        </p>
      )}
      <table className="data-table mt-2" aria-label="Relances des bornes">
        <thead>
          <tr>
            <th>Borne</th>
            <th>Demande</th>
            <th>État</th>
            <th>Résultat</th>
          </tr>
        </thead>
        <tbody>
          {restarts.map((r) => (
            <tr key={r.id}>
              <td>{r.accessPointName}</td>
              <td>
                {r.automatic ? "automatique (après coupure)" : r.requestedBy}
                <div className="cell-sub">{formatDate(r.requestedAt)}</div>
              </td>
              <td>
                {RESTART_STATES[r.state] ?? r.state}
                {r.forcedApproval && <div className="cell-sub">approbation imposée</div>}
                {r.state === "PENDING_APPROVAL" && role === "ADMIN" && (
                  <div className="mt-1 flex gap-2">
                    <button
                      type="button"
                      className="btn btn-primary"
                      onClick={() => decide(approveAccessPointRestart, r.id)}
                    >
                      Approuver
                    </button>
                    <button
                      type="button"
                      className="btn btn-secondary"
                      onClick={() => decide(rejectAccessPointRestart, r.id)}
                    >
                      Refuser
                    </button>
                  </div>
                )}
              </td>
              <td className="cell-sub">{r.outcome ?? r.motive ?? "—"}</td>
            </tr>
          ))}
        </tbody>
      </table>
    </section>
  );
}

function AccessPointsTab({ siteId, reloadKey }) {
  const { role } = useAuth();
  const [localKey, setLocalKey] = useState(0);
  const [notice, setNotice] = useState(null);
  const { data: aps, error } = useApi(() => listAccessPoints(siteId), [siteId, reloadKey, localKey]);
  const canRequest = OPERATORS.includes(role);
  const askRestart = async (a) => {
    setNotice(null);
    try {
      await requestAccessPointRestart(
        a.equipmentId,
        "Borne déconnectée : relance demandée depuis l'écran Wi-Fi",
      );
      setNotice({
        ok: true,
        text: `Relance de ${a.name} demandée : un autre administrateur doit l'approuver.`,
      });
      setLocalKey((k) => k + 1);
    } catch (e) {
      setNotice({ ok: false, text: e?.response?.data?.detail ?? "La relance n'a pas pu être demandée." });
    }
  };
  if (error) {
    return (
      <p role="alert" className="notice notice-bad mt-4">
        Les bornes n'ont pas pu être chargées.
      </p>
    );
  }
  if (!aps) return null;
  if (aps.length === 0) {
    return (
      <p className="notice mt-4">
        Aucune borne Wi-Fi inventoriée. Déclarez les bornes (type « Point d'accès Wi-Fi ») et un contrôleur
        Wi-Fi : leur état et leurs clients s'afficheront ici.
      </p>
    );
  }
  return (
    <>
      {notice && (
        <p role={notice.ok ? "status" : "alert"} className={`notice mt-4${notice.ok ? "" : " notice-bad"}`}>
          {notice.text}
        </p>
      )}
      <table className="data-table mt-4">
        <thead>
          <tr>
            <th>Borne</th>
            <th>État</th>
            <th>Clients</th>
            <th>Canal 2,4 GHz</th>
            <th>Canal 5 GHz</th>
            <th>En service depuis</th>
            <th>Capteurs associés</th>
            {canRequest && <th>Action</th>}
          </tr>
        </thead>
        <tbody>
          {aps.map((a) => (
            <tr key={a.equipmentId}>
              <td>
                <Link to={`/equipements/${a.equipmentId}/historique`}>{a.name}</Link>
                <div className="cell-sub">{[a.siteName, a.zone].filter(Boolean).join(" · ")}</div>
              </td>
              <td>
                {a.connected === true && <span className="badge badge-ok">Connectée</span>}
                {a.connected === false && <span className="badge badge-bad">Déconnectée</span>}
                {a.connected === null && <span className="badge badge-muted">Inconnu</span>}
              </td>
              <td>{a.clients ?? "—"}</td>
              <td>{unit(a.channelUtil2g, "%")}</td>
              <td>{unit(a.channelUtil5g, "%")}</td>
              <td>{formatUptime(a.uptimeSeconds)}</td>
              <td>{a.sensorsAssociated}</td>
              {canRequest && (
                <td>
                  {a.connected === false && (
                    <button type="button" className="btn btn-secondary" onClick={() => askRestart(a)}>
                      Demander la relance
                    </button>
                  )}
                </td>
              )}
            </tr>
          ))}
        </tbody>
      </table>
      {canRequest && (
        <RestartList
          siteId={siteId}
          reloadKey={`${reloadKey}-${localKey}`}
          role={role}
          onChanged={() => setLocalKey((k) => k + 1)}
        />
      )}
    </>
  );
}

function SaturationGrid({ cells }) {
  if (!cells?.length) {
    return <p className="cell-sub">Aucune mesure de borne sur la période.</p>;
  }
  const byKey = new Map(cells.map((c) => [`${c.weekday}-${c.hour}`, c]));
  const hours = [...new Set(cells.map((c) => c.hour))].sort((a, b) => a - b);
  return (
    <table className="data-table" aria-label="Saturation par heure et jour">
      <thead>
        <tr>
          <th>Heure</th>
          {WEEKDAYS.map((d) => (
            <th key={d}>{d}</th>
          ))}
        </tr>
      </thead>
      <tbody>
        {hours.map((h) => (
          <tr key={h}>
            <td>{`${h} h`}</td>
            {WEEKDAYS.map((d, i) => {
              const c = byKey.get(`${i + 1}-${h}`);
              return (
                <td key={d} title={c ? `${c.channelUtilAvg ?? "—"} % du canal` : undefined}>
                  {c?.clientsAvg ?? "—"}
                </td>
              );
            })}
          </tr>
        ))}
      </tbody>
    </table>
  );
}

function ReportTab({ siteId, reloadKey }) {
  const { data: report, error } = useApi(() => getWifiReport(siteId), [siteId, reloadKey]);
  if (error) {
    return (
      <p role="alert" className="notice notice-bad mt-4">
        Le rapport Wi-Fi n'a pas pu être calculé.
      </p>
    );
  }
  if (!report) return null;
  return (
    <section className="mt-4">
      <p className="cell-sub">
        Du {new Date(report.from).toLocaleDateString("fr-FR")} au{" "}
        {new Date(report.to).toLocaleDateString("fr-FR")}
      </p>
      {report.zones.length === 0 ? (
        <p className="notice mt-2">Aucun capteur Wi-Fi : le rapport par zone est vide.</p>
      ) : (
        <table className="data-table mt-2">
          <thead>
            <tr>
              <th>Zone</th>
              <th>Temps sans Wi-Fi</th>
              <th>Signal (médiane)</th>
              <th>Relevés</th>
            </tr>
          </thead>
          <tbody>
            {report.zones.map((z) => (
              <tr key={`${z.siteName}-${z.zone}`}>
                <td>
                  <strong>{z.zone}</strong>
                  <div className="cell-sub">{z.siteName}</div>
                </td>
                <td>{unit(z.downtimeShare, "%", 1)}</td>
                <td>{unit(z.signalMedian, "dBm")}</td>
                <td>{z.samples}</td>
              </tr>
            ))}
          </tbody>
        </table>
      )}
      <h2 className="mt-4 text-lg">Clients moyens par borne, heure par heure</h2>
      <SaturationGrid cells={report.saturation} />
      <h2 className="mt-4 text-lg">Après les coupures de courant</h2>
      <p>
        {report.powerReturns === 0
          ? "Aucun retour de courant détecté sur la période."
          : `${report.powerReturns} retour(s) de courant ; Wi-Fi revenu en ${
              report.meanRecoveryMinutes === null ? "—" : `${report.meanRecoveryMinutes} min`
            } en moyenne ; ${report.notRecovered} fois non revenu à la revue.`}
      </p>
    </section>
  );
}

const VERDICTS = {
  ALL_BACK: { text: "Tout est revenu", badge: "badge-ok" },
  SOME_SILENT: { text: "Bornes muettes", badge: "badge-bad" },
  UNKNOWN: { text: "Inconnu", badge: "badge-muted" },
};
const AP_STATES = { BACK: "revenue", SILENT: "muette", UNKNOWN: "inconnue" };
const TRIGGERS = {
  REBOOT_BURST: "redémarrages en série",
  UPS: "onduleur revenu sur secteur",
};

function ReviewsTab({ siteId, reloadKey }) {
  const { data: reviews, error } = useApi(() => listWifiReviews(siteId), [siteId, reloadKey]);
  if (error) {
    return (
      <p role="alert" className="notice notice-bad mt-4">
        Les bilans de reprise n'ont pas pu être chargés.
      </p>
    );
  }
  if (!reviews) return null;
  if (reviews.length === 0) {
    return (
      <p className="notice mt-4">
        Aucun retour de courant détecté. Après une coupure, un bilan dit ici quelles bornes sont revenues et
        lesquelles sont restées muettes.
      </p>
    );
  }
  return (
    <table className="data-table mt-4">
      <thead>
        <tr>
          <th>Retour du courant</th>
          <th>Bilan</th>
          <th>Reprise</th>
          <th>Bornes</th>
        </tr>
      </thead>
      <tbody>
        {reviews.map((r) => {
          const verdict = VERDICTS[r.verdict] ?? VERDICTS.UNKNOWN;
          return (
            <tr key={r.id}>
              <td>
                {formatDate(r.detectedAt)}
                <div className="cell-sub">
                  {r.siteName} · {TRIGGERS[r.trigger] ?? r.trigger}
                </div>
              </td>
              <td>
                <span className={`badge ${verdict.badge}`}>{verdict.text}</span>
              </td>
              <td>{unit(r.recoveryMinutes, "min", 1)}</td>
              <td>
                <ul className="cell-sub">
                  {r.accessPoints.map((a) => (
                    <li key={a.equipmentId}>
                      {a.name} · {AP_STATES[a.state] ?? a.state}
                    </li>
                  ))}
                </ul>
              </td>
            </tr>
          );
        })}
      </tbody>
    </table>
  );
}

const TABS = [
  ["zones", "Zones"],
  ["bornes", "Bornes"],
  ["rapport", "Rapport"],
  ["bilans", "Après coupure"],
];

/**
 * Wi-Fi par zone : ce que mesurent les capteurs posés dans les salles, comme un élève (connexion,
 * adresse, accès à l'ENT, pertes). Une borne qui répond au ping ne suffit pas à dire « bon ».
 */
function WifiPage() {
  const [siteId, setSiteId] = useState("");
  const [tab, setTab] = useState("zones");
  const [reloadKey, setReloadKey] = useState(0);
  const { data: sites = NO_LIST } = useApi(() => listSites(), []);

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader
          title="Wi-Fi"
          description="Qualité du Wi-Fi mesurée par les capteurs posés dans les salles, zone par zone."
        />

        <div className="mt-4 flex flex-wrap items-end gap-3">
          <label className="block text-sm text-slate-300">
            Site
            <select
              value={siteId}
              onChange={(e) => setSiteId(e.target.value)}
              className="mt-1 rounded-lg bg-slate-900 p-2 text-white"
            >
              <option value="">Tous les sites</option>
              {sites.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>
          </label>
          <button type="button" className="btn btn-secondary" onClick={() => setReloadKey((k) => k + 1)}>
            Actualiser
          </button>
        </div>

        <div className="tabs mt-4" role="tablist" aria-label="Vue Wi-Fi">
          {TABS.map(([id, name]) => (
            <button
              key={id}
              type="button"
              role="tab"
              aria-selected={tab === id}
              className={`tab${tab === id ? " tab-on" : ""}`}
              onClick={() => setTab(id)}
            >
              {name}
            </button>
          ))}
        </div>

        {tab === "zones" && <ZonesTab siteId={siteId} reloadKey={reloadKey} />}
        {tab === "bornes" && <AccessPointsTab siteId={siteId} reloadKey={reloadKey} />}
        {tab === "rapport" && <ReportTab siteId={siteId} reloadKey={reloadKey} />}
        {tab === "bilans" && <ReviewsTab siteId={siteId} reloadKey={reloadKey} />}
      </div>
    </main>
  );
}

export default WifiPage;
