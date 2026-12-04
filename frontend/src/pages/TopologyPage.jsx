import { useCallback, useEffect, useMemo, useState } from "react";
import { Link } from "react-router-dom";
import { Link2, Maximize2, Unlink } from "lucide-react";
import { useAuth } from "../auth/AuthContext.jsx";
import {
  LLDP_CONFIRMED,
  LLDP_NOT_SEEN,
  acceptLearnedCorrelation,
  acceptNeighbour,
  addLink,
  directionLabel,
  downstream,
  formatConfidence,
  getLearnedCorrelations,
  getNeighbours,
  getTopology,
  ignoreNeighbour,
  learnedDirections,
  neighbourDirections,
  rejectLearnedCorrelation,
  matchLabel,
  removeLink,
} from "../api/topology.js";
import { StatusBadge } from "../ui/Badges.jsx";
import PageHeader from "../ui/PageHeader.jsx";
import ImpactPanel from "./ImpactPanel.jsx";
import TopologyGraph from "../ui/TopologyGraph.jsx";
import ShortList from "../ui/ShortList.jsx";

/** Date courte : « 13 nov. », qui suffit pour dire « vu depuis ». */
const day = (value) =>
  value ? new Date(value).toLocaleDateString("fr-FR", { day: "numeric", month: "short" }) : "—";

