import { useState } from "react";
import { Link } from "react-router-dom";
import { listSites } from "../api/equipment.js";
import { listWifiZones } from "../api/wifi.js";
import { useApi } from "../hooks/useApi.js";
import PageHeader from "../ui/PageHeader.jsx";

/** État d'une zone, en clair (ADR 0062). */
export const ZONE_STATES = {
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

/**
 * Wi-Fi par zone : ce que mesurent les capteurs posés dans les salles, comme un élève (connexion,
 * adresse, accès à l'ENT, pertes). Une borne qui répond au ping ne suffit pas à dire « bon ».
 */
function WifiPage() {
  const [siteId, setSiteId] = useState("");
  const { data: sites = NO_LIST } = useApi(() => listSites(), []);
  const { data: zones, error, loading, reload } = useApi(() => listWifiZones(siteId), [siteId]);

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
          <button type="button" className="btn btn-secondary" onClick={reload} disabled={loading}>
            Actualiser
          </button>
        </div>

        {error && (
          <p role="alert" className="notice notice-bad mt-4">
            L'état du Wi-Fi n'a pas pu être chargé.
          </p>
        )}

        {zones && zones.length === 0 && (
          <p className="notice mt-4">
            Aucun capteur Wi-Fi. Déclarez un équipement de type « Capteur Wi-Fi » avec sa zone,
            puis activez la section [wifi] de son agent.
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
      </div>
    </main>
  );
}

export default WifiPage;
