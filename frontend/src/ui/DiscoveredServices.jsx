import { useCallback, useEffect, useMemo, useState } from "react";
import { followService, getDiscoveredServices, unfollowService } from "../api/rootCause.js";
import ShortList, { SHORT_LIST_MAX } from "./ShortList.jsx";

const portLabel = (port) => `${port.port} (${port.protocole === "tcp6" ? "IPv6" : "IPv4"}, ${port.adresse})`;

/**
 * Services actifs et ports en écoute vus par l'agent (ADR 0056). Suivre un service ajoute
 * service.up[nom] sans toucher à la configuration de l'agent. Silencieux sans inventaire.
 * Les listes sont courtes : services suivis d'abord, puis trois autres, un filtre et
 * « Voir les N autres » ; les ports en ligne, trois au plus, avec « Voir tout ».
 */
function DiscoveredServices({ equipmentId, canManage }) {
  const [data, setData] = useState(null);
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [filter, setFilter] = useState("");
  const [expanded, setExpanded] = useState(false);

  const load = useCallback(async () => {
    try {
      setData(await getDiscoveredServices(equipmentId));
    } catch {
      setData(null);
    }
  }, [equipmentId]);

  useEffect(() => {
    load();
  }, [load]);

  async function toggle(service) {
    setError("");
    setNotice("");
    try {
      if (service.suivi) {
        await unfollowService(equipmentId, service.serviceId);
        setNotice(`${service.nom} n'est plus suivi.`);
      } else {
        await followService(equipmentId, service.nom);
        setNotice(`${service.nom} est suivi : son état arrivera au prochain passage de l'agent (5 min au plus).`);
      }
      await load();
    } catch (failure) {
      setError(failure?.response?.data?.error ?? "Le changement de suivi a échoué.");
    }
  }

  const services = useMemo(() => {
    const all = Array.isArray(data?.services) ? data.services : [];
    const needle = filter.trim().toLocaleLowerCase("fr");
    const sorted = [...all.filter((s) => s.suivi), ...all.filter((s) => !s.suivi)];
    if (needle) return { shown: sorted.filter((s) => s.nom.toLocaleLowerCase("fr").includes(needle)), hidden: 0 };
    if (expanded) return { shown: sorted, hidden: 0 };
    const followed = sorted.filter((s) => s.suivi);
    const others = sorted.filter((s) => !s.suivi);
    return { shown: [...followed, ...others.slice(0, SHORT_LIST_MAX)], hidden: Math.max(0, others.length - SHORT_LIST_MAX) };
  }, [data, filter, expanded]);

  if (!data || !Array.isArray(data.services) || !Array.isArray(data.ports)) return null;
  return (
    <section aria-labelledby="services-decouverts" className="panel mt-5">
      <div className="panel-head">
        <h2 id="services-decouverts">Services et ports</h2>
      </div>
      {notice && (
        <p role="status" className="notice">
          {notice}
        </p>
      )}
      {error && (
        <p role="alert" className="notice notice-bad">
          {error}
        </p>
      )}
      {/* min-w-0 : une colonne rétrécit au lieu de déborder sur sa voisine. */}
      <div className="grid gap-4 md:grid-cols-2">
        <div className="min-w-0">
          <h3 className="insight-title">Services actifs ({data.services.length})</h3>
          {data.exclus > 0 && <p className="diag-muted">{data.exclus} service(s) système masqué(s) par la liste d'exclusion.</p>}
          {data.services.length > SHORT_LIST_MAX && (
            <label className="toolbar-field mb-2">
              <span className="sr-only">Filtrer les services</span>
              <input
                type="search"
                placeholder="Filtrer les services…"
                value={filter}
                onChange={(e) => setFilter(e.target.value)}
              />
            </label>
          )}
          <ul className="grid gap-1 text-sm">
            {services.shown.map((service) => (
              <li key={service.nom} className="flex items-center justify-between gap-2 min-w-0">
                <span className="min-w-0 break-all">
                  {service.nom}
                  {service.suivi && <span className="text-slate-400"> — suivi</span>}
                </span>
                {canManage && (
                  <button
                    type="button"
                    className="btn btn-secondary btn-sm shrink-0"
                    onClick={() => toggle(service)}
                    aria-label={service.suivi ? `Ne plus suivre ${service.nom}` : `Suivre ${service.nom}`}
                  >
                    {service.suivi ? "Ne plus suivre" : "Suivre"}
                  </button>
                )}
              </li>
            ))}
          </ul>
          {filter && services.shown.length === 0 && <p className="diag-muted">Aucun service ne correspond.</p>}
          {services.hidden > 0 && (
            <button type="button" className="btn btn-secondary btn-sm mt-2" onClick={() => setExpanded(true)}>
              Voir les {services.hidden} autres
            </button>
          )}
          {expanded && !filter && (
            <button type="button" className="btn btn-secondary btn-sm mt-2" onClick={() => setExpanded(false)}>
              Réduire
            </button>
          )}
        </div>
        <div className="min-w-0">
          <h3 className="insight-title">Ports TCP en écoute ({data.ports.length})</h3>
          <p className="text-sm">
            <ShortList title="Ports TCP en écoute" items={data.ports.map(portLabel)} />
          </p>
        </div>
      </div>
    </section>
  );
}

export default DiscoveredServices;