function TopologyPage() {
  const { role } = useAuth();
  const isAdmin = role === "ADMIN";
  const [graph, setGraph] = useState({ nodes: [], links: [] });
  const [selected, setSelected] = useState(null);
  const [analysed, setAnalysed] = useState(null);
  const [form, setForm] = useState({ equipmentId: "", upstreamId: "" });
  const [error, setError] = useState("");
  const [notice, setNotice] = useState("");
  const [neighbours, setNeighbours] = useState([]);
  const [learned, setLearned] = useState([]);

  const load = useCallback(async () => {
    try {
      const [topology, discovered, correlations] = await Promise.all([
        getTopology(),
        getNeighbours(),
        getLearnedCorrelations(),
      ]);
      setGraph(topology);
      setNeighbours(Array.isArray(discovered) ? discovered : []);
      setLearned(Array.isArray(correlations) ? correlations : []);
    } catch {
      setError("Impossible de charger la topologie.");
    }
  }, []);

  useEffect(() => {
    load();
  }, [load]);

  const byId = useMemo(() => new Map(graph.nodes.map((n) => [n.id, n])), [graph.nodes]);
  const impacted = useMemo(() => (selected ? downstream(selected, graph.links) : new Set()), [selected, graph.links]);
  const sites = useMemo(() => {
    const map = new Map();
    for (const n of graph.nodes) {
      const s = map.get(n.siteName) ?? { name: n.siteName, total: 0, UP: 0, DEGRADED: 0, DOWN: 0, other: 0 };
      s.total += 1;
      if (["UP", "DEGRADED", "DOWN"].includes(n.status)) s[n.status] += 1;
      else s.other += 1;
      map.set(n.siteName, s);
    }
    return [...map.values()];
  }, [graph.nodes]);

  async function submit(event) {
    event.preventDefault();
    setError("");
    setNotice("");
    if (!form.equipmentId || !form.upstreamId) {
      setError("Choisissez l'équipement et son amont.");
      return;
    }
    try {
      await addLink(form.equipmentId, form.upstreamId);
      setForm({ equipmentId: "", upstreamId: "" });
      setNotice("Lien ajouté.");
      await load();
    } catch (e) {
      setError(e?.response?.status === 409 ? "Lien refusé : il existe déjà ou créerait une boucle." : "L'ajout du lien a échoué.");
    }
  }

  async function unlink(link) {
    setError("");
    try {
      await removeLink(link.id);
      setNotice("Lien retiré.");
      await load();
    } catch {
      setError("Le retrait du lien a échoué.");
    }
  }

  async function decideLearned(correlation, keep) {
    setError("");
    setNotice("");
    try {
      if (keep) {
        await acceptLearnedCorrelation(correlation.id);
        setNotice("Lien appris accepté : leurs alertes seront regroupées en un seul incident.");
      } else {
        await rejectLearnedCorrelation(correlation.id);
        setNotice("Lien appris écarté : il ne sera plus proposé.");
      }
      await load();
    } catch (e) {
      setError(
        e?.response?.status === 409
          ? "Cette proposition a déjà été tranchée."
          : "L’enregistrement de votre décision a échoué.",
      );
    }
  }

  /**
   * Fait entrer un lien appris dans la topologie : le lien d'abord, qui peut être refusé s'il
   * fermerait une boucle, puis l'acceptation, pour que la proposition ne revienne pas.
   */
  async function learnedToTopology(correlation, direction) {
    setError("");
    setNotice("");
    try {
      await addLink(direction.equipmentId, direction.upstreamId);
    } catch (e) {
      setError(
        e?.response?.status === 409
          ? "Lien refusé : il existe déjà ou créerait une boucle. La proposition reste en attente."
          : "L’ajout du lien a échoué.",
      );
      return;
    }
    try {
      await acceptLearnedCorrelation(correlation.id);
      setNotice(
        `Lien ajouté à la topologie : ${direction.label}. Il sert désormais à l’impact d’une panne, au regroupement et au diagnostic.`,
      );
    } catch {
      setNotice(
        `Lien ajouté à la topologie : ${direction.label}. La proposition n’a pas pu être close : écartez-la ou regroupez-la.`,
      );
    }
    await load();
  }

  async function accept(neighbour, remoteUpstream) {
    setError("");
    setNotice("");
    try {
      await acceptNeighbour(neighbour.id, remoteUpstream);
      setNotice("Lien ajouté depuis le voisinage LLDP.");
      await load();
    } catch (e) {
      setError(
        e?.response?.status === 409
          ? "Lien refusé : il existe déjà, ou il créerait une boucle."
          : "L’ajout du lien a échoué.",
      );
    }
  }

  async function ignore(neighbour) {
    setError("");
    setNotice("");
    try {
      await ignoreNeighbour(neighbour.id);
      setNotice("Voisin écarté : il ne sera plus proposé.");
      await load();
    } catch {
      setError("L’opération a échoué.");
    }
  }

  const proposals = neighbours.filter((n) => n.matchedEquipmentId && !n.alreadyLinked);
  const neighboursTitle = `Voisins découverts (${neighbours.some((n) => n.protocol === "CDP") ? "LLDP et CDP" : "LLDP"})`;
  const upstreamOf = (id) => graph.links.filter((l) => l.equipmentId === id);
  const selectedNode = selected ? byId.get(selected) : null;
  const nameOf = (id) => byId.get(id)?.name ?? "?";
  const unseen = graph.links.filter((l) => l.lldp === LLDP_NOT_SEEN);

  return (
    <main className="app-shell page">
      <div className="page-inner">
        <PageHeader title="Topologie" description="Dépendances entre équipements et impact d'une panne." />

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

        <section aria-labelledby="sites-title" className="panel panel-flush overflow-x-auto">
          <div className="panel-head">
            <h2 id="sites-title">Sites</h2>
          </div>
          <table className="data-table">
            <caption className="sr-only">État des équipements par site</caption>
            <thead>
              <tr>
                <th scope="col">Site</th>
                <th scope="col">Équipements</th>
                <th scope="col">En service</th>
                <th scope="col">Dégradés</th>
                <th scope="col">Hors service</th>
                <th scope="col">Autres</th>
              </tr>
            </thead>
            <tbody>
              {sites.map((s) => (
                <tr key={s.name}>
                  <td className="cell-strong">{s.name}</td>
                  <td>{s.total}</td>
                  <td>{s.UP}</td>
                  <td>{s.DEGRADED}</td>
                  <td className={s.DOWN > 0 ? "cell-alarm" : undefined}>{s.DOWN}</td>
                  <td>{s.other}</td>
                </tr>
              ))}
            </tbody>
          </table>
        </section>

        <section aria-labelledby="graph-title" className="panel mt-4">
          <div className="panel-head">
            <h2 id="graph-title">Graphe des dépendances</h2>
            <span className="text-sm text-slate-400">Cliquez un équipement pour voir l'impact de sa panne.</span>
            <Link to="/topologie/plan" className="btn btn-secondary btn-sm">
              <Maximize2 size={14} aria-hidden="true" />
              Plein écran
            </Link>
          </div>
          {unseen.length > 0 && (
            <p className="notice notice-warn" role="status">
              {`LLDP ne voit pas ${unseen.length} lien${unseen.length > 1 ? "s" : ""} de la topologie : `}
              <ShortList
                title="Liens que LLDP ne voit pas"
                items={unseen.map((l) => `${nameOf(l.equipmentId)} → ${nameOf(l.upstreamId)}`)}
              />
              {`. Les deux équipements parlent LLDP et aucun ne voit l’autre : câble déplacé, ou lien indirect par un commutateur non supervisé. Vérifiez avant de vous fier à l’impact et au regroupement des alertes.`}
            </p>
          )}
          {selectedNode && (
            <p className="notice notice-warn" role="status">
              Si <strong>{selectedNode.name}</strong> tombe, {impacted.size} équipement(s) deviennent injoignables
              {impacted.size > 0 && (
                <>
                  {" : "}
                  <ShortList
                    title={`Équipements injoignables si ${selectedNode.name} tombe`}
                    items={[...impacted].map((id) => byId.get(id)?.name)}
                  />
                </>
              )}
              .{" "}
              <button
                type="button"
                onClick={() => setAnalysed(selectedNode.id)}
                className="btn btn-secondary btn-sm"
              >
                Analyse d'impact complète
              </button>
            </p>
          )}
          {analysed && (
            <ImpactPanel
              key={analysed}
              equipmentId={analysed}
              onClose={() => setAnalysed(null)}
            />
          )}
          {graph.nodes.length === 0 ? (
            <p className="text-slate-400">Aucun équipement.</p>
          ) : (
            <div className="topo-canvas">
              <TopologyGraph nodes={graph.nodes} links={graph.links} selected={selected} impacted={impacted} onSelect={setSelected} />
            </div>
          )}
        </section>

        {isAdmin && (
          <form onSubmit={submit} className="panel mt-4 topo-form" aria-label="Ajouter un lien">
            <label className="toolbar-field">
              Équipement
              <select value={form.equipmentId} onChange={(e) => setForm({ ...form, equipmentId: e.target.value })}>
                <option value="">Choisir…</option>
                {graph.nodes.map((n) => (
                  <option key={n.id} value={n.id}>
                    {n.name}
                  </option>
                ))}
              </select>
            </label>
            <span className="topo-form-arrow">dépend de</span>
            <label className="toolbar-field">
              Amont
              <select value={form.upstreamId} onChange={(e) => setForm({ ...form, upstreamId: e.target.value })}>
                <option value="">Choisir…</option>
                {graph.nodes.map((n) => (
                  <option key={n.id} value={n.id}>
                    {n.name}
                  </option>
                ))}
              </select>
            </label>
            <button type="submit" className="btn btn-primary">
              <Link2 size={15} aria-hidden="true" />
              Ajouter le lien
            </button>
          </form>
        )}

        {learned.length > 0 && (
          <section
            aria-labelledby="appris-title"
            className="panel panel-flush mt-4 overflow-x-auto"
          >
            <div className="panel-head">
              <h2 id="appris-title">Liens appris des alertes</h2>
              <span className="badge-muted">
                {learned.length} proposition{learned.length > 1 ? "s" : ""}
              </span>
            </div>
            <p className="diag-note">
              Ces équipements tombent ensemble, encore et encore, alors que la topologie ne les
              relie pas : un serveur et le stockage qu’il monte, une baie et son onduleur, deux
              machines derrière le même cordon mal déclaré. La statistique voit qu’ils arrivent
              ensemble, pas pourquoi — à vous de dire s’il y a un lien. Ajouté à la topologie, il
              sert aussi à l’impact d’une panne et au diagnostic ; le sens proposé en premier est
              celui de l’équipement dont chaque panne entraîne l’autre. Regroupé seulement, il
              rassemble leurs alertes en un seul incident ; écarté, il ne reviendra plus.
            </p>
            <table className="data-table">
              <caption className="sr-only">Liens entre équipements appris des alertes</caption>
              <thead>
                <tr>
                  <th scope="col">Premier équipement</th>
                  <th scope="col">Second équipement</th>
                  <th scope="col">Tombent ensemble</th>
                  <th scope="col">Vu depuis</th>
                  {isAdmin && <th scope="col">Action</th>}
                </tr>
              </thead>
              <tbody>
                {learned.map((correlation) => (
                  <tr key={correlation.id}>
                    <td>
                      <span className="cell-strong">{correlation.premierEquipement}</span>
                    </td>
                    <td>
                      <span className="cell-strong">{correlation.secondEquipement}</span>
                    </td>
                    <td>
                      {formatConfidence(correlation)}
                      <span className="cell-sub">
                        sur {correlation.fenetresTotales} fenêtres de dix minutes où une alerte
                        s’est ouverte
                      </span>
                    </td>
                    <td className="whitespace-nowrap">{day(correlation.vuDepuis)}</td>
                    {isAdmin && (
                      <td>
                        <div className="flex flex-wrap gap-2">
                          {learnedDirections(correlation).map((direction, index) => (
                            <button
                              key={direction.upstreamId}
                              type="button"
                              className={
                                index === 0 && correlation.amontProposeId
                                  ? "btn btn-primary btn-wrap"
                                  : "btn btn-secondary btn-wrap"
                              }
                              onClick={() => learnedToTopology(correlation, direction)}
                            >
                              {direction.label}
                            </button>
                          ))}
                          <button
                            type="button"
                            className="btn btn-secondary"
                            onClick={() => decideLearned(correlation, true)}
                          >
                            Regrouper leurs alertes
                          </button>
                          <button
                            type="button"
                            className="btn btn-ghost"
                            onClick={() => decideLearned(correlation, false)}
                          >
                            Écarter
                          </button>
                        </div>
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )}

        {neighbours.length > 0 && (
          <section
            aria-labelledby="voisins-title"
            className="panel panel-flush mt-4 overflow-x-auto"
          >
            <div className="panel-head">
              <h2 id="voisins-title">{neighboursTitle}</h2>
              <span className="badge-muted">
                {proposals.length} lien{proposals.length > 1 ? "s" : ""} à confirmer
              </span>
            </div>
            <p className="diag-note">
              Ce que les équipements disent voir au bout de leurs ports, par LLDP ou, à défaut,
              par CDP. Rien n’est ajouté à la topologie sans votre accord : ces protocoles disent
              que deux machines sont voisines, pas laquelle dépend de l’autre. Le sens proposé en
              premier tient compte de la topologie existante, puis de leur type — vérifiez-le
              avant d’accepter.
            </p>
            <table className="data-table">
              <caption className="sr-only">Voisins annoncés par LLDP ou CDP</caption>
              <thead>
                <tr>
                  <th scope="col">Équipement</th>
                  <th scope="col">Port</th>
                  <th scope="col">Voisin annoncé</th>
                  <th scope="col">Reconnu</th>
                  {isAdmin && <th scope="col">Action</th>}
                </tr>
              </thead>
              <tbody>
                {neighbours.map((n) => (
                  <tr key={n.id}>
                    <td>
                      <span className="cell-strong">{n.equipmentName}</span>
                    </td>
                    <td>{n.localPort}</td>
                    <td>
                      <span className="cell-strong">{n.remoteSystemName ?? n.remoteChassisId}</span>
                      <span className="cell-sub">
                        {n.remotePort}
                        {n.remoteManagementAddress ? ` · ${n.remoteManagementAddress}` : ""}
                        {n.protocol === "CDP" ? " · vu par CDP" : ""}
                      </span>
                    </td>
                    <td>
                      {n.matchedEquipmentName ? (
                        <>
                          <span className="cell-strong">{n.matchedEquipmentName}</span>
                          <span className="cell-sub">{matchLabel(n.matchReason)}</span>
                        </>
                      ) : (
                        <span className="cell-sub">{matchLabel(n.matchReason)}</span>
                      )}
                    </td>
                    {isAdmin && (
                      <td>
                        {n.alreadyLinked && <span className="cell-sub">déjà dans la topologie</span>}
                        {!n.alreadyLinked && !n.matchedEquipmentId && (
                          <span className="cell-sub">
                            {n.matchReason === "NOM_AMBIGU"
                              ? "à relier à la main, avec le formulaire"
                              : "à inventorier d’abord"}
                          </span>
                        )}
                        {!n.alreadyLinked && n.matchedEquipmentId && (
                          <>
                            <div className="flex flex-wrap gap-2">
                              {neighbourDirections(n).map((direction, index) => (
                                <button
                                  key={String(direction.remoteUpstream)}
                                  type="button"
                                  className={
                                    index === 0 && n.directionReason && n.directionReason !== "INDETERMINE"
                                      ? "btn btn-primary btn-wrap"
                                      : "btn btn-secondary btn-wrap"
                                  }
                                  onClick={() => accept(n, direction.remoteUpstream)}
                                >
                                  {direction.label}
                                </button>
                              ))}
                              <button
                                type="button"
                                className="btn btn-secondary"
                                onClick={() => ignore(n)}
                              >
                                Écarter
                              </button>
                            </div>
                            {n.directionReason && (
                              <span className="cell-sub">{directionLabel(n.directionReason)}</span>
                            )}
                          </>
                        )}
                      </td>
                    )}
                  </tr>
                ))}
              </tbody>
            </table>
          </section>
        )}

        <section aria-labelledby="text-title" className="panel panel-flush mt-4 overflow-x-auto">
          <div className="panel-head">
            <h2 id="text-title">Liste des dépendances</h2>
          </div>
          <table className="data-table">
            <caption className="sr-only">Équipements, amont et équipements en aval</caption>
            <thead>
              <tr>
                <th scope="col">Équipement</th>
                <th scope="col">État</th>
                <th scope="col">Dépend de</th>
                <th scope="col">En aval</th>
              </tr>
            </thead>
            <tbody>
              {graph.nodes.map((n) => {
                const ups = upstreamOf(n.id);
                const down = downstream(n.id, graph.links).size;
                return (
                  <tr key={n.id}>
                    <td>
                      <span className="cell-strong">{n.name}</span>
                      <span className="cell-sub">{n.siteName}</span>
                    </td>
                    <td>
                      <StatusBadge status={n.status} />
                    </td>
                    <td>
                      {ups.length === 0 && "—"}
                      {ups.map((l) => (
                        <span key={l.id} className="topo-up">
                          {byId.get(l.upstreamId)?.name ?? "?"}
                          {l.lldp === LLDP_NOT_SEEN && <span className="badge badge-warn">non revu par LLDP</span>}
                          {l.lldp === LLDP_CONFIRMED && <span className="badge badge-ok">vu par LLDP</span>}
                          {isAdmin && (
                            <button
                              type="button"
                              onClick={() => unlink(l)}
                              className="btn btn-secondary btn-sm btn-icon"
                              aria-label={`Retirer le lien de ${n.name} vers ${byId.get(l.upstreamId)?.name}`}
                            >
                              <Unlink size={14} aria-hidden="true" />
                            </button>
                          )}
                        </span>
                      ))}
                    </td>
                    <td>{down === 0 ? "aucun" : `${down} équipement(s)`}</td>
                  </tr>
                );
              })}
            </tbody>
          </table>
        </section>
      </div>
    </main>
  );
}

export default TopologyPage;
